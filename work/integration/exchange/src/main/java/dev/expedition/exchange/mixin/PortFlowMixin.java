package dev.expedition.exchange.mixin;

import dev.expedition.exchange.FlowHooks;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidTank;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Observe only direct accesses through IE's external tank arrays. Internal process calls stay separate. */
@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.fluids.ArrayFluidHandler",remap=false)
abstract class PortFlowMixin {
    private static final String TANK="Lnet/minecraftforge/fluids/IFluidTank;";
    private static final String STACK="Lnet/minecraftforge/fluids/FluidStack;";
    private static final String ACTION="Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;";
    @Redirect(method="drain(I"+ACTION+")"+STACK,at=@At(value="INVOKE",
        target=TANK+"drain(I"+ACTION+")"+STACK),remap=false,require=1,allow=1)
    private FluidStack exchange$amountPort(IFluidTank tank,int amount,FluidAction action){
        return FlowHooks.pull(tank,amount,action);
    }
    @Redirect(method="drain("+STACK+ACTION+")"+STACK,at=@At(value="INVOKE",
        target=TANK+"drain("+STACK+ACTION+")"+STACK),remap=false,require=1,allow=1)
    private FluidStack exchange$typedPort(IFluidTank tank,FluidStack request,FluidAction action){
        return FlowHooks.pull(tank,request,action);
    }
    @Redirect(method="fill",at=@At(value="INVOKE",target=TANK+"fill("+STACK+ACTION+")I"),remap=false,require=2,allow=2)
    private int exchange$fillPort(IFluidTank tank,FluidStack stack,FluidAction action){
        return FlowHooks.supply(tank,stack,action);
    }
}
