package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.*;
import net.minecraftforge.items.wrapper.*;
import static dev.expedition.bridge.content.wda.OverflowProbe.require;

/** No screen opening, block placement, or access to a player's real inventory. */
final class InventoryProbe {
    private InventoryProbe(){}
    private static final class Menu extends AbstractContainerMenu {
        Menu(Slot slot){super(null,0);addSlot(slot);}
        @Override public boolean stillValid(Player player){return false;}
        @Override public ItemStack quickMoveStack(Player player,int slot){return ItemStack.EMPTY;}
    }
    private static String exercise(SimpleContainer box,Slot view,String path){
        var menu=new Menu(view);
        var sample=new ItemStack(Items.TORCH);
        String route=HandlerPath.first(menu,box);
        require(path.equals(route),"库存来源 "+path);
        for(int i=0;i<27;i++)if(i!=4)
            require(HandlerPath.writable(menu,box,i,sample)==null,"隐藏格允许写入");
        var slot=HandlerPath.writable(menu,box,4,sample);
        require(slot!=null && HandlerPath.put(slot,sample,0,2)==2
                && HandlerPath.writable(menu,box,4,sample)==slot && HandlerPath.put(slot,sample,2,1)==1,
                "合并或余量 "+path);
        require(box.getItem(4).is(Items.TORCH) && box.getItem(4).getCount()==3,"实物回读 "+path);
        for(int i=0;i<27;i++)if(i!=4)require(box.getItem(i).isEmpty(),"写入越界");
        return route;
    }
    static JsonObject run()throws ReflectiveOperationException{
        var out=new JsonObject();
        var box=new SimpleContainer(27);
        var joined=new CombinedInvWrapper(new InvWrapper(new SimpleContainer(27)),new InvWrapper(box));
        var limited=new RangedWrapper(joined,31,32);
        out.addProperty("forge",exercise(box,new Slot(new RecipeWrapper(limited),0,0,0),"recipe.range.combined.inv"));
        if(ModList.get().isLoaded("create"))out.addProperty("create",create());
        if(ModList.get().isLoaded("immersiveengineering"))out.addProperty("immersiveengineering",engineer());
        return out;
    }
    private static String create()throws ReflectiveOperationException{
        var box=new SimpleContainer(27);
        var decoy=new SimpleContainer(27);
        var base=Class.forName("com.simibubi.create.content.contraptions.mounted.ItemHandlerModifiableFromIInventory");
        var physical=(IItemHandlerModifiable)base.getConstructor(Container.class).newInstance(box);
        var children=new IItemHandlerModifiable[]{new InvWrapper(decoy),physical};
        var combined=Class.forName("com.simibubi.create.foundation.utility.SameSizeCombinedInvWrapper")
                .getMethod("create",IItemHandlerModifiable[].class).invoke(null,(Object)children);
        var forward=Class.forName("com.simibubi.create.foundation.item.ItemHandlerWrapper")
                .getConstructor(IItemHandlerModifiable.class).newInstance(combined);
        var versions=Class.forName("com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper");
        var versioned=(IItemHandler)versions.getConstructor(IItemHandlerModifiable.class).newInstance(forward);
        var version=versions.getMethod("getVersion");var before=version.invoke(versioned);
        String path=exercise(box,new SlotItemHandler(versioned,31,0,0),"handler.version.create.equal.mounted");
        require(decoy.isEmpty() && !before.equals(version.invoke(versioned)),"机械动力更新通知或分段异常");
        return path;
    }
    private static String engineer()throws ReflectiveOperationException{
        var box=new SimpleContainer(27);
        var type=Class.forName("blusunrize.immersiveengineering.common.util.inventory.WrappingItemHandler");
        var band=Class.forName(type.getName()+"$IntRange");
        var range=band.getConstructor(int.class,int.class).newInstance(4,5);
        var ctor=type.getConstructor(IItemHandler.class,boolean.class,boolean.class,band);
        var readonly=(IItemHandler)ctor.newInstance(new InvWrapper(box),false,true,range);
        var restricted=(IItemHandler)ctor.newInstance(new InvWrapper(box),true,true,range);
        var denied=new Menu(new SlotItemHandler(readonly,4,0,0));
        require(HandlerPath.connected(denied,box)
                && HandlerPath.writable(denied,box,4,new ItemStack(Items.TORCH))==null,"沉浸工程只读视图");
        for(int i:new int[]{3,5})
            require(!HandlerPath.connected(new Menu(new SlotItemHandler(restricted,i,0,0)),box),"沉浸工程边界");
        return exercise(box,new SlotItemHandler(restricted,4,0,0),"handler.band.inv");
    }
}
