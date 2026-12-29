package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.energy.AveragingEnergyStorage;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import dev.expedition.exchange.PlantMeter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess",remap=false)
abstract class PlantWorkMixin {
    @Redirect(method="doProcessTick",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/AveragingEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=2,allow=2)
    private int exchange$meterDraw(AveragingEnergyStorage storage,int amount,boolean simulate,
                                    ProcessContext<?> owner,IMultiblockLevel level){
        return PlantMeter.draw(storage,amount,simulate,owner);
    }
    @Inject(method="processFinish",at=@At("RETURN"),remap=false,require=1,allow=1)
    private void exchange$meterFinish(ProcessContext<?> owner,IMultiblockLevel level,CallbackInfo ci){
        PlantMeter.finish(owner);
    }
}
