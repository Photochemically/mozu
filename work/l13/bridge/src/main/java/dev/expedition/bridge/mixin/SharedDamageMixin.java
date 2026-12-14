package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.MechanicEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.ForgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only the completed Forge dispatch knows about cancellations after the LOWEST listener. */
@Mixin(value=ForgeHooks.class,remap=false)
public abstract class SharedDamageMixin {
    @Inject(method="onLivingDamage(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;F)F",
            at=@At("RETURN"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$share(LivingEntity victim,DamageSource source,float amount,CallbackInfoReturnable<Float> result) {
        float full=result.getReturnValueF();
        float adjusted=MechanicEvents.afterDispatch(victim,source,full);
        if(adjusted!=full)result.setReturnValue(adjusted);
    }
}
