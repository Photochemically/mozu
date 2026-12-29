package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.crafting.MultiblockRecipe;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import dev.expedition.exchange.FlowHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessor",remap=false)
abstract class ProcessStepsMixin {
    @Redirect(method="tickServer",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/common/blocks/multiblocks/process/MultiblockProcess;doProcessTick("+
            "Lblusunrize/immersiveengineering/common/blocks/multiblocks/process/ProcessContext;"+
            "Lblusunrize/immersiveengineering/api/multiblocks/blocks/env/IMultiblockLevel;)V"),remap=false,require=1,allow=1)
    private <R extends MultiblockRecipe,C extends ProcessContext<R>> void exchange$jobSteps(
            MultiblockProcess<R,C> job,C state,IMultiblockLevel level){
        FlowHooks.work(job,state,level);
    }
}
