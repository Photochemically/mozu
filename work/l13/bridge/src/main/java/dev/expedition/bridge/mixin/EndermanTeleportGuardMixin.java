package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P2 teleport containment (SPECIAL_MOB_COMPAT.md): every mutant-enderman and endersoul-clone
 * teleport funnels through {@code EntityUtil.teleportTo(Mob, double, double, double)}, so one
 * per-axis clamp keeps tracked family members inside their own expedition pocket. A teleport
 * can never drop the mob into the void, another pocket or a protected device cell; players
 * and other dimensions are untouched because only family-tagged mobs clamp.
 */
@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.util.EntityUtil", remap = false)
public abstract class EndermanTeleportGuardMixin {
    private static final ThreadLocal<Mob> TELEPORTING = new ThreadLocal<>();

    // ModifyVariable handlers run before Inject handlers at the same point; index 0 captures
    // the mob for the three per-axis clamps that follow it in declaration order.
    @ModifyVariable(method = "teleportTo", at = @At("HEAD"), argsOnly = true, index = 0, require = 1, allow = 1, remap = false)
    private static Mob expedition$capture(Mob mob) {
        TELEPORTING.set(mob);
        return mob;
    }

    @ModifyVariable(method = "teleportTo", at = @At("HEAD"), argsOnly = true, index = 1, require = 1, allow = 1, remap = false)
    private static double expedition$clampX(double x) {
        var mob = TELEPORTING.get();
        return mob == null ? x : SpecialMobEvents.clampTeleportAxis(mob, 0, x);
    }

    @ModifyVariable(method = "teleportTo", at = @At("HEAD"), argsOnly = true, index = 2, require = 1, allow = 1, remap = false)
    private static double expedition$clampY(double y) {
        var mob = TELEPORTING.get();
        return mob == null ? y : SpecialMobEvents.clampTeleportAxis(mob, 1, y);
    }

    @ModifyVariable(method = "teleportTo", at = @At("HEAD"), argsOnly = true, index = 3, require = 1, allow = 1, remap = false)
    private static double expedition$clampZ(double z) {
        var mob = TELEPORTING.get();
        return mob == null ? z : SpecialMobEvents.clampTeleportAxis(mob, 2, z);
    }

    @Inject(method = "teleportTo", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private static void expedition$release(CallbackInfo ci) {
        TELEPORTING.remove();
    }
}
