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
        if(ledger.owned(player.getUUID(),op.id())!=op||!portal.id().equals(op.portal())
                ||op.route()!=TravelRoute.of(portal.kind(),true))return false;
        if(op.state()==TravelOperation.State.LANDED)return true;
        if(ledger.hasLanded(player.getUUID()))return false;
        if(op.outcome()==TravelOperation.Outcome.LIMBO)return divert(player,portal,op);
        if(portal.phase()!=PortalRecord.Phase.READY || !GoldPortalService.nativeIdentityMatches(player.server,portal))return false;
        var arrival=portal.destination().arrival();var world=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(arrival.dimension())));
        if(world==null)return false;
        var content=portal.selection()==null?null:portal.selection().content();
        boolean eastRim=content!=null && content.provider().usesStructurePipeline()
                && content.environment().entryMode()==DungeonSpec.EntryMode.PERIMETER && portal.exits().contains(arrival);
        var landing=SafeLanding.explorationEntry(player,world,new BlockPos(arrival.x(),arrival.y(),arrival.z()),portal.destination().bounds(),eastRim);
        if(landing.isEmpty()){unavailable(player);return false;}
        return perform(player,portal,op,SafeLanding.site(world,landing.get().feet()),landing.get().forward().toYRot(),0);
    }
    public static boolean leave(ServerPlayer player,UUID portalId,Location source) {
        var data=ExpeditionSavedData.get(player.server);var portal=data.get(portalId);
        if(portal==null || source==null || !portal.exits().contains(GoldPortalService.site(source))
                || !GoldPortalService.inside(portal,player) || !GoldPortalService.nativeIdentityMatches(player.server,portal))return false;
        var physical=player.blockPosition();
        if(Math.abs((long)physical.getX()-source.pos.getX())>3 || Math.abs((long)physical.getY()-source.pos.getY())>3
                || Math.abs((long)physical.getZ()-source.pos.getZ())>3)return false;
        if(portal.phase()!=PortalRecord.Phase.READY && portal.phase()!=PortalRecord.Phase.CLOSING && portal.phase()!=PortalRecord.Phase.CLOSED)return false;
        try {
            // Existing-space transport may bring a visitor without using the overworld door. Its owning entrance is the fallback anchor.
            var anchor=portal.returnAnchor(player.getUUID());if(anchor==null){anchor=portal.entrance();portal.bindReturnAnchor(player.getUUID(),anchor);}
            var op=data.travel().begin(player.getUUID(),portal.id(),TravelRoute.of(portal.kind(),false),GoldPortalService.site(source),anchor,
                    ()->player.server.overworld().getRandom().nextInt(10000));
            if(op.state()==TravelOperation.State.LANDED)return true;
            RiftFaceSync.departing(player);
            data.setDirty();PortalCheckpoint.write(player.server,data);
            if(op.outcome()==TravelOperation.Outcome.LIMBO)return divert(player,portal,op);
            var landing=SafeLanding.source(player,op.anchor(),op.id().getMostSignificantBits()^op.id().getLeastSignificantBits());
            if(landing.isEmpty()){unavailable(player);return false;}
            return perform(player,portal,op,landing.get());
        } catch(TravelLedger.ArrivalNotClearedException waiting) {
            TransitNotice.waiting(player);return false;
        } catch(Exception failure) {
            ExpeditionBridge.LOGGER.error("Managed exit failed for {}; keeping persisted transit outcome",portalId,failure);
            unavailable(player);return false;
        }
    }
    private static boolean divert(ServerPlayer player,PortalRecord portal,TravelOperation op) throws IOException {
        var landing=SafeLanding.limbo(player,op.anchor(),op.id().getMostSignificantBits()^op.id().getLeastSignificantBits());
        if(landing.isEmpty()){unavailable(player);return false;}
        var a=op.anchor();
        // The Limbo escape pointer carries its own world; write it in the player's recorded source dimension.
        var sourceWorld=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(a.dimension())));
        if(sourceWorld==null){unavailable(player);return false;}
        DimensionalRegistry.getRiftRegistry().setOverworldRift(player.getUUID(),new Location(sourceWorld,new BlockPos(a.x(),a.y(),a.z())));
        return perform(player,portal,op,landing.get());
    }
    private static boolean perform(ServerPlayer player,PortalRecord portal,TravelOperation op,PortalRecord.Site landing) throws IOException {
        return perform(player,portal,op,landing,player.getYRot(),player.getXRot());
    }
    private static boolean perform(ServerPlayer player,PortalRecord portal,TravelOperation op,PortalRecord.Site landing,float yaw,float pitch) throws IOException {
        var world=player.server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(landing.dimension())));
        if(world==null || !SafeLanding.safe(player,world,new BlockPos(landing.x(),landing.y(),landing.z())))return false;
        var data=ExpeditionSavedData.get(player.server);op.bindLanding(landing);data.setDirty();PortalCheckpoint.write(player.server,data);
        player.getPersistentData().putUUID(TravelEvents.PLAYER_MARKER,op.id());
        RiftFaceSync.approaching(player,world,landing);
        player.stopRiding();player.teleportTo(world,landing.x()+0.5,landing.y(),landing.z()+0.5,yaw,pitch);
        if(!atLanding(player,op))return false;
        // Only managed arrivals use the one-tick guard. Native living-space travel keeps its own cooldown.
        player.setDeltaMovement(Vec3.ZERO);player.fallDistance=0;player.setPortalCooldown(1);
        // Persist actual player position before committing. A restart at the planned landing can reconcile an uncommitted operation.
        player.server.getPlayerList().saveAll();
        finish(player,portal,op);PortalCheckpoint.write(player.server,data);return true;
    }
    public static boolean atLanding(ServerPlayer player,TravelOperation op) {
        var p=op.landing();return p!=null && player.level().dimension().location().toString().equals(p.dimension())
                && Math.abs(player.getX()-(p.x()+0.5))<1 && Math.abs(player.getY()-p.y())<1 && Math.abs(player.getZ()-(p.z()+0.5))<1;
    }
    public static void finish(ServerPlayer player,PortalRecord portal,TravelOperation op) {
        if(!player.getUUID().equals(op.player())||!portal.id().equals(op.portal())||op.route().living()
                ||op.route()!=TravelRoute.of(portal.kind(),op.route().entering())||!atLanding(player,op))
            throw new IllegalStateException("Cannot commit unrelated transit or unobserved arrival");
        if(op.state()==TravelOperation.State.LANDED)return;
        portal.bindReturnAnchor(player.getUUID(),op.anchor());portal.livingVisit(player.getUUID(),false);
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
