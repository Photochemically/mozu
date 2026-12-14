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
 * P2 daylight-vanish guard (SPECIAL_MOB_COMPAT.md): the restless spirit discards itself
 * during day through SpiritGonProcedure under the same game rule. A budget-drawn pocket
 * root keeps its slot; natural spawns in other dimensions keep the native vanish.
 */
@Pseudo
@Mixin(targets = "net.mcreator.borninchaosv.procedures.SpiritGonProcedure", remap = false)
public abstract class SpiritVanishGuardMixin {
    @Inject(method = "execute", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_146870_()V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;discard()V")},
            cancellable = true, require = 1, allow = 1, remap = false)
    private static void expedition$keepSpirit(LevelAccessor world, double x, double y, double z, Entity entity, CallbackInfo ci) {
        if (SpecialMobEvents.keepWandering(world,entity,false)) {
            SpawnGuardCounters.SPECIAL_VANISH_KEPT.incrementAndGet();
            ci.cancel();
        }
    }
}
