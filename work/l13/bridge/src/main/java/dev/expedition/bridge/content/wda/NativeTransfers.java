package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.RewardReceipts.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import java.util.*;

/** The observation can fail, but it must never retry, replace or suppress a vanilla call. */
public final class NativeTransfers {
    private record Origin(Ref ref,String route,CompoundTag item){}
    private final IdentityHashMap<ItemStack,Origin> origins=new IdentityHashMap<>();
    private long tick=-1;
    void clear(){origins.clear();tick=-1;}
    static CompoundTag identity(ItemStack stack){
        return stack.copyWithCount(1).serializeNBT();
    }
    void track(long now,String root,int index,List<ItemStack> items){
        String kind=SideRewards.kind(root);
        if(!RewardReceipts.protectedRoot(kind) && !kind.equals("gift"))return;
        if(tick!=now){clear();tick=now;}
        int slot=0;
        for(var item:items)if(!item.isEmpty()){
            var key=new Ref(index,slot++);
            var data=identity(item);
            if(data.sizeInBytes()>8192 || origins.containsKey(item))origins.put(item,null);
            else origins.put(item,new Origin(key,kind,data));
        }
    }
    private Origin lookup(ServerLevel level,ItemStack key,String path){
        if(tick!=level.getGameTime())return null;
        var o=origins.get(key);
        if(o==null)return null;
        if(path.equals("advancement"))return o.route.equals("award") || o.route.equals("guide")?o:null;
        return o.route.equals(path)?o:null;
    }
    private static boolean online(ServerPlayer p,ServerLevel level){
        return !(p instanceof FakePlayer) && p.isAlive() && !p.isRemoved() && !p.hasDisconnected()
                && p.serverLevel()==level && level.getServer().getPlayerList().getPlayer(p.getUUID())==p;
    }
    static int count(net.minecraft.world.Container inventory,ItemStack item){
        int total=0;
        for(int i=0;i<inventory.getContainerSize();i++){
            var stack=inventory.getItem(i);
            if(!stack.isEmpty() && ItemStack.isSameItemSameTags(stack,item))total=Math.addExact(total,stack.getCount());
        }
        return total;
    }
    private static void note(BuildingDiscovery d,Event event){
        try{d.rewards.receipts.add(event);}
        catch(RuntimeException | LinkageError bad){d.rewards.skip();}
        d.rewardChanged();
    }
    static void review(BuildingDiscovery d,ServerLevel level,Ref ref){
        note(d,new Event(ref,Action.REVIEW,0,level.getGameTime(),null,null,null));
    }
    static void ground(BuildingDiscovery d,ServerLevel level,Ref ref,ItemEntity item,boolean ok){
        if(!ok || item==null){
            note(d,new Event(ref,Action.REFUSED,0,level.getGameTime(),null,null,null));return;
        }
        if(item.level()!=level || item.isRemoved() || level.getEntity(item.getUUID())!=item
                || item.getItem().getCount()!=d.rewards.receipts.remaining(ref)){
            review(d,level,ref);return;
        }
        note(d,new Event(ref,Action.DROP,0,level.getGameTime(),null,item.getUUID(),identity(item.getItem())));
    }
    public static void thrown(net.minecraft.world.level.Level world,ItemStack key,String route,Entity entity,boolean ok){
        if(!(world instanceof ServerLevel level))return;
        var d=NaturalBuildings.active(level);if(d==null)return;
        try{
            var origin=d.transfers.lookup(level,key,route);if(origin==null)return;
            d.transfers.origins.remove(key);
            if(ok && (!(entity instanceof ItemEntity item) || !origin.item.equals(identity(item.getItem())))){
                review(d,level,origin.ref);return;
            }
            ground(d,level,origin.ref,entity instanceof ItemEntity item?item:null,ok);
        }catch(RuntimeException | LinkageError bad){d.rewards.skip();d.rewardChanged();}
    }
    private record Measurement(BuildingDiscovery run,ServerLevel level,ServerPlayer player,Inventory inventory,Ref ref,
                               ItemStack original,int before,GroundTrail.Ground pickup){}
    private static Measurement begin(Player who,Inventory inv,ItemStack stack,ItemStack key,String route,ItemEntity entity){
        if(!(who instanceof ServerPlayer player))return null;
        var level=player.serverLevel();
        var d=entity==null?NaturalBuildings.active(level):NaturalBuildings.tracking(level);if(d==null)return null;
        try{
            Ref ref;CompoundTag wanted;GroundTrail.Ground drop=null;
            if(entity!=null){
                drop=d.rewards.receipts.ground(entity.getUUID());if(drop==null)return null;
                ref=drop.ref();wanted=drop.identity();
                if(entity.getItem()!=stack || !GroundSensors.matches(d.rewards.receipts,drop,level,entity)){review(d,level,ref);return null;}
            }else{
                var origin=d.transfers.lookup(level,key,route);if(origin==null)return null;
                ref=origin.ref;wanted=origin.item;
            }
            if(!online(player,level) || player.getInventory()!=inv || stack.isEmpty()
                    || drop==null && (stack.getCount()!=d.rewards.receipts.remaining(ref) || !wanted.equals(identity(stack)))){
                review(d,level,ref);return null;
            }
            return new Measurement(d,level,player,inv,ref,stack.copy(),count(inv,stack),drop);
        }catch(RuntimeException | LinkageError bad){d.rewards.skip();d.rewardChanged();return null;}
    }
    private static void finish(Measurement m,ItemStack left){
        if(m==null)return;
        try{
            if(NaturalBuildings.tracking(m.level)!=m.run || !online(m.player,m.level)
                    || m.player.getInventory()!=m.inventory || !left.isEmpty() && !ItemStack.isSameItemSameTags(m.original,left)){
                if(m.run.observing())review(m.run,m.level,m.ref);
                return;
            }
            int n=RewardReceipts.delta(m.before,count(m.inventory,m.original),m.original.getCount(),left.getCount());
            if(n<0){review(m.run,m.level,m.ref);return;}
            if(m.pickup!=null){
                if(n>0){
                    var intake=new GroundTrail.Intake(m.level.dimension().location().toString(),
                            m.original.getCount(),left.getCount(),n);
                    m.run.rewards.receipts.withdraw(m.pickup,intake,Action.PICKUP,m.player.getUUID(),m.level.getGameTime());
                    m.run.rewardChanged();
                }
                return;
            }
            note(m.run,new Event(m.ref,n==0?Action.FULL:Action.STORE,n,
                    m.level.getGameTime(),m.player.getUUID(),null,null));
        }catch(RuntimeException | LinkageError bad){m.run.rewards.skip();m.run.rewardChanged();}
    }
    public static boolean receive(Inventory inv,ItemStack stack,Player actor,ItemStack original,ItemEntity drop){
        var m=begin(actor,inv,stack,original,"starter",drop);
        boolean result=inv.add(stack);
        finish(m,stack);return result;
    }
    public static boolean award(ServerPlayer player,ItemStack stack){
        var m=begin(player,player.getInventory(),stack,stack,"advancement",null);
        boolean result=player.addItem(stack);
        finish(m,stack);return result;
    }
}
