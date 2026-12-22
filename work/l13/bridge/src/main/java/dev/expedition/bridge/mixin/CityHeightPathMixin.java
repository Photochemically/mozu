package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.CityPreset;
import dev.expedition.bridge.city.Skyline;
import dev.expedition.bridge.city.SkylineHooks;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="mcjty.lostcities.worldgen.lost.BuildingInfo",remap=false)
public abstract class CityHeightPathMixin {
    // LC subsequently applies its mandatory building minimum and world-height checks.
    @Inject(method="getMaxfloors",at=@At("RETURN"),cancellable=true,require=2,allow=2)
    private void expedition$height(CallbackInfoReturnable<Integer> cir) {
        int original=cir.getReturnValueI();
        if(original<Skyline.HIGH_RISE||!CityPreset.registered())return;
        int bounded=SkylineHooks.maxFloors(this,original);
        if(bounded!=original)cir.setReturnValue(bounded);
    }
}
