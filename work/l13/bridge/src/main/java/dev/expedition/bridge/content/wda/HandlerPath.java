package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.EngineerLoot;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.*;
import net.minecraftforge.items.wrapper.*;
import java.util.Objects;

/** Follow only known routing layers. Never inspect stack contents to guess a menu's backing inventory. */
public final class HandlerPath {
    private HandlerPath(){}
    public interface Layer { Hop expedition$route(int index); }
    public record Hop(IItemHandler handler,int index) {}
    public static Hop range(IItemHandler inner,int start,int end,int index){
        return inner!=null && start>=0 && end>start && index>=0 && index<end-start
                ?new Hop(inner,start+index):null;
    }
    public static Hop combined(IItemHandler[] parts,int[] ends,int total,int index){
        if(index<0 || index>=total || parts.length!=ends.length || ends.length==0 || ends.length>256
                || ends[ends.length-1]!=total)return null;
        int start=0;
        Hop result=null;
        for(int i=0;i<ends.length;i++){
            if(ends[i]<start || parts[i]==null)return null;
            if(index>=start && index<ends[i])result=new Hop(parts[i],index-start);
            start=ends[i];
        }
        return result;
    }
    static int physical(Container source,Container box,int index){
        if(index<0 || index>=54)return -1;
        if(source==box)return index<27?index:-1;
        return source instanceof PendingInventory pair?pair.expedition$physical(box,index):-1;
    }
    private static Hop view(Slot slot,int index){
        if(slot instanceof SlotItemHandler s)return new Hop(s.getItemHandler(),index);
        if(slot.container.getClass()==RecipeWrapper.class && slot.container instanceof Layer layer)
            return layer.expedition$route(index);
        return null;
    }
    static boolean valid(String path,boolean crate,boolean chest){
        if(path==null || path.length()>112)return false;
        if(path.equals("slot") || path.equals("pair"))return !path.equals("pair") || chest;
        return path.matches("(recipe|handler)([.](range|combined)){0,8}[.](inv|pair|engineer)")
                && (!path.endsWith(".engineer") || crate) && (!path.endsWith(".pair") || chest);
    }
    private static int resolve(Slot slot,Container box,StringBuilder path){
        int index=slot.getSlotIndex();
        var outer=view(slot,index);
        if(outer==null){
            if(path!=null)path.append(slot.container==box?"slot":"pair");
            return physical(slot.container,box,index);
        }
        if(path!=null)path.append(slot instanceof SlotItemHandler?"handler":"recipe");
        IItemHandler handler=outer.handler;
        index=outer.index;
        for(int depth=0;handler!=null && index>=0 && depth<=8;depth++){
            if(handler.getClass()==InvWrapper.class){
                var source=((InvWrapper)handler).getInv();
                if(path!=null)path.append(source==box?".inv":".pair");
                return physical(source,box,index);
            }
            if(handler.getClass()==RangedWrapper.class || handler.getClass()==CombinedInvWrapper.class){
                if(!(handler instanceof Layer layer))return -1;
                var hop=layer.expedition$route(index);
                if(hop==null || hop.handler==handler)return -1;
                if(path!=null)path.append(handler.getClass()==RangedWrapper.class?".range":".combined");
                handler=hop.handler;index=hop.index;
                continue;
            }
            if(index<27 && box instanceof RandomizableContainerBlockEntity block
                    && EngineerLoot.CLASS.equals(block.getClass().getName())
                    && handler.getClass().getName().equals("blusunrize.immersiveengineering.common.util.inventory.IEInventoryHandler")
                    && block.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve().orElse(null)==handler
                    && handler.getSlots()==27){
                if(path!=null)path.append(".engineer");
                return index;
            }
            return -1;
        }
        return -1;
    }
    static String first(AbstractContainerMenu menu,Container box){
        var path=new StringBuilder();
        for(var slot:menu.slots){
            path.setLength(0);
            if(resolve(slot,box,path)>=0)return path.toString();
        }
        return null;
    }
    static boolean connected(AbstractContainerMenu menu,Container box){
        for(var slot:menu.slots)if(resolve(slot,box,null)>=0)return true;
        return false;
    }
    // A view of one slot does not authorize insertion into the other 26. Recheck before writing.
    static Slot writable(AbstractContainerMenu menu,Container box,int index,ItemStack sample){
        for(var slot:menu.slots){
            if(resolve(slot,box,null)!=index || !slot.isActive() || !slot.mayPlace(sample))continue;
            var v=view(slot,slot.getSlotIndex());
            if(v!=null){
                // SlotItemHandler.getMaxStackSize(stack) can simulate by temporarily clearing the slot.
                if(slot.getClass()!=SlotItemHandler.class && slot.getClass()!=Slot.class)continue;
                if(v.handler.getSlotLimit(v.index)!=64 || !v.handler.isItemValid(v.index,sample))continue;
            }else if(slot.getMaxStackSize(sample)!=64)continue;
            return slot;
        }
        return null;
    }
    static int put(Slot slot,ItemStack sample,int before,int count){
        Objects.requireNonNull(slot,"Lost menu slot");
        var v=view(slot,slot.getSlotIndex());
        if(v!=null){
            var remainder=v.handler.insertItem(v.index,sample.copyWithCount(count),false);
            if(remainder.isEmpty())return count;
            if(!ItemStack.isSameItemSameTags(sample,remainder) || remainder.getCount()>count)
                throw new IllegalStateException("Invalid handler remainder");
            return count-remainder.getCount();
        }
        slot.set(sample.copyWithCount(before+count));
        return count;
    }
}
