package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.energy.MutableEnergyStorage;
import blusunrize.immersiveengineering.common.blocks.metal.FluidPumpBlockEntity;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import net.minecraftforge.fluids.capability.templates.FluidTank;

/** Observe executed debits, including pressure paid before a destination refuses fluid. */
public final class PumpHooks {
    private PumpHooks(){}
    public static int debit(Object key,MutableEnergyStorage store,int cost,boolean simulate,int kind){
        int result=store.extractEnergy(cost,simulate);
        if(!simulate)for(var s:PlantMeter.observers(key)){
            s.pump.energy(kind,cost,result);
            s.draw(Math.max(0,result));
        }
        return result;
    }
    public static int send(FluidPumpBlockEntity pump,FluidStack fluid,FluidAction action,boolean bypass){
        int offered=fluid.getAmount();
        int result=pump.outputFluid(fluid,action);
        if(action.execute())for(var s:PlantMeter.observers(pump))s.pump.transfer(bypass,offered,result);
        return result;
    }
    public static FluidStack intake(Object key,IFluidHandler source,int amount,FluidAction action){
        FluidStack result=source.drain(amount,action);
        if(action.execute())for(var s:PlantMeter.observers(key))s.pump.intake(amount,result.getAmount());
        return result;
    }
    public static int fill(Object key,FluidTank tank,FluidStack stack,FluidAction action,boolean world){
        int result=tank.fill(stack,action);
        if(action.execute())for(var s:PlantMeter.observers(key)){
            if(world)s.pump.world+=result;
            else s.pump.entered+=result;
        }
        return result;
    }
    public static FluidStack drain(Object key,FluidTank tank,int amount,FluidAction action){
        var result=tank.drain(amount,action);
        if(action.execute())for(var s:PlantMeter.observers(key))s.pump.extracted+=result.getAmount();
        return result;
    }
}
