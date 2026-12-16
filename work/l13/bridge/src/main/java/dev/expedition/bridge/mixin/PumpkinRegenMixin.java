package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinIsolationEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

/** Keep the native timer, area, type filter, particles and effect parameters. */
@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.MrsPumpkinPriObnovlieniiTikaSushchnostiProcedure"
},remap=false)
public abstract class PumpkinRegenMixin {
    @Group(name="expedition$pumpkinRegen",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinRegen(LivingEntity target,MobEffectInstance effect,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinIsolationEvents.regenerate(target,effect,source);
    }

    @Group(name="expedition$pumpkinRegen",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinRegenDev(LivingEntity target,MobEffectInstance effect,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinIsolationEvents.regenerate(target,effect,source);
    }
}
