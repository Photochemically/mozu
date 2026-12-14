package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve the native procedure and its real parent argument, including overlapping families. */
@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.procedures.PhantomCreeperKoghdaSushchnostRanienaProcedure",remap=false)
public abstract class PhantomFamilyMixin {
    @Group(name="expedition$PhantomSpawn",min=2,max=2)
    @Redirect(method="execute",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;m_262496_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),require=0,allow=2,remap=false)
    private static Entity expedition$PhantomSpawn0(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
            LevelAccessor world,double x,double y,double z,Entity parent,Entity attacker) {
        return SpecialMobEvents.split(type,level,pos,reason,parent);
    }

    @Group(name="expedition$PhantomSpawn",min=2,max=2)
    @Redirect(method="execute",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),require=0,allow=2,remap=false)
    private static Entity expedition$PhantomSpawn1(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
            LevelAccessor world,double x,double y,double z,Entity parent,Entity attacker) {
        return SpecialMobEvents.split(type,level,pos,reason,parent);
    }

    @Inject(method="execute",at={
            @At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;m_146870_()V"),
            @At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;discard()V")},
            cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$keepPhantom(LevelAccessor world,double x,double y,double z,Entity parent,Entity attacker,CallbackInfo ci) {
        if(SpecialMobEvents.keepRoot(parent))ci.cancel();
    }
}
