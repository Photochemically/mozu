package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.EndermanMovement;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.util.EntityUtil", remap = false)
public abstract class EndermanTeleportGuardMixin {
    @Inject(method = "teleportTo(Lnet/minecraft/world/entity/Mob;DDD)Z", at = @At("HEAD"),
            cancellable = true, require = 1, allow = 1, remap = false)
    private static void expedition$teleport(Mob mob, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (EndermanMovement.managed(mob)) cir.setReturnValue(EndermanMovement.teleport(mob, x, y, z));
    }
}
