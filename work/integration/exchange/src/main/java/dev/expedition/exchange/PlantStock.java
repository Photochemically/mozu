package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler;
import blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.*;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcessInWorld;
import java.util.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.IFluidTank;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;

/** Sample internal inventories directly. No serialisation of user items, simulated extraction or nearby scans. */
final class PlantStock {
    private final Map<String,Long> values=new TreeMap<>();
    private void put(String key,long value){
        if(values.putIfAbsent(key,value)!=null)throw new IllegalArgumentException("duplicate reading");
    }
    private void stack(String label,ItemStack item){
        if(item.isEmpty())return;
        String key=label+" "+Objects.requireNonNull(ForgeRegistries.ITEMS.getKey(item.getItem()));
        put(key,item.getCount());
        if(item.isDamageableItem())put(key+" 磨损",item.getDamageValue());
    }
    private void slots(IItemHandler inventory){
        for(int i=0;i<inventory.getSlots();i++)stack("槽"+(i+1),inventory.getStackInSlot(i));
    }
    private void fluids(IFluidTank... tanks){
        for(int i=0;i<tanks.length;i++){
            var f=tanks[i].getFluid();
            if(!f.isEmpty())put("罐"+(i+1)+" "+Objects.requireNonNull(ForgeRegistries.FLUIDS.getKey(f.getFluid()))+" mB",f.getAmount());
        }
    }
    private void jobs(List<? extends MultiblockProcess<?,?>> queue){
        put("队列批次",queue.size());
        int job=0;
        for(var entry:queue){
            String name="工序"+(++job);
            put(name+" "+Objects.requireNonNull(entry.getRecipeId())+" 刻",entry.processTick);
            if(entry instanceof MultiblockProcessInWorld<?> moving){
                int i=0;
                for(var item:moving.inputItems)stack(name+"在制"+(++i),item);
            }
        }
    }
    static Map<String,Long> capture(BlockEntity part,Object state,int stored,int paid){
        var s=new PlantStock();
        if(state instanceof EnergyTransferHandler){
            var port=(EnergyConnectorBlockEntity)part;
            s.put("接头待发 FE",port.getAvailableEnergy());
            s.put("接收空余 FE",port.getRequestedEnergy());
            return s.values;
        }
        if(state instanceof DieselGeneratorLogic.State generator){
            s.fluids(generator.tank);
            s.put("预付余刻",paid);
            return s.values;
        }
        s.put("机内 FE",stored);
        if(state instanceof PumpGauge pump)s.fluids(pump.exchange$pumpTank());
        else if(state instanceof ArcFurnaceLogic.State arc){
            s.slots(arc.getInventory());
            s.jobs(arc.getProcessQueue());
        }else if(state instanceof CrusherLogic.State crusher)s.jobs(crusher.getProcessQueue());
        else if(state instanceof MetalPressLogic.State press){
            s.stack("模具",press.mold);
            s.jobs(press.processor.getQueue());
        }else{
            if(state instanceof SqueezerLogic.State machine){
                s.slots(machine.getInventory());
                s.fluids(machine.getInternalTanks());
            }else if(state instanceof FermenterLogic.State machine){
                s.slots(machine.getInventory());
                s.fluids(machine.getInternalTanks());
            }else if(state instanceof RefineryLogic.State machine){
                s.slots(machine.inventory);
                s.fluids(machine.getInternalTanks());
            }else throw new IllegalArgumentException("no stock adapter");
            s.jobs(((QueueGauge)state).exchange$processor().getQueue());
        }
        return s.values;
    }
}
