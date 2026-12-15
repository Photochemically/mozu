package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.CagePredicate;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** BiC 1.7.5 reaches this call only after all non-geographic predicates pass. */
@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.procedures.DecrepitSkeletonNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure",remap=false)
public abstract class TowerDecrepitCageMixin {
    @Inject(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDD)Z",at={
            @At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_46472_()Lnet/minecraft/resources/ResourceKey;"),
            @At(value="INVOKE",target="Lnet/minecraft/world/level/Level;dimension()Lnet/minecraft/resources/ResourceKey;")
    },cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$cageBiome(LevelAccessor world,double x,double y,double z,CallbackInfoReturnable<Boolean> cir) {
        if(CagePredicate.adapt(world,"born_in_chaos_v1:decrepit_skeleton",x,y,z))cir.setReturnValue(true);
    }
}
