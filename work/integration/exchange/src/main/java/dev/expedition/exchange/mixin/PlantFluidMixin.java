package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext.ProcessContextInMachine;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import dev.expedition.exchange.PlantMeter;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidTank;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessInMachine",remap=false)
abstract class PlantFluidMixin {
    @Redirect(method="processFinish",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/IFluidTank;drain(ILnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;"),
        remap=false,require=1,allow=1)
    private FluidStack exchange$meterIngredient(IFluidTank tank,int amount,FluidAction action,
                                               ProcessContextInMachine<?> owner,IMultiblockLevel level){
        return PlantMeter.drain(tank,amount,action,owner);
    }

    @Redirect(method="outputFluid",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/IFluidTank;fill(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),
        remap=false,require=2,allow=2)
    private int exchange$meterFluid(IFluidTank tank,FluidStack out,FluidAction action,
                                    ProcessContextInMachine<?> owner,FluidStack original){
        return PlantMeter.fill(tank,out,action,owner);
    }
}
