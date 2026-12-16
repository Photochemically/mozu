package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinHazardEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.eventbus.api.Event;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadatackProcedure",
        "net.mcreator.borninchaosv.procedures.LordTheHeadlessAtackProcedure"
},remap=false)
public abstract class PumpkinAttackMixin {
    // These are global event subscribers. Only enter our guard after BiC's attacker/victim type tests.
    @Inject(method="execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)V",
            at={@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_21223_()F",ordinal=0),
                @At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getHealth()F",ordinal=0)},
            cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$pumpkinAttack(Event event,LevelAccessor world,double x,double y,double z,
            Entity victim,Entity source,CallbackInfo ci) {
        if(!PumpkinHazardEvents.allowAttack(source,victim))ci.cancel();
    }

    @Group(name="expedition$pumpkinArm",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z",ordinal=2),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinArm(LivingEntity target,MobEffectInstance effect,
            Event event,LevelAccessor world,double x,double y,double z,Entity victim,Entity source) {
        return PumpkinHazardEvents.arm(target,effect,source);
    }

    @Group(name="expedition$pumpkinArm",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z",ordinal=2),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinArmDev(LivingEntity target,MobEffectInstance effect,
            Event event,LevelAccessor world,double x,double y,double z,Entity victim,Entity source) {
        return PumpkinHazardEvents.arm(target,effect,source);
    }
}
