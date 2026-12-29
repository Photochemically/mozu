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
        int accepted=port.fill(stack,action);
        for(var m:observers)m.flow.outlet(offered,accepted,available);
        return accepted;
    }
    public static void afterPush(FluidTank source){
        for(var m:PlantMeter.observers(source))m.flow.afterOutlet(source.getFluidAmount());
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
        for(var m:observers)m.flow.wire(sink,order,changed);
    }
    private static int remaining(EnergyConnector c,boolean sink){
        return sink?c.getRequestedEnergy():c.getAvailableEnergy();
    }
}
