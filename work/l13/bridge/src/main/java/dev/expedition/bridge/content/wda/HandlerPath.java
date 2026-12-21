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
    public interface Layer {
        Hop expedition$route(int index);
        default boolean expedition$insertable(){return true;}
    }
    public interface Backing { Object expedition$source(); }
    private static final String GUI="blusunrize.immersiveengineering.common.gui.BlockEntityInventory";
    private static final String MOUNTED="com.simibubi.create.content.contraptions.mounted.ItemHandlerModifiableFromIInventory";
    static String link(String type){
        return switch(type){
            case "net.minecraftforge.items.wrapper.RangedWrapper" -> "range";
            case "net.minecraftforge.items.wrapper.CombinedInvWrapper" -> "combined";
            case "com.simibubi.create.foundation.utility.SameSizeCombinedInvWrapper" -> "equal";
            case "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper" -> "version";
            case "com.simibubi.create.foundation.item.ItemHandlerWrapper" -> "create";
            case "blusunrize.immersiveengineering.common.util.inventory.WrappingItemHandler" -> "band";
            default -> null;
        };
    }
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
        if(source==box)return index<27 && index<box.getContainerSize()?index:-1;
        if(source instanceof Backing view && GUI.equals(source.getClass().getName()))
            return index<27 && EngineerLoot.CLASS.equals(box.getClass().getName()) && view.expedition$source()==box?index:-1;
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
        if(path.equals("gui"))return crate;
        if(path.equals("slot") || path.equals("pair"))return !path.equals("pair") || chest;
        return path.matches("(recipe|handler)([.](range|combined|version|create|equal|band)){0,8}[.](inv|pair|engineer|mounted|mountedpair|gui)")
                && (!path.endsWith(".engineer") && !path.endsWith(".gui") || crate)
                && (!path.endsWith("pair") || chest);
    }
    private static int terminal(Container source,Container box,int index,StringBuilder path,boolean mounted){
        int physical=physical(source,box,index);
        if(physical>=0 && path!=null){
            if(source==box)path.append(mounted?".mounted":".inv");
            else if(source instanceof PendingInventory)path.append(mounted?".mountedpair":".pair");
            else path.append(".gui");
        }
        return physical;
    }
    private static int resolve(Slot slot,Container box,StringBuilder path,boolean insert){
        int index=slot.getSlotIndex();
        var outer=view(slot,index);
        if(outer==null){
            if(path!=null)path.append(slot.container==box?"slot":slot.container instanceof PendingInventory?"pair":"gui");
            return physical(slot.container,box,index);
        }
        if(path!=null)path.append(slot instanceof SlotItemHandler?"handler":"recipe");
        IItemHandler handler=outer.handler;
        index=outer.index;
        for(int depth=0;handler!=null && index>=0 && depth<=8;depth++){
            if(handler.getClass()==InvWrapper.class)
                return terminal(((InvWrapper)handler).getInv(),box,index,path,false);
            String name=handler.getClass().getName();
            if(handler instanceof Backing view && MOUNTED.equals(name) && view.expedition$source() instanceof Container source)
                return terminal(source,box,index,path,true);
            String link=link(name);
            if(link!=null){
                if(depth==8 || !(handler instanceof Layer layer) || insert && !layer.expedition$insertable())return -1;
                var hop=layer.expedition$route(index);
                if(hop==null || hop.handler==handler)return -1;
                if(path!=null)path.append('.').append(link);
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
    // Player wrappers are read for ownership only. They never become signed box targets.
    private static net.minecraft.world.entity.player.Inventory playerSource(Slot slot){
        if(slot.container instanceof net.minecraft.world.entity.player.Inventory inventory)return inventory;
        var hop=view(slot,slot.getSlotIndex());
        for(int depth=0;hop!=null && hop.handler!=null && depth<=8;depth++){
            var h=hop.handler;
            if(h instanceof InvWrapper w && w.getInv() instanceof net.minecraft.world.entity.player.Inventory inv)return inv;
            if(!(h instanceof Layer route))return null;
            if(link(h.getClass().getName())==null && h.getClass()!=PlayerInvWrapper.class
                    && h.getClass()!=PlayerMainInvWrapper.class && h.getClass()!=PlayerOffhandInvWrapper.class
                    && h.getClass()!=PlayerArmorInvWrapper.class)return null;
            hop=route.expedition$route(hop.index);
        }
        return null;
    }
    // Capture active physical mappings, not item contents. Some screens only expose a few slots.
    static DeliverySession.View routes(AbstractContainerMenu menu,Container box,
                                                         net.minecraft.world.entity.player.Inventory owner){
        var result=new java.util.ArrayList<DeliverySession.Route>();
        var path=new StringBuilder();
        if(menu.slots.size()>1024)return null;
        boolean hasOwner=false;
        for(var slot:menu.slots){
            var inv=playerSource(slot);
            if(inv!=null){
                if(inv!=owner)return null;
                if(slot.isActive())hasOwner=true;
                continue;
            }
            if(!slot.isActive())continue;
            path.setLength(0);
            int index=resolve(slot,box,path,false);
            if(index<0)continue;
            var v=view(slot,slot.getSlotIndex());
            result.add(new DeliverySession.Route(slot,v==null?slot.container:v.handler,slot.getSlotIndex(),index,path.toString()));
        }
        return new DeliverySession.View(java.util.List.copyOf(result),hasOwner);
    }
    static String first(AbstractContainerMenu menu,Container box){
        var path=new StringBuilder();
        for(var slot:menu.slots){
            path.setLength(0);
            if(slot.isActive() && resolve(slot,box,path,false)>=0)return path.toString();
        }
        return null;
    }
    static boolean connected(AbstractContainerMenu menu,Container box){
        for(var slot:menu.slots)if(slot.isActive() && resolve(slot,box,null,false)>=0)return true;
        return false;
    }
    // A view of one slot does not authorize insertion into the other 26. Recheck before writing.
    static Slot writable(AbstractContainerMenu menu,Container box,int index,ItemStack sample){
        for(var slot:menu.slots){
            if(resolve(slot,box,null,true)!=index || !slot.isActive() || !slot.mayPlace(sample))continue;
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
