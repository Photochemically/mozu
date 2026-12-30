package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.MultiblockRecipe;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler.EnergyConnector;
import blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic.State;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe;
import blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidTank;
import blusunrize.immersiveengineering.api.energy.MutableEnergyStorage;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.templates.FluidTank;

public final class FlowHooks {
    private FlowHooks(){}
    public static ArcFurnaceRecipe queued(Level level,ItemStack source,NonNullList<ItemStack> additives,Object owner){
        var recipe=ArcFurnaceRecipe.findRecipe(level,source,additives);
        if(recipe!=null && recipe.getClass()==ArcRecyclingRecipe.class &&
            !ArcReceipt.possible(ArcReceipt.products((ArcRecyclingRecipe)recipe,source))){
            for(var m:PlantMeter.observers(owner))m.flow.noYield();
            return null;
        }
        return recipe;
    }
    public static void cancelled(Object state){
        for(var m:PlantMeter.observers(state))m.flow.changedInput++;
    }
    public static void beforeArc(ArcFurnaceProcess job,Object state,IMultiblockLevel level){
        ArcReceipt.begin(job,state,level);
    }
    public static void afterArc(Object state){ArcReceipt.end(state);}
    public static boolean fits(Object job,Object owner,Level level){
        if(job instanceof ArcFurnaceProcess arc && owner instanceof State state){
            var recipe=arc.getRecipe(level);
            if(recipe!=null && recipe.getClass()==ArcRecyclingRecipe.class &&
                !ArcReceipt.room(arc,state,(ArcRecyclingRecipe)recipe)){
                item(owner);
                return false;
            }
        }
        return true;
    }
    public static void item(Object owner){for(var m:PlantMeter.observers(owner))m.flow.itemFull();}
    public static void fluid(Object owner){for(var m:PlantMeter.observers(owner))m.flow.tankFull();}
    public static void power(Object owner){for(var m:PlantMeter.observers(owner))m.flow.lowEnergy();}
    public static <R extends MultiblockRecipe,C extends ProcessContext<R>> void work(
            MultiblockProcess<R,C> job,C owner,IMultiblockLevel level){
        int before=job.processTick;
        job.doProcessTick(owner,level);
        if(job.processTick>before)
            for(var m:PlantMeter.observers(owner))m.flow.advance(job.processTick-before);
    }
    public static void startPush(FluidTank source){
        for(var m:PlantMeter.observers(source))m.flow.openOutlet(source.getFluidAmount());
    }
    public static int push(IFluidHandler port,FluidStack stack,IFluidHandler.FluidAction action,FluidTank source){
        var observers=PlantMeter.observers(source);
        if(observers.isEmpty() || !action.execute())return port.fill(stack,action);
        int offered=stack.getAmount(),available=source.getFluidAmount();
        for(var m:observers)m.flow.beginPipe();
        int accepted=port.fill(stack,action);
        for(var m:observers)m.flow.outlet(offered,accepted,available);
        return accepted;
    }
    public static void afterPush(FluidTank source){
        for(var m:PlantMeter.observers(source))m.flow.afterOutlet(source.getFluidAmount());
    }
    public static FluidStack pull(IFluidTank tank,int amount,IFluidHandler.FluidAction action){
        var watchers=PlantMeter.observers(tank);
        if(watchers.isEmpty() || !action.execute() || amount<=0)return tank.drain(amount,action);
        int before=tank.getFluidAmount();
        var result=tank.drain(amount,action);
        int after=tank.getFluidAmount();
        for(var m:watchers)m.flow.port(true,amount,result.getAmount(),before,after);
        return result;
    }
    public static FluidStack pull(IFluidTank tank,FluidStack request,IFluidHandler.FluidAction action){
        var watchers=PlantMeter.observers(tank);
        if(watchers.isEmpty() || !action.execute() || request.isEmpty())return tank.drain(request,action);
        int before=tank.getFluidAmount(),amount=request.getAmount();
        var result=tank.drain(request,action);
        int after=tank.getFluidAmount();
        for(var m:watchers)m.flow.port(true,amount,result.getAmount(),before,after);
        return result;
    }
    public static int supply(IFluidTank tank,FluidStack request,IFluidHandler.FluidAction action){
        var watchers=PlantMeter.observers(tank);
        if(watchers.isEmpty() || !action.execute() || request.isEmpty())return tank.fill(request,action);
        int before=tank.getFluidAmount(),amount=request.getAmount();
        int result=tank.fill(request,action);
        int after=tank.getFluidAmount();
        for(var m:watchers)m.flow.port(false,amount,result,before,after);
        return result;
    }
    public static double segment(Object network,it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap<Object> amounts,
                                 Object key,double amount){
        double previous=amounts.addTo(key,amount);
        var observers=PlantMeter.observers(network);
        if(observers.isEmpty())return previous;
        if(key instanceof blusunrize.immersiveengineering.api.wires.Connection cable && !cable.isInternal()
                && cable.type instanceof blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler.IEnergyWire wire){
            for(var s:observers)s.grid.route(cable,wire.getTransferRate(),amount);
        }
        return previous;
    }
    public static int available(Object network,EnergyConnector port){
        int value=port.getAvailableEnergy();
        for(var m:PlantMeter.observers(network))m.grid.begin(port,value);
        return value;
    }
    public static void deposit(Object port,int offered,int moved){
        for(var s:PlantMeter.observers(port))s.grid.deposit(port,offered,moved);
    }
    public static int load(Object port,MutableEnergyStorage storage,int amount,boolean simulate,boolean pull){
        int paid=storage.extractEnergy(amount,simulate);
        if(!simulate && amount>0)
            for(var m:PlantMeter.observers(port))m.grid.load(port,pull,amount,paid);
        return paid;
    }
    // A connector's API returns void. Check real buffer movement for the pinned concrete class only.
    public static void transfer(Object network,EnergyConnector connector,int order,boolean sink){
        var observers=PlantMeter.observers(network);
        boolean measure=!observers.isEmpty() && connector.getClass()==EnergyConnectorBlockEntity.class;
        int before=measure?remaining(connector,sink):0;
        if(sink)connector.insertEnergy(order);
        else connector.extractEnergy(order);
        if(observers.isEmpty())return;
        int changed=measure?before-remaining(connector,sink):-1;
        for(var m:observers){
            m.flow.wire(sink,order,changed);
            m.grid.wire(connector,sink,changed);
        }
    }
    private static int remaining(EnergyConnector c,boolean sink){
        return sink?c.getRequestedEnergy():c.getAvailableEnergy();
    }
}
