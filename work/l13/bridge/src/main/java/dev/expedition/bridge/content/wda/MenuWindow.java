package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.EngineerLoot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;
import dev.expedition.bridge.content.wda.LateEvidence.Stack;
import static dev.expedition.bridge.content.wda.LateEvidence.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;

/** The short gap after native fill, before the player can click. One stack of frames per opening player. */
public final class MenuWindow {
    public interface Scope {
        MenuWindow expedition$window();
        void expedition$window(MenuWindow current);
    }
    private record Watch(ExteriorLedger ledger,Entry entry,Container box,List<Stack<ItemStack>> before){}
    private final MenuWindow parent;
    private final List<Watch> sites=new ArrayList<>(2);
    private final boolean forge;
    private AbstractContainerMenu bound;
    private final Map<String,OpeningGrant.Offer> requested=new LinkedHashMap<>();
    private MenuWindow(MenuWindow parent,boolean forge){this.parent=parent;this.forge=forge;}
    public static void enter(Scope scope){scope.expedition$window(new MenuWindow(scope.expedition$window(),false));}
    public static void enterForge(Scope scope){scope.expedition$window(new MenuWindow(scope.expedition$window(),true));}
    public static void bind(ServerPlayer player){
        var frame=((Scope)(Object)player).expedition$window();
        if(frame!=null)frame.bound=player.containerMenu;
    }
    public static void exitForge(ServerPlayer player){
        var scope=(Scope)(Object)player;
        var frame=scope.expedition$window();
        if(frame!=null && frame.forge)exit(player,scope,frame.bound==null?OptionalInt.empty():OptionalInt.of(frame.bound.containerId));
    }
    static boolean request(ServerPlayer player,AbstractContainerMenu menu,String key,String id,OpeningGrant.To to,int count,int delay){
        if(menu==null || menu!=player.containerMenu || !player.serverLevel().getServer().isSameThread())return false;
        var frame=((Scope)(Object)player).expedition$window();
        if(frame==null || frame.bound!=menu || frame.sites.size()!=1 || frame.requested.size()>=OpeningGrant.MAX)return false;
        var w=frame.sites.get(0);
        if(!connected(player,menu,w.box))return false;
        var offer=OpeningGrant.Offer.of(w.entry.site.table(),key,id,to,count,delay);
        return frame.requested.putIfAbsent(key,offer)==null;
    }
    private static List<Stack<ItemStack>> read(Container box,Site site,boolean price){
        if(box.getContainerSize()!=27)throw new IllegalArgumentException("Unsupported physical inventory");
        var result=new ArrayList<Stack<ItemStack>>();
        for(int i=0;i<27;i++){
            var stack=box.getItem(i);if(stack.isEmpty())continue;
            String id=Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"");
            if(id.isEmpty())throw new IllegalArgumentException("Unregistered item");
            int unit=price?Math.max(ExteriorFill.cost(id,stack),EngineerLoot.price(site.table(),id)):0;
            result.add(new Stack<>(stack.copy(),stack.getCount(),unit));
        }
        return result;
    }
    static void watch(Object opener,Container box,ExteriorLedger ledger,Entry entry) {
        var frame=opener instanceof ServerPlayer && opener instanceof Scope scope?scope.expedition$window():null;
        if(frame==null || frame.sites.size()>=2){
            ledger.beginMenu(entry,false);return;
        }
        if(!ledger.beginMenu(entry,true))return;
        entry.forgeScreen=frame.forge;
        try {frame.sites.add(new Watch(ledger,entry,box,read(box,entry.site,false)));}
        catch(RuntimeException unsupported){ledger.completeMenu(entry,empty(Status.UNSUPPORTED));}
    }
    private static boolean represents(Container actual,Container box){
        return actual==box || actual instanceof CompoundContainer pair && pair.contains(box);
    }
    static boolean connected(ServerPlayer player,AbstractContainerMenu menu,Container box){
        if(box instanceof RandomizableContainerBlockEntity block){
            var level=player.serverLevel();
            if(block.getLevel()!=level || block.isRemoved() || !level.hasChunkAt(block.getBlockPos())
                    || level.getBlockEntity(block.getBlockPos())!=block)return false;
        } else if(!(box instanceof MinecartChest cart) || !cart.isAlive() || cart.level()!=player.serverLevel()
                || player.serverLevel().getEntity(cart.getUUID())!=cart)return false;
        return menu.slots.stream().anyMatch(s->represents(s.container,box) ||
                s instanceof net.minecraftforge.items.SlotItemHandler slot
                && slot.getItemHandler() instanceof net.minecraftforge.items.wrapper.InvWrapper wrapper
                && represents(wrapper.getInv(),box));
    }
    public static void exit(ServerPlayer player,Scope scope,OptionalInt result){
        var frame=scope.expedition$window();
        if(frame==null)return;
        scope.expedition$window(frame.parent);
        for(var w:frame.sites){
            LateEvidence evidence;
            try{
                var menu=player.containerMenu;
                if(result.isEmpty() || menu!=frame.bound || menu.containerId!=result.getAsInt() || !connected(player,menu,w.box))
                    evidence=empty(Status.UNBOUND);
                else {
                    var after=read(w.box,w.entry.site,true);
                    evidence=diff(w.before,after,ItemStack::isSameItemSameTags,w.entry.headroom());
                }
            }catch(RuntimeException unsupported){evidence=empty(Status.UNSUPPORTED);}
            w.ledger.completeMenu(w.entry,evidence);
            // New deliveries observe the completed synchronous debit. Never count their writes in both windows.
            if(frame.sites.size()==1 && !frame.requested.isEmpty() && w.entry.acceptsDelivery())
                OpeningRewards.dispatch(player,frame.bound,w.box,w.ledger,w.entry,frame.requested.values());
        }
    }
}
