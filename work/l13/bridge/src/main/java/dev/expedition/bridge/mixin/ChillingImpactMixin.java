package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PocketImpact;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.eventbus.api.Event;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

/** BiC 1.7.5 reads the victim's Y again after the first teleport. Guard both
 * invocations, leaving the native attack, random roll, particles and stun intact. */
@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.procedures.ChillingHorrorMobAttacksProcedure",remap=false)
public abstract class ChillingImpactMixin {
    @org.spongepowered.asm.mixin.Unique private static final String ATTACK="execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)V";

    @Group(name="expedition$impactentity",min=1,max=1)
    @Redirect(method=ATTACK,at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;m_6021_(DDD)V"),
            require=0,allow=1,remap=false)
    private static void expedition$impactMove(Entity entity,double x,double y,double z,
            Event event,LevelAccessor level,Entity victim,Entity source) {
        if(entity!=victim||!PocketImpact.prevent(victim,source,false))
            entity.teleportTo(x,y,z);
    }

    @Group(name="expedition$impactentity",min=1,max=1)
    @Redirect(method=ATTACK,at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;teleportTo(DDD)V"),
            require=0,allow=1,remap=false)
    private static void expedition$impactMoveDev(Entity entity,double x,double y,double z,
            Event event,LevelAccessor level,Entity victim,Entity source) {
        if(entity!=victim||!PocketImpact.prevent(victim,source,false))
            entity.teleportTo(x,y,z);
    }

    @Group(name="expedition$impactconnection",min=1,max=1)
    @Redirect(method=ATTACK,at=@At(value="INVOKE",target="Lnet/minecraft/server/network/ServerGamePacketListenerImpl;m_9774_(DDDFF)V"),
            require=0,allow=1,remap=false)
    private static void expedition$impactSync(ServerGamePacketListenerImpl listener,double x,double y,double z,float yaw,float pitch,
            Event event,LevelAccessor level,Entity victim,Entity source) {
        if(listener.player!=victim||!PocketImpact.prevent(victim,source,true))
            listener.teleport(x,y,z,yaw,pitch);
    }

    @Group(name="expedition$impactconnection",min=1,max=1)
    @Redirect(method=ATTACK,at=@At(value="INVOKE",target="Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"),
            require=0,allow=1,remap=false)
    private static void expedition$impactSyncDev(ServerGamePacketListenerImpl listener,double x,double y,double z,float yaw,float pitch,
            Event event,LevelAccessor level,Entity victim,Entity source) {
        if(listener.player!=victim||!PocketImpact.prevent(victim,source,true))
            listener.teleport(x,y,z,yaw,pitch);
    }
}
