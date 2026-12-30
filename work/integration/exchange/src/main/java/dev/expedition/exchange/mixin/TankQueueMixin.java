package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessor;
import dev.expedition.exchange.QueueGauge;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets={
    "blusunrize.immersiveengineering.common.blocks.multiblocks.logic.SqueezerLogic$State",
    "blusunrize.immersiveengineering.common.blocks.multiblocks.logic.RefineryLogic$State"
},remap=false)
abstract class TankQueueMixin implements QueueGauge {
    @Shadow(remap=false) @Final private MultiblockProcessor.InMachineProcessor<?> processor;
    @Override public MultiblockProcessor<?,?> exchange$processor(){return processor;}
}
