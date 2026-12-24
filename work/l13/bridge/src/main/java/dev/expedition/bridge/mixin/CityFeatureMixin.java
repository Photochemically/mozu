package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.SkylineHooks;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A cached plan or a normal-chunk railway can still write to a protected village. */
@Pseudo
@Mixin(targets="mcjty.lostcities.worldgen.LostCityFeature",remap=false)
public abstract class CityFeatureMixin {
    @Inject(method={"place","m_142674_"},at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void expedition$preserve(FeaturePlaceContext<?> context,CallbackInfoReturnable<Boolean> result){
        if(context.level() instanceof WorldGenRegion region&&SkylineHooks.preserve(region))result.setReturnValue(false);
    }
}
