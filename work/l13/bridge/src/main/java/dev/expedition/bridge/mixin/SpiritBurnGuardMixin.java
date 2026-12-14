package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import dev.expedition.bridge.portal.SpawnGuardCounters;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P2 daylight-burn guard (SPECIAL_MOB_COMPAT.md): the restless spirit's per-tick procedure
 * sets it on fire during day. Without the vanish, the burn would kill the pocket root
 * without player credit, so both daylight paths are suppressed for tracked roots.
 */
@Pseudo
@Mixin(targets = "net.mcreator.borninchaosv.procedures.RestlessSpiritPriObnovlieniiTaktaSushchnostiProcedure", remap = false)
public abstract class SpiritBurnGuardMixin {
    @Inject(method = "execute", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_20254_(I)V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;setSecondsOnFire(I)V")},
            cancellable = true, require = 1, allow = 1, remap = false)
    private static void expedition$keepSpiritCool(LevelAccessor world, double x, double y, double z, Entity entity, CallbackInfo ci) {
        if (SpecialMobEvents.keepWandering(world,entity,true)) {
            SpawnGuardCounters.SPECIAL_BURN_KEPT.incrementAndGet();
            ci.cancel();
        }
    }
}
