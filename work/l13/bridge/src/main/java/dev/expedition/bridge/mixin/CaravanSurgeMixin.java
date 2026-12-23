package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.CaravanSurge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.procedures.StimulatingsurgePriNalozhieniiEffiektaProcedure",remap=false)
public abstract class CaravanSurgeMixin {
    @Inject(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$caravanSurge(LevelAccessor world,double x,double y,double z,Entity actor,CallbackInfo ci) {
        if(CaravanSurge.intercept(actor))ci.cancel();
    }
}
