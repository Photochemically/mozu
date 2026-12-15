package dev.expedition.bridge.mixin;

import dev.expedition.bridge.diagnostics.CageWatch;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=ForgeEventFactory.class,remap=false)
public abstract class ForgeCagePositionMixin {
    @Inject(method="checkSpawnPlacements",at=@At("HEAD"),require=1,allow=1,remap=false)
    private static void expedition$cageEndPredicate(CallbackInfoReturnable<Boolean> cir) {
        dev.expedition.bridge.content.wda.CagePredicate.beforeEvent();
    }

    @Inject(method="checkSpawnPositionSpawner",at=@At("RETURN"),remap=false)
    private static void expedition$cagePosition(Mob mob,ServerLevelAccessor level,MobSpawnType reason,
                                         SpawnData data,BaseSpawner source,CallbackInfoReturnable<Boolean> cir) {
        CageWatch.position(source,mob,reason,cir.getReturnValueZ());
    }
}
