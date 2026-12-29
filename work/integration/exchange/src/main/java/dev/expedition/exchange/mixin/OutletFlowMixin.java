package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.utils.CapabilityReference;
import dev.expedition.exchange.FlowHooks;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.items.IItemHandlerModifiable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.api.fluid.FluidUtils",remap=false)
abstract class OutletFlowMixin {
    @Inject(method="multiblockFluidOutput",at=@At("HEAD"),remap=false,require=1,allow=1)
    private static void exchange$startOutlet(CapabilityReference<IFluidHandler> port,FluidTank source,int in,int out,
            IItemHandlerModifiable inv,CallbackInfoReturnable<Boolean> ci){
        FlowHooks.startPush(source);
    }
    @Redirect(method="multiblockFluidOutput",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/capability/IFluidHandler;fill(Lnet/minecraftforge/fluids/FluidStack;"+
            "Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),remap=false,require=1,allow=1)
    private static int exchange$outlet(IFluidHandler dst,FluidStack stack,IFluidHandler.FluidAction action,
            CapabilityReference<IFluidHandler> port,FluidTank source,int in,int out,IItemHandlerModifiable inv){
        return FlowHooks.push(dst,stack,action,source);
    }
    @Inject(method="multiblockFluidOutput",at=@At("RETURN"),remap=false,require=2,allow=2)
    private static void exchange$connection(CapabilityReference<IFluidHandler> port,FluidTank source,int in,int out,
            IItemHandlerModifiable inv,CallbackInfoReturnable<Boolean> ci){
        FlowHooks.afterPush(source);
    }
}
