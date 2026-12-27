package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.dimdev.dimdoors.api.util.Location;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;
import java.io.IOException;
import java.util.UUID;

/** Shared journaled travel. Content generation belongs to FirstVisitService, never to the landing routine. */
public final class ManagedTransit {
    private ManagedTransit(){}
    static boolean live(ServerPlayer player) {
        return player.server.isSameThread() && player.isAlive() && !player.isRemoved() && !player.hasDisconnected()
                && player.server.getPlayerList().getPlayer(player.getUUID())==player;
    }
    public static boolean enterGold(ServerPlayer player,PortalRecord portal) throws IOException {
        return enterResolved(player,portal,beginEntry(player,portal));
    }
    public static TravelOperation beginEntry(ServerPlayer player,PortalRecord portal) throws IOException {
        var data=ExpeditionSavedData.get(player.server);
        var op=data.travel().begin(player.getUUID(),portal.id(),TravelRoute.of(portal.kind(),true),portal.entrance(),portal.entrance(),
                ()->player.server.overworld().getRandom().nextInt(10000));
        if(op.state()==TravelOperation.State.PREPARED){
            RiftFaceSync.departing(player);
            op.checkpointEntry(portal,()->PortalCheckpoint.write(player.server,data));
        }
        return op;
    }
    public static boolean enterResolved(ServerPlayer player,PortalRecord portal,TravelOperation op) throws IOException {
        var ledger=ExpeditionSavedData.get(player.server).travel();
        if(!live(player)||ledger.owned(player.getUUID(),op.id())!=op||!op.belongsTo(portal)
                ||op.route()!=TravelRoute.of(portal.kind(),true))return false;
        if(op.state()==TravelOperation.State.LANDED)return true;
        if(ledger.hasLanded(player.getUUID()) || ledger.moving(player.getUUID()) || !FirstVisitService.nearEntrance(player,portal))return false;
        if(op.outcome()==TravelOperation.Outcome.LIMBO)return divert(player,portal,op,portal.entrance());
        if(portal.phase()!=PortalRecord.Phase.READY || !GoldPortalService.nativeIdentityMatches(player.server,portal))return false;
        var arrival=portal.destination().arrival();var world=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(arrival.dimension())));
        if(world==null)return false;
        var content=portal.selection()==null?null:portal.selection().content();
        boolean eastRim=content!=null && content.provider().usesStructurePipeline()
                && content.environment().entryMode()==DungeonSpec.EntryMode.PERIMETER && portal.exits().contains(arrival);
        var landing=SafeLanding.explorationEntry(player,world,new BlockPos(arrival.x(),arrival.y(),arrival.z()),portal.destination().bounds(),eastRim);
        if(landing.isEmpty()){unavailable(player);return false;}
        return perform(player,portal,op,SafeLanding.site(world,landing.get().feet()),landing.get().forward().toYRot(),0,portal.entrance());
    }
    public static boolean leave(ServerPlayer player,UUID portalId,Location source) {
        if(!live(player)||LandingClaim.moving(player.getUUID()))return false;
        var data=ExpeditionSavedData.get(player.server);var portal=data.get(portalId);
        if(portal==null || source==null || !portal.exits().contains(GoldPortalService.site(source))
                || !GoldPortalService.inside(portal,player) || !GoldPortalService.nativeIdentityMatches(player.server,portal))return false;
        var departure=GoldPortalService.site(source);
        if(!near(player,departure))return false;
        if(portal.phase()!=PortalRecord.Phase.READY && portal.phase()!=PortalRecord.Phase.CLOSING && portal.phase()!=PortalRecord.Phase.CLOSED)return false;
        try {
            // Existing-space transport may bring a visitor without using the overworld door. Its owning entrance is the fallback anchor.
            var anchor=portal.returnAnchor(player.getUUID());if(anchor==null){anchor=portal.entrance();portal.bindReturnAnchor(player.getUUID(),anchor);}
            var op=data.travel().begin(player.getUUID(),portal.id(),TravelRoute.of(portal.kind(),false),GoldPortalService.site(source),anchor,
                    ()->player.server.overworld().getRandom().nextInt(10000));
            if(!op.belongsTo(portal))return false;
            if(op.state()==TravelOperation.State.LANDED)return true;
            RiftFaceSync.departing(player);
            data.setDirty();PortalCheckpoint.write(player.server,data);
            if(op.outcome()==TravelOperation.Outcome.LIMBO)return divert(player,portal,op,departure);
            var landing=SafeLanding.source(player,op.anchor(),op.id().getMostSignificantBits()^op.id().getLeastSignificantBits());
            if(landing.isEmpty()){unavailable(player);return false;}
            return perform(player,portal,op,landing.get(),player.getYRot(),player.getXRot(),departure);
        } catch(TravelLedger.ArrivalNotClearedException waiting) {
            TransitNotice.waiting(player);return false;
        } catch(Exception failure) {
            ExpeditionBridge.LOGGER.error("Managed exit failed for {}; keeping persisted transit outcome",portalId,failure);
            unavailable(player);return false;
        }
    }
    private static boolean divert(ServerPlayer player,PortalRecord portal,TravelOperation op,PortalRecord.Site departure) throws IOException {
        var landing=SafeLanding.limbo(player,op.anchor(),op.id().getMostSignificantBits()^op.id().getLeastSignificantBits());
        if(landing.isEmpty()){unavailable(player);return false;}
        return perform(player,portal,op,landing.get(),player.getYRot(),player.getXRot(),departure);
    }
    private static boolean near(ServerPlayer player,PortalRecord.Site source) {
        var pos=player.blockPosition();
        return player.level().dimension().location().toString().equals(source.dimension())
                && Math.abs((long)pos.getX()-source.x())<=3 && Math.abs((long)pos.getY()-source.y())<=3
                && Math.abs((long)pos.getZ()-source.z())<=3;
    }
    private static boolean routeClear(ServerPlayer player,PortalRecord portal,TravelOperation op,
                                      net.minecraft.server.level.ServerLevel world,BlockPos feet) {
        if((!op.route().entering() || op.outcome()!=TravelOperation.Outcome.LIMBO)
                && !GoldPortalService.nativeIdentityMatches(player.server,portal))return false;
        if(op.outcome()==TravelOperation.Outcome.LIMBO)return true;
        if(!op.route().entering())return SafeLanding.sourceTerrain(player,world,feet);
        var d=portal.destination();var start=d.arrival();
        return EntryApproach.stillClear(new BlockPos(start.x(),start.y(),start.z()),feet,
                pos->SafeLanding.connectionClear(player,world,pos,d.bounds()) && SafeLanding.safe(player,world,pos));
    }
    private static boolean perform(ServerPlayer player,PortalRecord portal,TravelOperation op,PortalRecord.Site landing,
                                   float yaw,float pitch,PortalRecord.Site departure) throws IOException {
        var world=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(landing.dimension())));
        if(world==null || !live(player) || !op.belongsTo(portal))return false;
        var data=ExpeditionSavedData.get(player.server);
        var ledger=data.travel();
        if(!ledger.acquire(player.getUUID(),op))return false;
        try {
            var feet=new BlockPos(landing.x(),landing.y(),landing.z());
            if(!SafeLanding.available(player,world,feet)){unavailable(player);return false;}
            op.bindLanding(landing);
            if(!op.canConfirm(portal))throw new IllegalStateException("Landing is outside the owned trip");
            data.setDirty();PortalCheckpoint.write(player.server,data);
            var marker=player.getPersistentData();
            try(var claim=SafeLanding.claim(player,world,feet)) {
                if(claim==null)return false;
                player.stopRiding();
                // Dismount callbacks can change the destination or the connected player.
                if(!live(player) || data.get(portal.id())!=portal || !op.canConfirm(portal)
                        || player.isPassenger() || ledger.owned(player.getUUID(),op.id())!=op
                        || !(op.route().entering()?FirstVisitService.nearEntrance(player,portal)
                            :GoldPortalService.inside(portal,player) && portal.exits().contains(departure) && near(player,departure))
                        || !SafeLanding.available(player,world,feet) || !routeClear(player,portal,op,world,feet))return false;
                if(op.outcome()==TravelOperation.Outcome.LIMBO) {
                    var a=op.anchor();
                    var origin=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(a.dimension())));
                    if(origin==null)return false;
                    DimensionalRegistry.getRiftRegistry().setOverworldRift(player.getUUID(),new Location(origin,new BlockPos(a.x(),a.y(),a.z())));
                }
                RiftFaceSync.approaching(player,world,landing);
                marker.putUUID(TravelEvents.PLAYER_MARKER,op.id());
                player.teleportTo(world,landing.x()+0.5,landing.y(),landing.z()+0.5,yaw,pitch);
            } finally {
                // A cancelled move must not later commit when the visitor walks into the intended block.
                if(!atLanding(player,op) && marker.hasUUID(TravelEvents.PLAYER_MARKER)
                        && op.id().equals(marker.getUUID(TravelEvents.PLAYER_MARKER)))marker.remove(TravelEvents.PLAYER_MARKER);
            }
            if(!live(player)||!atLanding(player,op))return false;
            player.setDeltaMovement(Vec3.ZERO);player.fallDistance=0;player.setPortalCooldown(1);
            // Persist the player's actual position before committing the receipt.
            player.server.getPlayerList().saveAll();
            finish(player,portal,op);PortalCheckpoint.write(player.server,data);return true;
        } finally {ledger.release(op);}
    }
    public static boolean atLanding(ServerPlayer player,TravelOperation op) {
        var p=op.landing();return p!=null && player.level().dimension().location().toString().equals(p.dimension())
                && player.blockPosition().equals(new BlockPos(p.x(),p.y(),p.z()));
    }
    public static void finish(ServerPlayer player,PortalRecord portal,TravelOperation op) {
        var data=ExpeditionSavedData.get(player.server);
        if(!live(player) || data.get(portal.id())!=portal || data.travel().owned(player.getUUID(),op.id())!=op
                || !op.canConfirm(portal) || !atLanding(player,op)
                || (op.outcome()!=TravelOperation.Outcome.LIMBO || !op.route().entering())
                    && !GoldPortalService.nativeIdentityMatches(player.server,portal))
            throw new IllegalStateException("Cannot commit unrelated transit or unobserved arrival");
        if(op.state()==TravelOperation.State.LANDED)return;
        if(data.travel().hasLanded(player.getUUID()))throw new TravelLedger.ArrivalNotClearedException();
        portal.livingVisit(player.getUUID(),false);
        if(op.outcome()==TravelOperation.Outcome.LIMBO)portal.visits().entered(player.getUUID());
        else if(op.route().entering()){
            portal.entered(player.getUUID());
            // First real landing in a managed exploration instance confirms the early-expedition node.
            // Gold reward rooms are not exploration instances; the grant is idempotent and pack-optional.
            if(portal.kind()!=PortalKind.GOLD)ProgressionGrants.grantEarlyExpedition(player);
        }
        else if(portal.visits().hasParticipant(player.getUUID()))portal.visits().confirmedSafeExit(player.getUUID());
        op.landed(player.server.overworld().getGameTime());ExpeditionSavedData.get(player.server).setDirty();
    }
    private static void unavailable(ServerPlayer player) {
        TransitNotice.show(player,"暂时无法完成安全传送，已保留当前位置和返回记录。请稍后重试。");
    }
}
