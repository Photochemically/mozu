package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.energy.MutableEnergyStorage;
import blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity;
import dev.expedition.exchange.PumpGauge;
import dev.expedition.exchange.PumpHooks;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity",remap=false)
abstract class PumpFlowMixin implements PumpGauge {
    @Shadow @Final private MutableEnergyStorage energyStorage;
    @Shadow @Final private FluidTank tank;
    @Override public int exchange$pumpFE(){return energyStorage.getEnergyStored();}
    @Override public FluidTank exchange$pumpTank(){return tank;}

    @Redirect(method="tickServer",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/MutableEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=2,allow=2)
    private int exchange$waterPower(MutableEnergyStorage store,int cost,boolean simulate){
        return PumpHooks.debit(this,store,cost,simulate,0);
    }
    @Redirect(method="gatherInfiniteFluidFromWorld",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/MutableEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=2,allow=2)
    private int exchange$infinitePower(MutableEnergyStorage store,int cost,boolean simulate){
        return PumpHooks.debit(this,store,cost,simulate,0);
    }
    @Redirect(method="outputFluid",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/MutableEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=3,allow=3)
    private int exchange$pipePower(MutableEnergyStorage store,int cost,boolean simulate){
        return PumpHooks.debit(this,store,cost,simulate,1);
    }
    @Redirect(method="canOutputPressurized",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/MutableEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=2,allow=2)
    private int exchange$servicePower(MutableEnergyStorage store,int cost,boolean simulate){
        return PumpHooks.debit(this,store,cost,simulate,2);
    }
    @Redirect(method="tickServer",at=@At(value="INVOKE",ordinal=0,
        target="Lblusunrize/immersiveengineering/common/blocks/metal/FluidPumpBlockEntity;outputFluid(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),
        remap=false,require=1,allow=1)
    private int exchange$reservoir(FluidPumpBlockEntity pump,FluidStack fluid,FluidAction action){
        return PumpHooks.send(pump,fluid,action,false);
    }
    @Redirect(method="tickServer",at=@At(value="INVOKE",ordinal=1,
        target="Lblusunrize/immersiveengineering/common/blocks/metal/FluidPumpBlockEntity;outputFluid(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),
        remap=false,require=1,allow=1)
    private int exchange$forward(FluidPumpBlockEntity pump,FluidStack fluid,FluidAction action){
        return PumpHooks.send(pump,fluid,action,true);
    }
    @Redirect(method="tickServer",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/capability/IFluidHandler;drain(ILnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;"),
        remap=false,require=2,allow=2)
    private FluidStack exchange$intake(IFluidHandler source,int amount,FluidAction action){
        return PumpHooks.intake(this,source,amount,action);
    }
    @Redirect(method="tickServer",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/capability/templates/FluidTank;fill(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),
        remap=false,require=2,allow=2)
    private int exchange$worldFill(FluidTank target,FluidStack fluid,FluidAction action){
        return PumpHooks.fill(this,target,fluid,action,true);
    }
    @Redirect(method="gatherInfiniteFluidFromWorld",at=@At(value="INVOKE",
        target="Lnet/minecraftforge/fluids/capability/templates/FluidTank;fill(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),
        remap=false,require=2,allow=2)
    private int exchange$infiniteFill(FluidTank target,FluidStack fluid,FluidAction action){
        return PumpHooks.fill(this,target,fluid,action,true);
    }
}
