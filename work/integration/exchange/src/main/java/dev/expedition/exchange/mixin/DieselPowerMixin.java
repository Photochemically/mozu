package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockContext;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic.State;
import dev.expedition.exchange.DieselGuard;
import java.util.Collection;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic",remap=false)
abstract class DieselPowerMixin {
    @Redirect(method="tickServer",at=@At(value="INVOKE",target="Lnet/minecraftforge/fluids/FluidStack;isEmpty()Z"),
        remap=false,require=1,allow=1)
    private boolean exchange$checkFuel(FluidStack fuel,IMultiblockContext<State> context){
        return DieselGuard.empty(fuel,context);
    }
    @Redirect(method="tickServer",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/common/util/EnergyHelper;distributeFlux(Ljava/util/Collection;IZ)I"),
        remap=false,require=1,allow=1)
    private int exchange$meterPower(Collection<IEnergyStorage> sinks,int capacity,boolean simulate,IMultiblockContext<State> context){
        return DieselGuard.supply(sinks,capacity,simulate,context);
    }
    @Redirect(method="tickServer",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/capability/templates/FluidTank;drain(ILnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;"),
        remap=false,require=1,allow=1)
    private FluidStack exchange$meterFuel(FluidTank tank,int dose,FluidAction action,IMultiblockContext<State> context){
        return DieselGuard.debit(tank,dose,action,context);
    }
}
