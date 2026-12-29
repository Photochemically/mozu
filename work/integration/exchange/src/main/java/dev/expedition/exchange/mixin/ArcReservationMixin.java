package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import dev.expedition.exchange.ArcReservation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess", remap=false)
abstract class ArcReservationMixin {
    @Inject(method="processFinish(Lblusunrize/immersiveengineering/common/blocks/multiblocks/process/ProcessContext$ProcessContextInMachine;"+
            "Lblusunrize/immersiveengineering/api/multiblocks/blocks/env/IMultiblockLevel;)V",
            at=@At("HEAD"), cancellable=true, remap=false, require=1, allow=1)
    private void exchange$settleInputs(ProcessContext.ProcessContextInMachine<ArcFurnaceRecipe> context,
            IMultiblockLevel level, CallbackInfo ci) {
        var job = (ArcFurnaceProcess)(Object)this;
        if (!ArcReservation.payable(job, context, level)) {
            // Same cancellation policy as IE's failed item availability check. Never clear other jobs.
            job.clearProcess = true;
            ci.cancel();
            dev.expedition.exchange.FlowHooks.cancelled(context);
        }else dev.expedition.exchange.FlowHooks.beforeArc(job,context,level);
    }

    @Inject(method="processFinish(Lblusunrize/immersiveengineering/common/blocks/multiblocks/process/ProcessContext$ProcessContextInMachine;"+
            "Lblusunrize/immersiveengineering/api/multiblocks/blocks/env/IMultiblockLevel;)V",
            at=@At("RETURN"), remap=false, require=1, allow=1)
    private void exchange$arcComplete(ProcessContext.ProcessContextInMachine<ArcFurnaceRecipe> context,
            IMultiblockLevel level, CallbackInfo ci) {
        dev.expedition.exchange.FlowHooks.afterArc(context);
    }
}
