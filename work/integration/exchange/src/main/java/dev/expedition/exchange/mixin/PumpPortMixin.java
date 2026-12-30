package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity;
import dev.expedition.exchange.PumpHooks;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity$SidedFluidHandler",remap=false)
abstract class PumpPortMixin {
    @Shadow FluidPumpBlockEntity pump;
    @Redirect(method="fill",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/capability/templates/FluidTank;fill(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),
        remap=false,require=1,allow=1)
    private int exchange$pumpIn(FluidTank tank,FluidStack fluid,FluidAction action){
        return PumpHooks.fill(pump,tank,fluid,action,false);
    }
    @Redirect(method="drain(ILnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/capability/templates/FluidTank;drain(ILnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;"),
        remap=false,require=1,allow=1)
    private FluidStack exchange$pumpOut(FluidTank tank,int amount,FluidAction action){
        return PumpHooks.drain(pump,tank,amount,action);
    }
}
