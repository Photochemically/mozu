package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.BasinWater;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.FluidPipeBlockEntity$PipeFluidHandler",remap=false)
abstract class EngineeringPipeSupplyMixin {
    // The first invocation only probes the target. The second may still simulate.
    @Redirect(method="fill",at=@At(value="INVOKE",ordinal=1,
            target="Lnet/minecraftforge/fluids/capability/IFluidHandler;fill(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),
            require=1,allow=1)
    private int expedition$iePipe(IFluidHandler target,FluidStack fluid,IFluidHandler.FluidAction action){
        return BasinWater.Pump.engineering(target,fluid,action);
    }
}
