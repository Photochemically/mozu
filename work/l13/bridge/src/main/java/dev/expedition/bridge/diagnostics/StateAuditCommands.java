package dev.expedition.bridge.diagnostics;

import com.google.gson.*;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.content.OrphanPocketScanner;
import dev.expedition.bridge.content.wda.WdaBuildQueue;
import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.portal.ManagedEntranceTarget;
import dev.expedition.bridge.portal.PumpkinRecovery;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import dev.expedition.bridge.storage.PortalCheckpoint;
import dev.expedition.bridge.worldgen.NaturalEntryConfig;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class StateAuditCommands {
    @SubscribeEvent public void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("expedition").requires(source->source.hasPermission(2))
                .then(Commands.literal("audit").then(Commands.literal("snapshot").executes(c->capture(c.getSource(),null))
                        .then(Commands.argument("portal",UuidArgument.uuid()).executes(c->capture(c.getSource(),UuidArgument.getUuid(c,"portal"))))))
                .then(Commands.literal("admin").requires(source->source.hasPermission(4)).then(Commands.literal("recover")
                        .then(Commands.argument("portal",UuidArgument.uuid())
                                .executes(c->recover(c.getSource(),UuidArgument.getUuid(c,"portal"),null))
                                .then(Commands.literal("retry").executes(c->recover(c.getSource(),UuidArgument.getUuid(c,"portal"),true)))
                                .then(Commands.literal("reassign").executes(c->recover(c.getSource(),UuidArgument.getUuid(c,"portal"),false)))))
                        .then(Commands.literal("altar").then(Commands.argument("portal",UuidArgument.uuid())
                                .then(Commands.literal("reconcile").then(Commands.argument("ticket",UuidArgument.uuid())
                                        .executes(c->altar(c,false))))
                                .then(Commands.literal("restore").then(Commands.argument("ticket",UuidArgument.uuid())
                                        .then(Commands.literal("confirm").executes(c->altar(c,true)))))))
                        .then(Commands.literal("pockets").executes(c->pockets(c.getSource())))));
    }
    /** Reconciles the native pocket directory against the journal; read-only, no removal path exists. */
    private int altar(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context,boolean restore) {
        var source=context.getSource();
        try {
            int changes=PumpkinRecovery.run(source.getServer(),UuidArgument.getUuid(context,"portal"),
                    UuidArgument.getUuid(context,"ticket"),restore);
            source.sendSuccess(()->Component.literal(restore?"祭坛已复原，请重新导出核对。":
                    "已补记 "+changes+" 个在场实体，未观测到的记录保持原状。"),true);
            return changes;
        } catch(IllegalArgumentException | IllegalStateException ex) {
            source.sendFailure(Component.literal("祭坛操作未完成。"+ex.getMessage()));
            return 0;
        }
    }

    private int pockets(CommandSourceStack source) {
        var server=source.getServer();
        try {
            var result=OrphanPocketScanner.scan(server);
            if(result.findings().isEmpty()) {
                source.sendSuccess(()->Component.literal("原生口袋目录与账本一致，没有孤儿或告警条目。"),false);
                return 1;
            }
            long orphans=result.findings().stream().filter(f->f.kind().name().startsWith("ORPHAN_")).count();
            for(var finding:result.findings()) {
                source.sendSuccess(()->Component.literal("口袋 "+finding.pocketId()+" 身份="+finding.portal()+" 分类="+finding.kind()+
                        (finding.kind().name().startsWith("ORPHAN_")?"（崩溃残留，保持注册不重分配）":"（仅告警）")),false);
            }
            source.sendSuccess(()->Component.literal("共 "+result.findings().size()+" 条：孤儿 "+orphans+" 条、告警 "+(result.findings().size()-orphans)+" 条。口袋保持注册，网格位置不会被重新分配。"),false);
            return 1;
        } catch(Exception error) {
            ExpeditionBridge.LOGGER.error("Cannot reconcile native pockets",error);
            source.sendFailure(Component.literal("对账失败："+error.getMessage()));return 0;
        }
    }
    /** Admin recovery for failed exploration instances. Never deletes old spaces or resets visits/rewards. */
    private int recover(CommandSourceStack source,UUID id,Boolean retry) {
        var server=source.getServer();
        try {
            var data=ExpeditionSavedData.get(server);var portal=data.get(id);
            if(portal==null)throw new IllegalArgumentException("没有这个探索实例："+id);
            if(retry==null) {
                var plan=portal.phase()!=PortalRecord.Phase.FAILED?"无需恢复"
                        :portal.destination()==null?(portal.generationAttempts()==PortalRecord.MAX_GENERATION_ATTEMPTS?"可用 retry：已达到分配前重试上限":"未能确认分配状态，继续隔离")
                        :"可用 reassign：旧空间保留，下次进入使用新的独立预留";
                source.sendSuccess(()->Component.literal("实例 "+id+" 状态="+portal.phase()+" 尝试="+portal.generationAttempts()+"/"
                        +PortalRecord.MAX_GENERATION_ATTEMPTS+" 原因="+portal.failure()+"。建议："+plan),false);
                return 1;
            }
            if(WdaBuildQueue.INSTANCE.busy(server))throw new IllegalStateException("另一处空间正在生成，稍后再操作");
            if(retry) {
                portal.adminRetry();
                data.setDirty();PortalCheckpoint.write(server,data);
                source.sendSuccess(()->Component.literal("已允许重试。内容、种子与旅程记录保留；玩家再次进门将重新尝试生成。"),false);
                return 1;
            }
            // Reassign keeps the old space untouched but requires the physical entrance to still be managed.
            var e=portal.entrance();
            var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(e.dimension())));
            if(level==null)throw new IllegalStateException("入口维度未加载，无法核对入口状态");
            var chunk=level.getChunkSource().getChunkNow(e.x()>>4,e.z()>>4);
            if(chunk==null)throw new IllegalStateException("入口区块未加载，无法核对入口状态；请先加载该区域");
            var blockEntity=level.getBlockEntity(new BlockPos(e.x(),e.y(),e.z()));
            if(!(blockEntity instanceof EntranceRiftBlockEntity rift)
                    || !(rift.getDestination() instanceof ManagedEntranceTarget target) || !target.portalId().equals(portal.id()))
                throw new IllegalStateException("入口已不再是受管探索门，拒绝重新指派");
            if(portal.phase()!=PortalRecord.Phase.FAILED || portal.destination()==null
                    || !dev.expedition.bridge.portal.GoldPortalService.nativeIdentityMatches(server,portal))
                throw new IllegalStateException("无法确认旧口袋预留，继续隔离");
            // Persist the native allocation before dropping the old destination from the bridge journal.
            if(!server.saveEverything(true,true,true))
                throw new IOException("未能保存旧口袋预留，继续隔离");
            portal.adminReassign();
            data.setDirty();PortalCheckpoint.write(server,data);
            source.sendSuccess(()->Component.literal("已重新指派。旧空间保留不删除；内容、种子、旅程与奖励记录保留；玩家下次进入将使用新的独立预留。"),false);
            return 1;
        } catch(Exception error) {
            ExpeditionBridge.LOGGER.error("Cannot recover exploration instance {}",id,error);
            source.sendFailure(Component.literal("恢复失败："+error.getMessage()));return 0;
        }
    }
    private int capture(CommandSourceStack source,UUID id) {
        var server=source.getServer();
        try {
            var data=ExpeditionSavedData.get(server);
            if(id!=null && data.get(id)==null)throw new IllegalArgumentException("没有这个探索实例："+id);
            var portals=id==null?List.copyOf(data.records()):List.of(data.get(id));
            if(portals.size()>2000)throw new IllegalArgumentException("实例超过2000，请指定实例UUID导出，避免过大报告");
            var operations=data.travel().operations().stream().filter(o->id==null||o.portal().equals(id)).toList();
            if(operations.size()>10000)throw new IllegalArgumentException("传送记录超过10000，请指定实例UUID导出");
            var report=StateAuditSnapshot.capture(portals,operations);
            var entries=new JsonArray();
            for(var portal:portals){
                var status=new JsonObject();
                status.addProperty("portal",portal.id().toString());
                try {
                    var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(portal.entrance().dimension())));
                    var view=dev.expedition.bridge.portal.EntranceInspection.inspect(level,portal);
                    status.addProperty("state",view.state().name());
                    status.addProperty("retirement",view.retirement(portal).name());
                }catch(RuntimeException failure){status.addProperty("state","UNAVAILABLE");}
                entries.add(status);
            }
            report.add("entranceChecks",entries);
            if(id!=null) {
                report.add("routeChecks",RouteInspection.capture(
                        server.getLevel(org.dimdev.dimdoors.world.ModDimensions.DUNGEON),data.get(id)));
                report.add("pocketPopulation",dev.expedition.bridge.portal.PocketCensus.snapshot(server,data.get(id)));
                if(dev.expedition.bridge.domain.PumpkinSite.selected(data.get(id)))
                    report.add("pumpkinInspection",dev.expedition.bridge.portal.PumpkinSummons.inspect(server,data.get(id)));
                dev.expedition.bridge.content.wda.ApoTowerAudit.append(report,server,data.get(id));
                report.add("buildingLoot",dev.expedition.bridge.content.wda.GemFill.snapshot(server,data.get(id)));
                if(data.get(id).selection()!=null&&!data.get(id).selection().field().isEmpty())
                    report.add("fieldInspection",dev.expedition.bridge.content.wda.FieldInspection.capture(server,data.get(id)));
                if(report.getAsJsonObject("buildingLoot").has("harvestInspection"))
                    report.getAsJsonArray("limitations").add("harvestInspection samples loaded blocks only. Changes may reflect mining or weathering. Unloaded examples are inconclusive.");
                report.getAsJsonArray("limitations").add("buildingLoot is a first-fill ledger, not inventory. Debits include reservations. Only tiers tracks confirmed delivery and low-tier rejections.");
            }
            if(id==null) {
                report.add("exteriorLoot",dev.expedition.bridge.content.wda.ExteriorFill.snapshot(server));
                var discovery=dev.expedition.bridge.content.wda.NaturalBuildings.snapshot(server);
                if(discovery!=null)report.add("exteriorIntegrity",dev.expedition.bridge.content.wda.ExteriorIntegrity.snapshot(server));
                if(discovery!=null)report.add("buildingDiscovery",discovery);
                var overflow=dev.expedition.bridge.content.wda.OverflowProbe.snapshot(server);
                if(overflow!=null)report.add("overflowProbe",overflow);
                var transport=dev.expedition.bridge.content.wda.TransportProbe.snapshot(server);
                if(transport!=null)report.add("transportProbe",transport);
                report.getAsJsonArray("limitations").add("exteriorLoot covers signed containers only. buildingDiscovery is session coverage, not proof of all generated structures. no_player does not identify a device. Only FINAL has a measured charge.");
            }
            report.add("cageWatch",CageWatch.snapshot(server,id));
            report.add("pocketSpawnWindow",PocketSpawnWatch.snapshot(server,id));
            report.addProperty("capturedAtUtc",java.time.Instant.now().toString());report.addProperty("gameTime",server.overworld().getGameTime());
            report.addProperty("ledgerLoadId",data.loadId().toString());
            report.addProperty("saveSchema",data.saveSchema());report.addProperty("scope",id==null?"all_instances":id.toString());
            report.addProperty("catalogEnabled",DungeonCatalogLoader.current().enabled());
            report.addProperty("naturalEntrancesEnabled",NaturalEntryConfig.ENABLED.get());
            report.add("towerRouting",dev.expedition.bridge.worldgen.TowerRouting.snapshot(
                    source.getLevel(),BlockPos.containing(source.getPosition())));
            report.add("activeWdaBuild",WdaBuildQueue.INSTANCE.activeReport(server,id));
            report.getAsJsonArray("limitations").add("activeWdaBuild is the current queue only; null does not prove completion. Terminal measurements are local wda-build-*.json files");
            try {
                var pockets=OrphanPocketScanner.scan(server);
                var orphanPockets=new JsonArray();
                for(var finding:pockets.findings()) {
                    var f=new JsonObject();f.addProperty("pocket",finding.pocketId());
                    f.addProperty("portal",finding.portal().toString());f.addProperty("kind",finding.kind().name());
                    orphanPockets.add(f);
                }
                report.add("orphanPockets",orphanPockets);
            } catch(RuntimeException scanFailure) {
                ExpeditionBridge.LOGGER.warn("Cannot scan native pocket directory for the audit snapshot",scanFailure);
                report.add("orphanPockets",new JsonArray());
                report.getAsJsonArray("limitations").add("orphanPockets unavailable: "+scanFailure.getMessage());
            }
            var versions=new JsonObject();for(String mod:List.of("minecraft","forge","dimdoors","dungeons_arise",ExpeditionBridge.MOD_ID))
                versions.addProperty(mod,ModList.get().getModContainerById(mod).map(m->m.getModInfo().getVersion().toString()).orElse("unavailable"));
            report.add("versions",versions);
            var dimensions=new JsonArray();for(var level:server.getAllLevels()) {
                var d=new JsonObject();d.addProperty("id",level.dimension().location().toString());d.addProperty("type",level.dimensionTypeId().location().toString());
                d.addProperty("minY",level.getMinBuildHeight());d.addProperty("height",level.getHeight());
                d.addProperty("loadedChunkCount",level.getChunkSource().getLoadedChunksCount());
                d.addProperty("vanillaForcedChunkCount",level.getForcedChunks().size());dimensions.add(d);
            }report.add("dimensions",dimensions);
            report.getAsJsonArray("limitations").add("Forced chunk count excludes arbitrary mod tickets; no absence-of-loading claim");
            var players=new JsonArray();for(var player:server.getPlayerList().getPlayers()) {
                var p=new JsonObject();p.addProperty("id",player.getUUID().toString());p.addProperty("name",player.getGameProfile().getName());
                p.addProperty("alive",player.isAlive());var pos=player.blockPosition();
                p.add("position",StateAuditSnapshot.site(new PortalRecord.Site(player.level().dimension().location().toString(),pos.getX(),pos.getY(),pos.getZ())));players.add(p);
            }report.add("onlinePlayers",players);
            var dir=server.getWorldPath(LevelResource.ROOT).resolve("expedition_reports");Files.createDirectories(dir);
            var target=dir.resolve("state-"+UUID.randomUUID()+".json");var temp=Files.createTempFile(dir,".state-",".tmp");
            try {
                Files.writeString(temp,new GsonBuilder().setPrettyPrinting().create().toJson(report),StandardCharsets.UTF_8);
                try {Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException ignored){Files.move(temp,target);}
            } finally {Files.deleteIfExists(temp);}
            source.sendSuccess(()->Component.literal("已导出 "+portals.size()+" 个实例的诊断快照 "+target
                    +"。本次读档编号 "+data.loadId().toString().substring(0,8)
                    +"。测重载时请保存并退到标题画面，再进同一世界，确认编号已变化。"),false);
            return 1;
        } catch(Exception error) {
            ExpeditionBridge.LOGGER.error("Cannot export state audit",error);source.sendFailure(Component.literal("导出失败："+error.getMessage()));return 0;
        }
    }
}
