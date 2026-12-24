package dev.expedition.bridge.mixin;

import dev.expedition.bridge.city.SkylineHooks;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Feed the native footprint decision, including multi-chunk buildings. Never turn a veto into an allow. */
@Pseudo
@Mixin(targets="mcjty.lostcities.worldgen.lost.StructureAvoidance",remap=false)
public abstract class CityReserveMixin {
    @Inject(method="hasAvoidedStructure",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private static void expedition$reserve(WorldGenRegion region,ChunkAccess chunk,boolean direct,boolean flatten,
                                             CallbackInfoReturnable<Boolean> result){
        if(direct&&SkylineHooks.reserve(region,chunk))result.setReturnValue(true);
    }
}
