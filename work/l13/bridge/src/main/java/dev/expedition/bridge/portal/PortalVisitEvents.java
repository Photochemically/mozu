package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;
import org.dimdev.dimdoors.world.ModDimensions;

/** Observes actual positions. Living spaces and Limbo retain the original participant until a safe departure. */
public final class PortalVisitEvents {
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        var server=event.getServer();
        if(event.phase!=TickEvent.Phase.END || server==null || server.getTickCount()%20!=0)return;
        var data=ExpeditionSavedData.get(server);
        var players=server.getPlayerList().getPlayers();
        var explorers=players.stream().filter(p->p.isAlive()&&p.level().dimension().equals(ModDimensions.DUNGEON)).toList();
        for(var portal:data.records()) {
            if(portal.phase()==PortalRecord.Phase.CLOSING) { removeLoadedEntrance(server,data,portal);continue; }
            boolean limboOnly=portal.phase()==PortalRecord.Phase.NEW && portal.visits().enteredBefore();
            if(!limboOnly&&portal.phase()!=PortalRecord.Phase.READY)continue;
            // With no outstanding visits only a player already inside a dungeon
            // can establish new participation. Do not scan the overworld per idle room.
            var candidates=portal.visits().hasOutstanding()?players:explorers;
            if(candidates.isEmpty()&&!portal.kind().closesAfterVisit())continue;
            boolean verified=limboOnly;
            // Discover visitors arriving through a different existing link before evaluating closure.
            for(var player:candidates) {
                if(!player.isAlive())continue;
                var before=portal.visits().presence(player.getUUID());
                boolean inside=GoldPortalService.inside(portal,player);
                if(!inside&&(before==null||before==VisitLedger.Presence.EXITED))continue;
                if(!verified){
                    if(!GoldPortalService.nativeIdentityMatches(server,portal))break;
                    verified=true;
                }
                if(inside) {
                    if(portal.returnAnchor(player.getUUID())==null){portal.bindReturnAnchor(player.getUUID(),portal.entrance());data.setDirty();}
                    if(portal.inLivingSpace(player.getUUID())){portal.livingVisit(player.getUUID(),false);data.setDirty();}
                    if(before!=VisitLedger.Presence.ACTIVE) { portal.entered(player.getUUID());data.setDirty(); }
                } else if(before!=null && before!=VisitLedger.Presence.EXITED && outsideExpedition(player)) {
                    if(before==VisitLedger.Presence.ENTERING && FirstVisitService.nearEntrance(player,portal))continue;
                    if(portal.returnAnchor(player.getUUID())!=null)portal.livingVisit(player.getUUID(),false);
                    portal.visits().confirmedSafeExit(player.getUUID());data.setDirty();
                }
            }
            // A direct exit may have already marked the last player EXITED.
            if(!verified&&portal.kind().closesAfterVisit()&&portal.visits().allSafelyExited())
                verified=GoldPortalService.nativeIdentityMatches(server,portal);
            if(verified&&portal.beginClosingIfEmpty()) {
                data.setDirty();
                removeLoadedEntrance(server,data,portal);
            }
        }
    }
    private boolean outsideExpedition(ServerPlayer player) {
        return !ModDimensions.isPocketDimension(player.level().dimension()) && !player.level().dimension().equals(ModDimensions.LIMBO)
                && SafeLanding.safe(player,player.serverLevel(),player.blockPosition());
    }
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer player) {
            var data=ExpeditionSavedData.get(player.server);
            for(var r:data.records()) {
                var old=r.visits().presence(player.getUUID());
                if(old!=VisitLedger.Presence.ACTIVE&&old!=VisitLedger.Presence.ENTERING)continue;
                r.visits().disconnected(player.getUUID());data.setDirty();
            }
        }
    }
    @SubscribeEvent public void death(LivingDeathEvent event) {
        if(event.getEntity() instanceof ServerPlayer player) {
            var data=ExpeditionSavedData.get(player.server);
            for(var r:data.records()) {
                var old=r.visits().presence(player.getUUID());
                if(old==null||old==VisitLedger.Presence.EXITED||old==VisitLedger.Presence.AWAITING_RESPAWN)continue;
                r.visits().died(player.getUUID());data.setDirty();
            }
        }
    }
    private void removeLoadedEntrance(MinecraftServer server, ExpeditionSavedData data, PortalRecord portal) {
        var site=portal.entrance();var pos=new BlockPos(site.x(),site.y(),site.z());
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(site.dimension())));
        if(level==null)return;
        try {
            var action=EntranceInspection.inspect(level,portal).retirement(portal);
            if(action==EntranceInspection.Action.WAIT)return;
            if(action!=EntranceInspection.Action.FINISH){
                // Save the closing intent before any world write. Remove the upper
                // half first, so after an interruption the lower still proves ownership.
                PortalCheckpoint.write(server,data);
                int flags=Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE;
                if(action==EntranceInspection.Action.REMOVE_PAIR
                        &&!ManagedBlockWrites.setEntranceBlock(level,portal,pos.above(),Blocks.AIR.defaultBlockState(),flags))return;
                // A block change may have invoked another mod. Recheck before unlinking.
                if(EntranceInspection.inspect(level,portal).retirement(portal)!=EntranceInspection.Action.REMOVE_LOWER)return;
                if(!(level.getBlockEntity(pos) instanceof EntranceRiftBlockEntity rift)
                        ||!(rift.getDestination() instanceof ManagedEntranceTarget target)||!portal.id().equals(target.portalId()))return;
                rift.unregister();
                if(!ManagedBlockWrites.setEntranceBlock(level,portal,pos,Blocks.AIR.defaultBlockState(),flags))return;
                if(EntranceInspection.inspect(level,portal).retirement(portal)!=EntranceInspection.Action.FINISH)return;
            }
            portal.entranceRemoved();data.setDirty();
        } catch(java.io.IOException|RuntimeException failure) {
            dev.expedition.bridge.ExpeditionBridge.LOGGER.error("Special entrance closure deferred for {}",portal.id(),failure);
        }
    }
}
