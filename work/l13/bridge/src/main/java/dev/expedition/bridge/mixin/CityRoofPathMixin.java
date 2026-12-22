package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.CityPreset;
import dev.expedition.bridge.city.SkylineHooks;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="mcjty.lostcities.worldgen.LostCityTerrainFeature",remap=false)
public abstract class CityRoofPathMixin {
    // Unlike PostGenCityChunkEvent this excludes streets and cancelled buildings.
    @Inject(method="generateBuilding",at=@At("RETURN"),require=1,allow=1)
    private void expedition$roof(@Coerce Object info,@Coerce Object heights,ChunkAccess chunk,CallbackInfo ci) {
        if(CityPreset.registered())SkylineHooks.generated(info,chunk);
    }
}
