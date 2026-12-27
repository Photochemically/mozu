package dev.expedition.bridge.portal;

import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.dimdev.dimdoors.world.ModDimensions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;

/** Called only where native private-pocket exit would otherwise send a broken link to Limbo. */
public final class LivingReturnFallback {
    private LivingReturnFallback(){}
    // An ordinary dimension has no pocket boundary. A missing pocket is never an unbounded search.
    private record Origin(int id,BlockBounds bounds,java.util.UUID owner) {}
    private static Origin origin(ServerLevel world,BlockPos pos) {
        var dim=world.dimension();
        if(dim!=ModDimensions.DUNGEON && dim!=ModDimensions.PUBLIC && dim!=ModDimensions.PERSONAL)
            return new Origin(-1,null,null);
        var pocket=DimensionalRegistry.getPocketDirectory(dim).getPocketAt(pos);
        if(pocket==null)return null;
        var box=pocket.getBox();
        var bounds=new BlockBounds(box.minX(),box.minY(),box.minZ(),box.maxX(),box.maxY(),box.maxZ());
        if(!bounds.contains(pos.getX(),pos.getY(),pos.getZ()))return null;
        if(!pocket.hasAddon(PocketIdentity.ID))return new Origin(pocket.getId(),bounds,null);
        PocketIdentity identity=pocket.getAddon(PocketIdentity.ID);
        var portal=ExpeditionSavedData.get(world.getServer()).get(identity.portalId());
        if(dim!=ModDimensions.DUNGEON || portal==null || portal.phase()!=PortalRecord.Phase.READY
                || !GoldPortalService.nativeIdentityMatches(world.getServer(),portal)
                || portal.destination().nativePocketId()!=pocket.getId())return null;
        return new Origin(pocket.getId(),bounds,portal.id());
    }

    public static boolean returnWithoutLimbo(Entity entity) {
        if(!(entity instanceof ServerPlayer player) || !ManagedTransit.live(player)
                || LandingClaim.moving(player.getUUID()))return false;
        var source=player.serverLevel();
        var previous=DimensionalRegistry.getRiftRegistry().getPrivatePocketExit(player.getUUID());
        if(previous!=null && player.server.getLevel(previous.world)!=null) {
            var world=player.server.getLevel(previous.world);
            var anchor=previous.pos.immutable();
            var area=origin(world,anchor);
            var safe=area==null?java.util.Optional.<PortalRecord.Site>empty():
                    SafeLanding.nearConnection(player,world,anchor,area.bounds());
            if(safe.isPresent()) {
                var p=safe.get();
                var feet=new BlockPos(p.x(),p.y(),p.z());
                try(var claim=SafeLanding.claim(player,world,feet)){
                    if(claim==null)return false;
                    player.stopRiding();
                    var current=DimensionalRegistry.getRiftRegistry().getPrivatePocketExit(player.getUUID());
                    if(!ManagedTransit.live(player)||player.serverLevel()!=source||player.isPassenger()
                            ||current==null||current.world!=world.dimension()||!anchor.equals(current.pos)
                            ||!area.equals(origin(world,anchor))||!SafeLanding.connectionClear(player,world,feet,area.bounds())
                            ||!SafeLanding.available(player,world,feet)||!SafeLanding.returnTerrain(player,world,feet))return false;
                    player.teleportTo(world,p.x()+0.5,p.y(),p.z()+0.5,player.getYRot(),player.getXRot());
                    if(!ManagedTransit.live(player)||player.serverLevel()!=world||!player.blockPosition().equals(feet))return false;
                    player.setDeltaMovement(Vec3.ZERO);player.fallDistance=0;player.setPortalCooldown();
                    return true;
                }
            }
        }
        player.displayClientMessage(Component.literal("生活空间的返回连接已失效，且附近没有安全落点。请修复连接；本次不会进入边狱。"),false);
        return false;
    }
}
