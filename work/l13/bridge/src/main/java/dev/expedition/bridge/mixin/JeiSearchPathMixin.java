package dev.expedition.bridge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Select JEI's own linear search only for a packaged builder with a missing index.
 * ExpeditionMixinPlugin checks both resources. No writes to the player's config. */
@Pseudo
@Mixin(targets="mezz.jei.common.config.ClientConfig",remap=false)
public abstract class JeiSearchPathMixin {
    @Inject(method="isLowMemorySlowSearchEnabled()Z",at=@At("HEAD"),cancellable=true,require=0)
    private void expedition$linearSearch(CallbackInfoReturnable<Boolean> cir){
        cir.setReturnValue(true);
    }
}
