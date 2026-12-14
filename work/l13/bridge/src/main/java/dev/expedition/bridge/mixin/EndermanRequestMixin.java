package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.EndermanMovement;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets = "fuzs.mutantmonsters.world.entity.mutant.MutantEnderman", remap = false)
public abstract class EndermanRequestMixin {
    @Inject(method = "teleportToPosition(DDD)Z", at = @At("HEAD"),
            cancellable = true, require = 1, allow = 1, remap = false)
    private void expedition$request(double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (!EndermanMovement.request((Mob) (Object) this, x, y, z)) cir.setReturnValue(false);
    }
}
