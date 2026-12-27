package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.*;
import dev.expedition.bridge.content.wda.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.api.util.Location;
import java.util.*;

/** One active build per server; visitors keep their own persisted operation while sharing one pinned instance. */
public final class FirstVisitService {
    public static final FirstVisitService INSTANCE=new FirstVisitService();
    private record Build(PortalRecord portal,NativeRoomBuild nativeRoom,BuildCueSync cue,FirstVisitWaiters waiters){}
    private final Map<MinecraftServer,Build> active=new IdentityHashMap<>();
    private FirstVisitService(){}

    public boolean enter(ServerPlayer player,UUID id,Location source) {
        if(!ManagedTransit.live(player)||LandingClaim.moving(player.getUUID()))return false;
        var server=player.server;var data=ExpeditionSavedData.get(server);var portal=data.get(id);
        if(portal==null || portal.kind()==PortalKind.GOLD || source==null || !portal.entrance().equals(GoldPortalService.site(source))
                || !nearEntrance(player,portal))return false;
        if(portal.phase()==PortalRecord.Phase.FAILED) {
            message(player,"这处空间生成失败，已停止等待并保留现场。请联系管理员；不会自动重建。");return false;
        }
        boolean preparing=portal.phase()==PortalRecord.Phase.PREPARING;
        if(!preparing && portal.phase()!=PortalRecord.Phase.NEW && portal.phase()!=PortalRecord.Phase.GENERATING && portal.phase()!=PortalRecord.Phase.READY)return false;
        var catalog=dev.expedition.bridge.worldgen.TowerRouting.catalog(server);
        if(portal.phase()==PortalRecord.Phase.NEW && (portal.selection()==null && !catalog.enabled()
                || dev.expedition.bridge.worldgen.TowerRouting.blockedForBuild(server))) {
            message(player,"这扇探索门尚未开放。");return false;
        }
        // Declining a busy door must not register a visitor, roll a journey or pin an unrelated room.
        if(portal.phase()==PortalRecord.Phase.NEW && (active.containsKey(server) || WdaBuildQueue.INSTANCE.busy(server))) {
            message(player,"另一处空间正在形成，请稍后重试。");return false;
        }
        var build=active.get(server);
        if((preparing||portal.phase()==PortalRecord.Phase.GENERATING) && (build==null || build.portal()!=portal)) {
            message(player,"未找到这扇门的生成任务，请联系管理员。");return false;
        }
        try {
            var operation=ManagedTransit.beginEntry(player,portal);
            // A Limbo diversion never pins content, allocates a pocket, or starts a building job.
            if(operation.state()==TravelOperation.State.LANDED || operation.outcome()==TravelOperation.Outcome.LIMBO)
                return ManagedTransit.enterResolved(player,portal,operation);
            if(portal.phase()==PortalRecord.Phase.READY)return ManagedTransit.enterResolved(player,portal,operation);
            if(portal.phase()==PortalRecord.Phase.NEW) {
                if(portal.selection()==null) {
                    portal.selectContent(catalog.select(portal));
                    data.setDirty();PortalCheckpoint.write(server,data);
                }
                start(server,portal,operation);
            } else {
                build.waiters().join(operation);
            }
            message(player,"空间正在形成，请在门旁稍候。");return false;
        } catch(TravelLedger.ArrivalNotClearedException waiting) {
            TransitNotice.waiting(player);return false;
        } catch(Exception failure) {
            ExpeditionBridge.LOGGER.error("Exploration entrance {} unavailable; selection and travel outcomes retained",id,failure);
            // A fresh pre-allocation failure is a bounded retry, not a quarantine.
            if(portal.phase()==PortalRecord.Phase.NEW && portal.destination()==null && portal.failure().isBlank()) {
                classify(server,portal,failure);
                PortalCheckpoint.afterFailure(server,data,failure);
            }
            message(player,"空间暂不可用。已有地牢不会被重置。");return false;
        }
    }
    public boolean busy(MinecraftServer server){return active.containsKey(server);}
    private void start(MinecraftServer server,PortalRecord portal,TravelOperation first) throws Exception {
        var data=ExpeditionSavedData.get(server);var spec=portal.selection().content();
        portal.beginRetryAttempt();
        var cue=new BuildCueSync(portal);
        var waiters=new FirstVisitWaiters(portal.id(),portal.kind());
        waiters.join(first);
        active.put(server,new Build(portal,null,cue,waiters));
        cue.publish(server,BuildProgress.START);
        try {
            if(spec.provider()==DungeonSpec.Provider.NATIVE) {
                // Validation runs while the instance is still NEW: a failure here is retryable, before any pocket work.
                NativeRoomProvider.validate(spec);
                portal.preparationStarted(spec.target());data.setDirty();PortalCheckpoint.write(server,data);
                new NativeRoomProvider().generate(server,portal,spec);
                portal.generationStarted();data.setDirty();PortalCheckpoint.write(server,data);
                active.put(server,new Build(portal,new NativeRoomBuild(server,portal),cue,waiters));
            } else {
                var e=spec.environment();
                WdaBuildQueue.INSTANCE.enqueue(server,portal,ResourceLocation.parse(spec.target()),
                        new WdaStructurePlanner.Environment(e.firstFreeY(),e.padding(),e.rim(),e.foundationDepth(),e.surface(),e.waterDepth(),e.boarding(),e.entryMode()))
                        .whenComplete((result,error)->{
                            if(error!=null){failed(server,portal,error);return;}
                            try {
                                cue.publish(server,BuildProgress.SAVING);
                                if(e.entryMode().interior())new WdaExitInstaller().installInterior(server,portal,result.interiorSites());
                                else new WdaExitInstaller().install(server,portal,result.island(),spec.exits());
                                ready(server,portal);
                            } catch(Exception failure){failed(server,portal,failure);}
                        });
            }
        } catch(Exception failure){failed(server,portal,failure);throw failure;}
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        var server=event.getServer();var build=active.get(server);
        if(build==null)return;
        build.waiters().retain(id->{
            var player=server.getPlayerList().getPlayer(id);
            return player!=null && ManagedTransit.live(player)
                    && build.portal().visits().presence(id)==VisitLedger.Presence.ENTERING
                    && nearEntrance(player,build.portal());
        });
        build.cue().sample(server,()->build.nativeRoom()!=null ? build.nativeRoom().progress()
                : WdaBuildQueue.INSTANCE.progress(server,build.portal().id()));
        if(build.nativeRoom()==null)return;
        try { if(build.nativeRoom().step())ready(server,build.portal()); }
        catch(Exception failure){failed(server,build.portal(),failure);}
    }
    private void ready(MinecraftServer server,PortalRecord portal) throws Exception {
        var build=active.get(server);
        if(build==null || build.portal()!=portal)throw new IllegalStateException("Lost first visit owner");
        if(build.nativeRoom()!=null)build.cue().publish(server,BuildProgress.SAVING);
        GenerationActivation.activate(server,portal);
        active.remove(server,build);
        if(portal.phase()!=PortalRecord.Phase.READY)return;
        build.cue().publish(server,BuildProgress.READY);
        var data=ExpeditionSavedData.get(server);
        for(var player:List.copyOf(server.getPlayerList().getPlayers())) {
            try {
                if(!ManagedTransit.live(player)||portal.visits().presence(player.getUUID())!=VisitLedger.Presence.ENTERING||!nearEntrance(player,portal))continue;
                var op=data.travel().pending(player.getUUID(),portal.id(),TravelRoute.of(portal.kind(),true));
                if(build.waiters().permits(player.getUUID(),op))ManagedTransit.enterResolved(player,portal,op);
            }
            catch(Exception failure){ExpeditionBridge.LOGGER.error("Prepared instance {} remains ready; player transit can retry",portal.id(),failure);}
        }
    }
    private void failed(MinecraftServer server,PortalRecord portal,Throwable failure) {
        var build=active.get(server);
        if(build!=null && build.portal().id().equals(portal.id())) {
            active.remove(server);
            build.cue().publish(server,BuildProgress.FAILED);
        }
        var data=ExpeditionSavedData.get(server);
        if(portal.phase()!=PortalRecord.Phase.FAILED && portal.phase()!=PortalRecord.Phase.CLOSING && portal.phase()!=PortalRecord.Phase.CLOSED
                && !(portal.phase()==PortalRecord.Phase.NEW && portal.destination()==null && !portal.failure().isBlank())) {
            // Already classified by the enqueue path or a previous attempt; fresh failures classify once.
            classify(server,portal,failure);
        }
        PortalCheckpoint.afterFailure(server,data,failure);
        if(portal.phase()==PortalRecord.Phase.FAILED)
            ExpeditionBridge.LOGGER.error("Instance {} quarantined; no content replacement, regeneration or cleanup",portal.id(),failure);
        else
            ExpeditionBridge.LOGGER.warn("Instance {} generation retryable ({} of {}); pinned content, seed and travel outcomes retained",
                    portal.id(),portal.generationAttempts(),PortalRecord.MAX_GENERATION_ATTEMPTS,failure);
        var failed=portal.phase()==PortalRecord.Phase.FAILED;
        for(var player:server.getPlayerList().getPlayers())
            if(portal.visits().presence(player.getUUID())==VisitLedger.Presence.ENTERING)
                player.sendSystemMessage(Component.literal(failed
                        ?"空间生成失败，已停止等待并保留现场。实例："+portal.id()+"。请联系管理员；不会自动重建。"
                        :"空间生成暂时失败，可以稍后重试；内容和入口不会改变。实例："+portal.id()));
    }
    /** Single classification point: pre-allocation failures retry bounded, everything else quarantines. */
    private static void classify(MinecraftServer server,PortalRecord portal,Throwable failure) {
        var data=ExpeditionSavedData.get(server);
        if(portal.destination()==null && portal.phase()==PortalRecord.Phase.NEW && portal.failure().isBlank())
            portal.retryableFailure(failure.toString());
        else portal.quarantine(failure.toString());
        data.setDirty();
    }
    @SubscribeEvent public void stopping(ServerStoppingEvent event) {
        var build=active.get(event.getServer());
        // The queue owns PREPARING (including the bounded retry on stop).
        if(build!=null && build.portal().phase()==PortalRecord.Phase.PREPARING && WdaBuildQueue.INSTANCE.busy(event.getServer()))return;
        if(build!=null)failed(event.getServer(),build.portal(),new IllegalStateException("Stopped during first-visit generation"));
    }
    public static boolean nearEntrance(ServerPlayer player,PortalRecord portal) {
        var a=portal.entrance();var p=player.blockPosition();
        return player.level().dimension().location().toString().equals(a.dimension()) && Math.abs((long)p.getX()-a.x())<=3
                && Math.abs((long)p.getY()-a.y())<=3 && Math.abs((long)p.getZ()-a.z())<=3;
    }
    private static void message(ServerPlayer player,String text){TransitNotice.show(player,text);}
}
