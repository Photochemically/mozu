package dev.expedition.bridge.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;

/** Called only where native private-pocket exit would otherwise send a broken link to Limbo. */
public final class LivingReturnFallback {
    private LivingReturnFallback(){}
    public static boolean returnWithoutLimbo(Entity entity) {
        if(!(entity instanceof ServerPlayer player) || !ManagedTransit.live(player)
                || LandingClaim.moving(player.getUUID()))return false;
        var source=player.serverLevel();
        var previous=DimensionalRegistry.getRiftRegistry().getPrivatePocketExit(player.getUUID());
        if(previous!=null && player.server.getLevel(previous.world)!=null) {
            var world=player.server.getLevel(previous.world);
            var safe=SafeLanding.nearConnection(player,world,previous.pos,null);
            if(safe.isPresent()) {
                var p=safe.get();
                var feet=new BlockPos(p.x(),p.y(),p.z());
                try(var claim=SafeLanding.claim(player,world,feet)){
                    if(claim==null)return false;
                    player.stopRiding();
                    if(!ManagedTransit.live(player)||player.serverLevel()!=source
                            ||!SafeLanding.available(player,world,feet))return false;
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
