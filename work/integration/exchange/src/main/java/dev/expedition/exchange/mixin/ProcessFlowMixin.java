package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import dev.expedition.exchange.FlowHooks;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess",remap=false)
abstract class ProcessFlowMixin {
    // The pinned method has five exits (checked against the original class in ExchangeWeave).
    @Inject(method="canProcess",at=@At(value="RETURN",ordinal=1),remap=false,require=1,allow=1)
    private void exchange$itemWait(ProcessContext<?> state,Level level,CallbackInfoReturnable<Boolean> ci){
        FlowHooks.item(state);
    }
    @Inject(method="canProcess",at=@At(value="RETURN",ordinal=2),remap=false,require=1,allow=1)
    private void exchange$tankWait(ProcessContext<?> state,Level level,CallbackInfoReturnable<Boolean> ci){
        FlowHooks.fluid(state);
    }
    @Inject(method="canProcess",at=@At(value="RETURN",ordinal=4),remap=false,require=1,allow=1)
    private void exchange$energyWait(ProcessContext<?> state,Level level,CallbackInfoReturnable<Boolean> ci){
        FlowHooks.power(state);
    }
    @Inject(method="canProcess",at=@At(value="RETURN",ordinal=3),cancellable=true,remap=false,require=1,allow=1)
    private void exchange$batchSpace(ProcessContext<?> state,Level level,CallbackInfoReturnable<Boolean> ci){
        if(ci.getReturnValueZ() && !FlowHooks.fits(this,state,level))ci.setReturnValue(false);
    }
}
