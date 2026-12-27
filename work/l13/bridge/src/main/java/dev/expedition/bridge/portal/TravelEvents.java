package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import java.util.*;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

public final class TravelEvents {
    public static final String PLAYER_MARKER="expedition_bridge_transit";
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        var server=event.getServer();var data=ExpeditionSavedData.get(server);
        for(var player:server.getPlayerList().getPlayers()) {
            if(!ManagedTransit.live(player))continue;
            // Pending operations from other failed doors remain journaled; they never reroll or block unrelated doors.
            var marker=player.getPersistentData();
            if(marker.hasUUID(PLAYER_MARKER)){
                var op=data.travel().owned(player.getUUID(),marker.getUUID(PLAYER_MARKER));
                if(op==null || op.state()!=TravelOperation.State.PREPARED || op.route().living()
                        || !ManagedTransit.atLanding(player,op))marker.remove(PLAYER_MARKER);
                else {
                    var portal=data.get(op.portal());
                    if(!op.canConfirm(portal))marker.remove(PLAYER_MARKER);
                    else try { ManagedTransit.finish(player,portal,op);PortalCheckpoint.write(server,data); }
                    catch(Exception failure){ExpeditionBridge.LOGGER.error("Cannot reconcile transit {}",op.id(),failure);}
                }
            }
            if(data.travel().hasLanded(player.getUUID()) && data.travel().releaseIfClear(player.getUUID(),
                    ManagedTriggerClearance.isClear(player,data),server.overworld().getGameTime()))data.setDirty();
        }
    }
    // The pre-event can be cancelled. Keep only a transient location hint, and
    // change the ledger solely on the corresponding confirmed world change.
    private record Departure(int tick,String to,PortalRecord.Site from){}
    private final Map<ServerPlayer,Departure> departures=new WeakHashMap<>();
    @SubscribeEvent public void leavingPocket(EntityTravelToDimensionEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player)||!player.server.isSameThread())return;
        departures.remove(player);
        if(!player.level().dimension().equals(ModDimensions.DUNGEON)
                ||(!event.getDimension().equals(ModDimensions.PUBLIC)&&!event.getDimension().equals(ModDimensions.PERSONAL)))return;
        departures.put(player,new Departure(player.server.getTickCount(),event.getDimension().location().toString(),
                SafeLanding.site(player.serverLevel(),player.blockPosition())));
    }

    static PortalRecord livingOrigin(Collection<PortalRecord> records,UUID player,PortalRecord.Site from) {
        PortalRecord result=null;
        for(var portal:records) {
            if(portal.destination()==null||portal.returnAnchor(player)==null)continue;
            var state=portal.visits().presence(player);
            if(state==null||state==VisitLedger.Presence.EXITED||state==VisitLedger.Presence.ENTERING)continue;
            // Some transports omit the pre-event. Only an unambiguous active
            // participant can be attributed without the physical source.
            boolean match=from!=null?NativeRiftPlan.inside(portal.destination(),from):state==VisitLedger.Presence.ACTIVE;
            if(!match)continue;
            if(result!=null)return null;
            result=portal;
        }
        return result;
    }
    @SubscribeEvent public void dimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        var departure=departures.remove(player);
        var target=player.level().dimension();
        boolean living=target.equals(ModDimensions.PUBLIC)||target.equals(ModDimensions.PERSONAL);
        if(!target.equals(ModDimensions.DUNGEON)&&!(living&&event.getFrom().equals(ModDimensions.DUNGEON)))return;
        var data=ExpeditionSavedData.get(player.server);boolean changed=false;
        var id=player.getUUID();
        if(living) {
            var from=departure!=null&&departure.tick()==player.server.getTickCount()
                    &&departure.to().equals(target.location().toString())?departure.from():null;
            var origin=livingOrigin(data.records(),id,from);
            if(origin!=null&&!origin.inLivingSpace(id)){
                origin.livingVisit(id,true);changed=true;
            }
        } else for(var portal:data.records()) {
            if(portal.inLivingSpace(id)&&GoldPortalService.inside(portal,player)){
                portal.livingVisit(id,false);changed=true;
            }
        }
        if(changed) {
            data.setDirty();
            try { PortalCheckpoint.write(player.server,data); }
            catch(java.io.IOException failure){ExpeditionBridge.LOGGER.error("Cannot checkpoint living-space exploration context",failure);}
        }
    }
}
