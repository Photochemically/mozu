package dev.expedition.exchange.mixin;

import dev.expedition.exchange.LimboTrial;
import java.util.function.Predicate;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Never mask the nearest ordinary traveller behind a protected seat. No DD classes in our ABI. */
@Pseudo
@Mixin(targets="org.dimdev.dimdoors.entity.ai.MonolithAggroGoal",remap=false)
abstract class MonolithTrialMixin {
    @Shadow(remap=false) protected Player target;

    @Group(name="exchange$gaze",min=1,max=1)
    @ModifyArg(method="<init>",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;selector(Ljava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;"),
            index=0,require=0,allow=1,remap=false)
    private Predicate<LivingEntity> exchange$gazeDev(Predicate<LivingEntity> original){
        return LimboTrial.gazeTargets(original);
    }

    @Group(name="exchange$gaze",min=1,max=1)
    @ModifyArg(method="<init>",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;m_26888_(Ljava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;"),
            index=0,require=0,allow=1,remap=false)
    private Predicate<LivingEntity> exchange$gazeSrg(Predicate<LivingEntity> original){
        return LimboTrial.gazeTargets(original);
    }

    // DD can refresh its target without stopping. Drop the old charge before choosing a neighbour.
    @Inject(method="getTarget()Lnet/minecraft/world/entity/player/Player;",at=@At("HEAD"),require=1,allow=1,remap=false)
    private void exchange$refreshGaze(CallbackInfoReturnable<Player> cir){
        if(LimboTrial.guardedFromGaze(target))((Goal)(Object)this).stop();
    }

    // Registration can also happen between target selection and the next aggro tick.
    @Inject(method={"tick()V","m_8037_()V"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void exchange$endGaze(CallbackInfo ci){
        if(LimboTrial.guardedFromGaze(target)){
            ((Goal)(Object)this).stop();
            ci.cancel();
        }
    }
}
