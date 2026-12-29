package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic.State;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceProcess;
import blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe;
import java.util.*;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;

/** Only IE's deterministic dynamic recovery. No rerolls for ordinary or custom recipes. */
final class ArcReceipt {
    private ArcReceipt(){}
    private static int slot(ArcFurnaceProcess job,ArcRecyclingRecipe recipe){
        int[] slots=job.getInputSlots(),debit=job.getInputAmounts();
        if(!ArcDebit.layout(slots,debit,recipe.input.getCount()))return -1;
        for(int i=1;i<debit.length;i++)if(debit[i]!=0)return -1;
        return slots[0];
    }
    static boolean payable(ArcFurnaceProcess job,State state,ArcRecyclingRecipe recipe){
        int pos=slot(job,recipe);
        if(pos<0)return false;
        var stack=state.getInventory().getStackInSlot(pos);
        return stack.getCount()>=recipe.input.getCount() && recipe.matches(stack,NonNullList.withSize(4,ItemStack.EMPTY))
            && possible(products(recipe,stack));
    }
    static boolean possible(List<ItemStack> outputs){
        return ArcSpace.possible(outputs,ItemStack.EMPTY,ItemStack::getCount,ItemStack::getMaxStackSize,ItemHandlerHelper::canItemStacksStack);
    }
    static List<ItemStack> products(ArcRecyclingRecipe recipe,ItemStack input){
        return recipe.generateActualOutput(input,NonNullList.withSize(4,ItemStack.EMPTY),0L);
    }
    private static List<ItemStack> inventory(State state){
        List<ItemStack> slots=new ArrayList<>();
        for(int pos:state.getOutputSlots())slots.add(state.getInventory().getStackInSlot(pos));
        return slots;
    }
    static boolean room(ArcFurnaceProcess job,State state,ArcRecyclingRecipe recipe){
        int pos=slot(job,recipe);
        if(pos<0)return true; // The debit check cancels an obsolete job instead of blocking it forever.
        var stacks=products(recipe,state.getInventory().getStackInSlot(pos));
        int[] slots=state.getOutputSlots();
        if(ArcSpace.fits(inventory(state),stacks,ItemStack::getCount,ItemStack::getMaxStackSize,
            i->state.getInventory().getSlotLimit(slots[i]),ItemHandlerHelper::canItemStacksStack))return true;
        // Only test a completely empty furnace on failure. payable() vetoes obsolete jobs before settlement.
        return !possible(stacks);
    }
    record Snapshot(int slot,int before,int needed,int[] counts,List<ItemStack> expected){}
    static void begin(ArcFurnaceProcess job,Object owner,IMultiblockLevel level){
        if(!(owner instanceof State state))return;
        var observers=PlantMeter.observers(state);
        if(observers.isEmpty())return;
        var recipe=job.getRecipe(level.getRawLevel());
        if(recipe==null || recipe.getClass()!=ArcRecyclingRecipe.class)return;
        var recycling=(ArcRecyclingRecipe)recipe;
        int slot=slot(job,recycling);
        if(slot<0)return;
        ItemStack input=state.getInventory().getStackInSlot(slot);
        var snapshot=new Snapshot(slot,input.getCount(),recipe.input.getCount(),
            inventory(state).stream().mapToInt(ItemStack::getCount).toArray(),products(recycling,input));
        for(var m:observers)m.arc=snapshot;
    }
    static void end(Object owner){
        if(!(owner instanceof State state))return;
        for(var sample:PlantMeter.observers(state)){
            var s=sample.arc;
            sample.arc=null;
            if(s==null)continue;
            var m=sample.flow;
            int debit=s.before-state.getInventory().getStackInSlot(s.slot).getCount();
            m.recycled++;
            m.input+=debit;
            boolean ok=debit==s.needed;
            var pending=new ArrayList<ItemStack>();
            for(var stack:s.expected)if(!stack.isEmpty())pending.add(stack.copy());
            int i=0;
            for(var stack:inventory(state)){
                int added=stack.getCount()-s.counts[i++];
                if(added<0)ok=false;
                if(added<=0)continue;
                m.recover(String.valueOf(ForgeRegistries.ITEMS.getKey(stack.getItem())),added);
                for(var expected:pending){
                    if(expected.isEmpty() || !ItemStack.isSameItemSameTags(stack,expected))continue;
                    int n=Math.min(added,expected.getCount());
                    added-=n;
                    expected.shrink(n);
                    if(added==0)break;
                }
                if(added!=0)ok=false;
            }
            if(!ok || pending.stream().anyMatch(stack->!stack.isEmpty()))m.discrepancies++;
        }
    }
}
