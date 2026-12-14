package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.EndermanMovement;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.entity.LivingEntity;

@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantEnderman$TeleSmashGoal", remap = false)
public abstract class EndermanSmashMixin {
    @Unique private Mob expedition$root;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void expedition$owner(@Coerce Object root, CallbackInfo ci) {
        expedition$root = (Mob) root;
    }

    @Group(name = "expedition$smash", min = 1, max = 1)
    @Redirect(method = "m_8037_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;m_6021_(DDD)V"),
            require = 0, allow = 1, remap = false)
    private void expedition$smash(LivingEntity victim, double x, double y, double z) {
        EndermanMovement.smash(expedition$root, victim, x, y, z);
    }

    @Group(name = "expedition$smash", min = 1, max = 1)
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;teleportTo(DDD)V"),
            require = 0, allow = 1, remap = false)
    private void expedition$smashDev(LivingEntity victim, double x, double y, double z) {
        EndermanMovement.smash(expedition$root, victim, x, y, z);
    }
}
