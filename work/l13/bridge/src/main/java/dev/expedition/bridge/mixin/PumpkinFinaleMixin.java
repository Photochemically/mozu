package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinFinaleEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve the native head death procedure only after its superclass really accepted death. */
@Pseudo
@Mixin(targets={"net.mcreator.borninchaosv.entity.PumpkinheadEntity",
        "net.mcreator.borninchaosv.entity.LordPumpkinheadHeadEntity"},remap=false)
public abstract class PumpkinFinaleMixin extends Monster {
    protected PumpkinFinaleMixin(EntityType<? extends Monster> type,Level level){super(type,level);}

    @Inject(method={"m_6667_(Lnet/minecraft/world/damagesource/DamageSource;)V",
            "die(Lnet/minecraft/world/damagesource/DamageSource;)V"},
            at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$pumpkinBeginDeath(DamageSource damage,CallbackInfo ci) {
        if(!PumpkinFinaleEvents.beforeDeath(this,dead))ci.cancel();
    }

    @Inject(method={"m_6667_(Lnet/minecraft/world/damagesource/DamageSource;)V",
            "die(Lnet/minecraft/world/damagesource/DamageSource;)V"},
            at={@At(value="INVOKE",target="Lnet/minecraft/world/entity/monster/Monster;m_6667_(Lnet/minecraft/world/damagesource/DamageSource;)V",shift=At.Shift.AFTER),
                @At(value="INVOKE",target="Lnet/minecraft/world/entity/monster/Monster;die(Lnet/minecraft/world/damagesource/DamageSource;)V",shift=At.Shift.AFTER)},
            cancellable=true,require=1,allow=1,remap=false)
    private void expedition$pumpkinAcceptDeath(DamageSource damage,CallbackInfo ci) {
        if(!PumpkinFinaleEvents.afterDeath(this,dead))ci.cancel();
    }
}
