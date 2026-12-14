package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P3 charged-creeper lightning guard (SPECIAL_MOB_COMPAT.md): when a charged mutant creeper
 * finishes its charge attack it summons a lightning bolt onto itself. The bolt ignites the
 * ground and bypasses every environment-protection layer. Managed pocket roots keep the
 * charge knockback and damage but skip the bolt; unmanaged creepers keep the native strike.
 * The charged state itself still requires an external lightning strike, so this only narrows
 * a rare native edge.
 */
@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantCreeper$ChargeAttackGoal", remap = false)
public abstract class MutantCreeperLightningGuardMixin {
    @Unique private Mob expedition$root;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void expedition$owner(@Coerce Object root, CallbackInfo ci) {
        expedition$root = (Mob) root;
    }

    @Redirect(method = "m_8041_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1, allow = 1, remap = false)
    private boolean expedition$keepLightning(Level level, Entity bolt) {
        if(expedition$root==null)return level.addFreshEntity(bolt);
        if(SpecialMobEvents.keepLightning(level,expedition$root))return false;
        return level.addFreshEntity(bolt);
    }
}
