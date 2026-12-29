package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockContext;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic.State;
import blusunrize.immersiveengineering.common.util.EnergyHelper;
import java.util.Collection;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import net.minecraftforge.fluids.capability.templates.FluidTank;

public final class DieselGuard {
    private DieselGuard(){}

    // The original debit occurs after distribution. Check eligibility before any FE leaves.
    // Returning "empty" uses the native off branch, including its animation and sync.
    public static boolean empty(FluidStack fuel,IMultiblockContext<State> context){
        State state=context.getState();
        DieselClock clock=(DieselClock)state;
        int time=fuel.isEmpty()?0:clock.exchange$burnTime(context.getLevel().getRawLevel(),fuel.getFluid());
        if(PowerCycle.allowed(fuel.getAmount(),clock.exchange$countdown(),time))return false;
        PlantMeter.starved(state);
        return true;
    }
    public static int supply(Collection<IEnergyStorage> sinks,int capacity,boolean simulate,IMultiblockContext<State> context){
        int left=EnergyHelper.distributeFlux(sinks,capacity,simulate);
        if(!simulate){
            if(left<capacity)context.markMasterDirty();
            PlantMeter.sent(context.getState(),capacity,left);
        }
        return left;
    }
    public static FluidStack debit(FluidTank tank,int dose,FluidAction action,IMultiblockContext<State> context){
        FluidStack used=tank.drain(dose,action);
        if(action.execute())PlantMeter.debit(context.getState(),used.getAmount());
        return used;
    }
}
