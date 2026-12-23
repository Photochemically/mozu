package dev.expedition.bridge.diagnostics;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.ManagedEntrancePlacement;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Explicit operator commands; normal players cannot provision exploration dungeons. */
public final class AcceptanceCommands {
    @SubscribeEvent public void register(RegisterCommandsEvent event) {
        var test=Commands.literal("test").requires(source->source.hasPermission(4));
        var probe=Commands.literal("loot_probe");
        for(String op:java.util.List.of("slots","simulate","insert","signal"))
            probe.then(Commands.literal(op).then(Commands.argument("pos",BlockPosArgument.blockPos())
                    .executes(c->lootProbe(c.getSource(),op,BlockPosArgument.getBlockPos(c,"pos")))));
        test.then(probe);
        for(String name:java.util.List.of("exterior","exterior_cart")) {
            var outer=Commands.literal(name);
            for(String op:java.util.List.of("inspect","survey","settle","cancel"))
                outer.then(Commands.literal(op).then(Commands.argument("pos",BlockPosArgument.blockPos())
                        .executes(c->outerLoot(c.getSource(),op,BlockPosArgument.getBlockPos(c,"pos"),name.equals("exterior_cart")))));
            test.then(outer);
        }
        var transport=Commands.literal("transport")
                .then(Commands.literal("track").then(Commands.argument("pos",BlockPosArgument.blockPos())
                        .executes(c->transport(c.getSource(),"track",BlockPosArgument.getBlockPos(c,"pos")))));
        for(String op:java.util.List.of("check","status","clear"))
            transport.then(Commands.literal(op).executes(c->transport(c.getSource(),op,null)));
        test.then(transport);
        test.then(Commands.literal("overflow")
                .then(Commands.literal("run").executes(c->overflow(c.getSource(),null)))
                .then(Commands.literal("pair").then(Commands.argument("peer",net.minecraft.commands.arguments.EntityArgument.player())
                        .executes(c->overflow(c.getSource(),net.minecraft.commands.arguments.EntityArgument.getPlayer(c,"peer"))))));
        var recovery=Commands.literal("recovery").then(Commands.literal("list")
                .executes(c->recover(c.getSource(),"list","")))
                .then(Commands.literal("mine").executes(c->recover(c.getSource(),"mine","1"))
                        .then(Commands.argument("page",com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,64))
                                .executes(c->recover(c.getSource(),"mine",Integer.toString(
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c,"page"))))));
        for(String op:java.util.List.of("inspect","claim","reconcile"))
            recovery.then(Commands.literal(op).then(Commands.argument("sample",StringArgumentType.word())
                    .executes(c->recover(c.getSource(),op,StringArgumentType.getString(c,"sample")))));
        test.then(recovery);
        var building=Commands.literal("building");
        for(String op:java.util.List.of("preview","survey","settle","cancel"))
            building.then(Commands.literal(op).then(Commands.argument("pos",BlockPosArgument.blockPos())
                .executes(c->buildingLoot(c.getSource(),op,BlockPosArgument.getBlockPos(c,"pos")))));
        var automatic=Commands.literal("auto");
        for(String op:java.util.List.of("status","stop","pause","nearby","audit"))
            automatic.then(Commands.literal(op).executes(c->autoLoot(c.getSource(),op,"all")));
        for(String op:java.util.List.of("survey","settle")){
            var start=Commands.literal(op.equals("survey")?"survey":"confirm")
                    .executes(c->autoLoot(c.getSource(),op,"all"))
                    .then(Commands.argument("family",StringArgumentType.word())
                            .executes(c->autoLoot(c.getSource(),op,StringArgumentType.getString(c,"family"))));
            automatic.then(op.equals("survey")?start:Commands.literal("settle").then(start));
        }
        automatic.then(Commands.literal("balance").then(Commands.literal("confirm")
                .executes(c->autoLoot(c.getSource(),"balance","all"))));
        automatic.then(Commands.literal("resume").then(Commands.literal("confirm")
                .executes(c->autoLoot(c.getSource(),"resume","all"))));
        building.then(automatic);
        test.then(building);
        test.then(Commands.literal("list").executes(c->list(c.getSource())));
        test.then(Commands.literal("redirected")
                .then(Commands.argument("structure",ResourceLocationArgument.id())
                        .then(Commands.argument("pos",BlockPosArgument.blockPos())
                                .executes(c->redirected(c.getSource(),ResourceLocationArgument.getId(c,"structure"),
                                        BlockPosArgument.getBlockPos(c,"pos"))))));
        test.then(Commands.literal("rooftop").then(Commands.literal("confirm").executes(c->rooftop(c.getSource()))));
        test.then(Commands.literal("gear_arrow").executes(c->gearArrow(c.getSource(),false))
                .then(Commands.literal("held").executes(c->gearArrow(c.getSource(),true))));
        test.then(Commands.literal("respawn")
                .then(Commands.literal("start").then(Commands.argument("type",ResourceLocationArgument.id())
                        .executes(c->observe(c.getSource(),ResourceLocationArgument.getId(c,"type")))))
                .then(Commands.literal("stop").executes(c->observe(c.getSource(),null))));
        var cages=Commands.literal("cages");
        for(String action:java.util.List.of("start","status","stop"))
            cages.then(Commands.literal(action).executes(c->cages(c.getSource(),action)));
        test.then(cages);
        var natural=Commands.literal("natural");
        natural.then(Commands.literal("start").executes(c->naturalStart(c.getSource(),""))
                .then(Commands.argument("args",StringArgumentType.greedyString())
                        .executes(c->naturalStart(c.getSource(),StringArgumentType.getString(c,"args")))));
        natural.then(Commands.literal("stop").executes(c->naturalStop(c.getSource())));
        natural.then(Commands.literal("status").executes(c->naturalStatus(c.getSource())));
        natural.then(Commands.literal("export").executes(c->naturalExport(c.getSource())));
        test.then(natural);
        var entrance=Commands.literal("entrance");
        for(var fixture:AcceptanceFixtures.withSiteCases())entrance.then(Commands.literal(fixture.id())
                .then(Commands.argument("pos",BlockPosArgument.blockPos())
                        .executes(c->place(c.getSource(),fixture,BlockPosArgument.getBlockPos(c,"pos"),fixture.defaultSeed()))
                        .then(Commands.argument("seed",LongArgumentType.longArg())
                                .executes(c->place(c.getSource(),fixture,BlockPosArgument.getBlockPos(c,"pos"),LongArgumentType.getLong(c,"seed"))))));
        test.then(entrance);
        event.getDispatcher().register(Commands.literal("expedition").requires(source->source.hasPermission(2)).then(test));
    }
    private void require(CommandSourceStack source) throws Exception {
        // Also check execution, not only Brigadier discovery/parse. No command can enable this marker.
        if(!source.hasPermission(4))throw new IllegalStateException("需要4级管理员权限");
        DevelopmentWorldGate.require(source.getServer().getWorldPath(LevelResource.ROOT));
    }
    private int transport(CommandSourceStack source,String op,BlockPos pos){
        try{
            require(source);
            var player=source.getPlayerOrException();
            if(source.source!=player || player.serverLevel()!=source.getLevel())throw new IllegalStateException("请由本人直接执行");
            var text=dev.expedition.bridge.content.wda.TransportProbe.command(player,op,pos);
            source.sendSuccess(()->Component.literal(text),false);return 1;
        }catch(Exception error){return failure(source,error);}
    }
    private int overflow(CommandSourceStack source,net.minecraft.server.level.ServerPlayer peer){
        try{
            require(source);
            var player=source.getPlayerOrException();
            if(source.source!=player || player.serverLevel()!=source.getLevel())throw new IllegalStateException("请由本人直接执行");
            var text=dev.expedition.bridge.content.wda.OverflowProbe.run(player,peer);
            source.sendSuccess(()->Component.literal(text),false);return 1;
        }catch(Exception error){return failure(source,error);}
    }
    private int recover(CommandSourceStack source,String op,String sample){
        try{
            require(source);
            var player=source.getPlayerOrException();
            if(source.source!=player || player.serverLevel()!=source.getLevel())throw new IllegalStateException("请由本人直接执行");
            var text=dev.expedition.bridge.content.wda.ExteriorRecovery.execute(player,op,sample);
            source.sendSuccess(()->Component.literal(text),false);
            return 1;
        }catch(Exception error){return failure(source,error);}
    }
    private int autoLoot(CommandSourceStack source,String op,String filter){
        try{
            require(source);
            var player=source.getPlayerOrException();
            if(source.source!=player || player.serverLevel()!=source.getLevel())throw new IllegalStateException("请由本人直接执行");
            String result=op.equals("nearby")?dev.expedition.bridge.content.wda.BuildingScan.nearby(player):
                    dev.expedition.bridge.content.wda.NaturalBuildings.command(source.getLevel(),op,filter);
            source.sendSuccess(()->Component.literal(result),false);return 1;
        }catch(Exception error){return failure(source,error);}
    }
    private int buildingLoot(CommandSourceStack source,String op,BlockPos pos) {
        try {
            require(source);
            var result=dev.expedition.bridge.content.wda.BuildingScan.manage(source.getPlayerOrException(),source.getLevel(),op,pos);
            source.sendSuccess(()->Component.literal(result),false);return 1;
        } catch(Exception error){return failure(source,error);}
    }
    private int outerLoot(CommandSourceStack source,String op,BlockPos pos,boolean cart) {
        try {
            require(source);
            var text=dev.expedition.bridge.content.wda.ExteriorFill.manage(source.getPlayerOrException(),source.getLevel(),op,pos,cart);
            source.sendSuccess(()->Component.literal(text),false);
            return 1;
        } catch(Exception error){return failure(source,error);}
    }
    private int lootProbe(CommandSourceStack source,String op,BlockPos pos) {
        try {
            require(source);
            var text=dev.expedition.bridge.content.wda.LootProbe.probe(source.getPlayerOrException(),source.getLevel(),op,pos);
            source.sendSuccess(()->Component.literal(text),false);
            return 1;
        } catch(Exception error){return failure(source,error);}
    }
    private int gearArrow(CommandSourceStack source,boolean held) {
        try {
            require(source);
            var message=GearArrowProbe.inspect(source.getPlayerOrException(),held);
            ExpeditionBridge.LOGGER.info("Gear arrow probe {}",message);
            source.sendSuccess(()->Component.literal(message),false);
            return 1;
        } catch(Exception error){return failure(source,error);}
    }
    private int observe(CommandSourceStack source, ResourceLocation type) {
        try {
            require(source);
            String message = type == null ? PocketSpawnWatch.stop(source.getServer()) : PocketSpawnWatch.start(source,type);
            source.sendSuccess(() -> Component.literal(message),false);
            return 1;
        } catch (Exception error) {
            source.sendFailure(Component.literal(String.valueOf(error.getMessage())));
            return 0;
        }
    }
    private int cages(CommandSourceStack source,String action) {
        try {
            require(source);
            String message="start".equals(action)?CageWatch.start(source):CageWatch.status(source.getServer(),"stop".equals(action));
            source.sendSuccess(()->Component.literal(message),false);
            return 1;
        } catch(Exception error) {
            source.sendFailure(Component.literal(String.valueOf(error.getMessage())));
            return 0;
        }
    }
    private int naturalStart(CommandSourceStack source,String tail) {
        try {
            require(source);
            var parsed=NaturalObservationArgs.parse(tail);
            String message=DimensionSpawnWatch.start(source.getServer(),parsed.dimensions(),parsed.biome(),parsed.entity());
            source.sendSuccess(()->Component.literal(message),false);
            return 1;
        } catch(Exception error) {
            source.sendFailure(Component.literal("自然刷怪观察未开始："+error.getMessage()));
            return 0;
        }
    }
    private int naturalStop(CommandSourceStack source) {
        try {
            require(source);
            String message=DimensionSpawnWatch.stop(source.getServer());
            source.sendSuccess(()->Component.literal(message),false);
            return 1;
        } catch(Exception error) {
            source.sendFailure(Component.literal("自然刷怪观察未停止："+error.getMessage()));
            return 0;
        }
    }
    private int naturalStatus(CommandSourceStack source) {
        try {
            require(source);
            var status=DimensionSpawnWatch.status(source.getServer());
            if(status==null || status.isJsonNull())throw new IllegalStateException("没有进行中的自然刷怪观察窗口");
            var json=status.getAsJsonObject();
            var scope=json.getAsJsonObject("scope");
            source.sendSuccess(()->Component.literal("自然刷怪观察"+(json.get("active").getAsBoolean()?"进行中":"已结束")
                    +"：维度="+scope.get("dimensions")+"，群系="+scope.get("biome")+"，实体="+scope.get("entity")),false);
            source.sendSuccess(()->Component.literal("类型检查 "+json.get("totalTypeChecks").getAsLong()
                    +" 次，成功生成 "+json.get("totalSpawned").getAsLong()
                    +" 次；服务端刻 "+json.get("startServerTick")+"→"+json.get("throughServerTick")
                    +(json.get("truncated").getAsBoolean()?"。有统计截断，不能据此判定未生成。":"。")
                    +"完整统计用 /expedition test natural export。"),false);
            return 1;
        } catch(Exception error) {
            source.sendFailure(Component.literal("状态查询失败："+error.getMessage()));
            return 0;
        }
    }
    private int naturalExport(CommandSourceStack source) {
        try {
            require(source);
            var path=DimensionSpawnWatch.export(source.getServer());
            source.sendSuccess(()->Component.literal("已导出自然刷怪观察报告："+path+"。这是诊断报告，不是验收通过证明。"),false);
            return 1;
        } catch(Exception error) {
            source.sendFailure(Component.literal("导出失败："+error.getMessage()));
            return 0;
        }
    }
    private int list(CommandSourceStack source) {
        try {
            require(source);
            for(var f:AcceptanceFixtures.withSiteCases())source.sendSuccess(()->Component.literal(f.id()+"："+f.purpose()+"；目标="
                    +(f.choice()==null?NativeRewardRoomProvider.TEMPLATE:f.choice().content().target())
                    +"；探索高度至少"+f.minimumPocketHeight()),false);
            source.sendSuccess(()->Component.literal("案例使用临时等级与固定内容；不验证随机目录、门密度或最终平衡。"),false);return 1;
        }catch(Exception error){return failure(source,error);}
    }
    private int rooftop(CommandSourceStack source) {
        try {
            require(source);
            var player=source.getPlayerOrException();
            if(source.source!=player||player.serverLevel()!=source.getLevel())throw new IllegalStateException("请由本人直接执行");
            var trial=dev.expedition.bridge.city.CityRoofs.trial(player.serverLevel(),player.blockPosition());
            var fixture=AcceptanceFixtures.rooftop(trial.proposal().type());
            return place(source,fixture,trial.pos(),trial.proposal().contentSeed(),trial.proposal());
        } catch(Exception error){return failure(source,error);}
    }
    private int redirected(CommandSourceStack source,ResourceLocation id,BlockPos pos) {
        try {
            require(source);
            var fixture=dev.expedition.bridge.worldgen.TowerRouting.redirected(source.getLevel(),id);
            return place(source,fixture,pos,fixture.defaultSeed());
        } catch(Exception error){return failure(source,error);}
    }
    private int place(CommandSourceStack source,AcceptanceFixtures.Fixture fixture,BlockPos pos,long seed) {
        return place(source,fixture,pos,seed,null);
    }
    private int place(CommandSourceStack source,AcceptanceFixtures.Fixture fixture,BlockPos pos,long seed,NaturalEntryPlan.Candidate roof) {
        try {
            require(source);
            var server=source.getServer();var level=source.getLevel();
            var dimension=level.dimension().location().toString();
            if(!server.isSameThread() || !SourceDimensions.isManagedEntrance(dimension))throw new IllegalStateException("请在主世界、下界或末地执行");
            var data=ExpeditionSavedData.get(server);
            var site=new PortalRecord.Site(dimension,pos.getX(),pos.getY(),pos.getZ());
            var record=roof==null?fixture.record(site,seed):fixture.roofRecord(site,roof);
            var existing=data.get(record.id());
            if(existing!=null) {
                source.sendSuccess(()->Component.literal("已有案例 "+fixture.id()+"，实例="+existing.id()+"，状态="+existing.phase()
                        +"；未重建门或刷新内容。可用 /expedition audit snapshot "+existing.id()+" 检查。"),false);return 1;
            }
            if(data.records().size()>=32)throw new IllegalStateException("快速验收世界最多32个实例，请另建测试世界执行批量验收");
            if(data.records().stream().anyMatch(p->p.entrance().dimension().equals(dimension)
                    && NaturalEntryPlan.tooClose(pos.getX(),pos.getZ(),p.entrance().x(),p.entrance().z(),8)))
                throw new IllegalArgumentException("距已有入口不足8格；不会替换旧入口或重放已关闭案例");
            var world=server.getLevel(ModDimensions.DUNGEON);
            if(world==null || world.getHeight()<fixture.minimumPocketHeight())
                throw new IllegalStateException("此案例要求探索空间高度至少"+fixture.minimumPocketHeight()+"；请先用 audit dimensions 检查独立高度试验包");
            if(fixture.choice()==null)new NativeRewardRoomProvider().validate(server,record);
            else if(fixture.choice().content().provider()==DungeonSpec.Provider.NATIVE)NativeRoomProvider.validate(fixture.choice().content());
            else if(!server.registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(ResourceLocation.parse(fixture.choice().content().target())))
                throw new IllegalArgumentException("所需地牢结构未注册："+fixture.choice().content().target());
            if(fixture.choice()!=null)fixture.choice().content().encounterBudget().values()
                    .forEach(dev.expedition.bridge.content.DungeonCatalogLoader::validateBudgetEntities);
            if(fixture.choice()!=null) {
                var choice=fixture.choice();
                var budget=choice.encounter();
                if(!choice.field().isEmpty()){
                    dev.expedition.bridge.content.wda.FieldResources.validate(server.getResourceManager());
                    if(budget!=null)DungeonCatalogLoader.validateBudgetEntities(budget);
                }
                if(budget!=null)DungeonCatalogLoader.validateBudgetMechanics(budget,choice.snapshot());
            }
            // No natural attempt/policy is recorded, and no production catalog is enabled or replaced.
            ManagedEntrancePlacement.place(level,pos,fixture.door(),roof==null?0:roof.facing(),record);
            ExpeditionBridge.LOGGER.info("Acceptance entrance {} id={} source={} seed={} selection={}; lazy generation retained",
                    fixture.id(),record.id(),record.entrance(),seed,record.selection());
            source.sendSuccess(()->Component.literal("已放置验收门 "+fixture.id()+"，实例="+record.id()+"，维度="+dimension+"，位置="+pos.toShortString()
                    +"，种子="+seed+"。尚未生成地牢；首次实际进入才生成，原边狱概率仍生效。"),false);return 1;
        } catch(Exception error){return failure(source,error);}
    }
    private int failure(CommandSourceStack source,Exception error) {
        ExpeditionBridge.LOGGER.warn("Acceptance command refused or failed: {}",error.toString());
        source.sendFailure(Component.literal("验收操作未完成："+error.getMessage()));return 0;
    }
}
