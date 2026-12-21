package dev.expedition.bridge.content.wda;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.server.level.ServerLevel;
import static dev.expedition.bridge.content.wda.Freight.Ride;
import static dev.expedition.bridge.content.wda.GroundTrail.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;

/** Observe the actual offers made by one machine during this tick. A simulated
 * insert, a proposed split ratio or an unobserved outlet is not a delivery. */
public final class FreightMachines {
    private final Freight freight;
    FreightMachines(Freight freight){this.freight=freight;}
    private record Load(Object old,Ride ride){}
    private final Map<BlockEntity,Load> loads=new WeakHashMap<>();
    private final Map<BlockEntity,List<ItemStack>> thrown=new IdentityHashMap<>();
    private static final class Batch {
        final BlockEntity owner;
        final Ride ride;
        final List<Offer> accepted=new ArrayList<>();
        boolean conflict;
        Batch(BlockEntity owner,Ride ride){this.owner=owner;this.ride=ride;}
    }
    static final class Offer {
        final BlockEntity owner;
        final Ride ride;
        final ItemStack sent;
        final int count;
        Object token;
        ItemStack copy;
        ItemEntity entity;
        boolean conflict;
        Offer(BlockEntity owner,Ride ride,ItemStack sent){
            this.owner=owner;this.ride=ride;this.sent=sent;count=sent.getCount();
        }
        void receive(Object token,ItemStack copy){
            if(this.token!=null || entity!=null)conflict=true;
            this.token=token;this.copy=copy;
        }
    }
    private Batch batch;
    private Offer offer;
    Offer offering(ItemStack sent){return offer!=null && offer.sent==sent?offer:null;}
    void endTick(){batch=null;offer=null;thrown.clear();}
    void clear(){loads.clear();}
    boolean hasLoad(BlockEntity tunnel){return loads.containsKey(tunnel);}
    Ride parked(BlockEntity tunnel,java.util.function.Predicate<Object> vacated){
        var load=loads.get(tunnel);
        if(load==null||batch!=null)return null;
        if(load.old!=null&&(!vacated.test(load.old)||freight.rides.get(load.old)!=load.ride))return null;
        return load.ride;
    }
    void resume(BlockEntity tunnel,Ride ride){loads.put(tunnel,new Load(null,ride));}
    private static FreightMachines active(){
        var f=NaturalBuildings.freight();return f==null?null:f.machines;
    }
    public static void loaded(BlockEntity tunnel,ItemStack stack){
        var x=active();if(x==null)return;
        x.loads.remove(tunnel);if(stack.isEmpty())return;
        Load match=null;
        for(var e:x.freight.rides.entrySet()){
            var ride=e.getValue();
            if(ride.original().get()!=stack || ride.level().get()!=tunnel.getLevel() || e.getKey()==stack)continue;
            if(match!=null)return;
            match=new Load(e.getKey(),ride);
        }
        if(match!=null)x.loads.put(tunnel,match);
    }
    public static Object previous(BlockEntity tunnel){
        var x=active();if(x==null)return null;
        var load=x.loads.get(tunnel);return load==null?null:load.old;
    }
    public static void start(BlockEntity tunnel,ItemStack stack,boolean vacated){
        var x=active();if(x==null)return;
        if(x.batch!=null){x.batch.conflict=true;return;}
        var load=x.loads.remove(tunnel);if(load==null)return;
        var ride=load.ride;
        if(load.old!=null && !x.freight.rides.remove(load.old,ride))return;
        if(!(tunnel.getLevel() instanceof ServerLevel level)||ride.level().get()!=level)return;
        var d=NaturalBuildings.tracking(level);if(d==null)return;
        var g=ride.g();var r=d.rewards.receipts;
        if(r.trail.onBelt(g.number())!=g)return;
        try{
            if(!vacated||stack!=ride.original().get()||g.plain()!=0||g.refs().size()!=1
                    || !GroundSensors.same(g,stack,r.trail.count(g))){
                NativeTransfers.review(d,level,g.ref());return;
            }
            x.batch=new Batch(tunnel,ride);
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    public static void sending(BlockEntity tunnel,ItemStack stack){
        var x=active();if(x==null||x.batch==null||x.batch.owner!=tunnel)return;
        if(x.offer!=null)x.batch.conflict=true;
        x.offer=new Offer(tunnel,x.batch.ride,stack);
    }
    public static void flying(BlockEntity tunnel,ItemEntity item){
        var x=active();if(x==null||x.offer==null||x.offer.owner!=tunnel)return;
        var o=x.offer;
        if(o.token!=null||o.entity!=null||item.getItem()!=o.sent)o.conflict=true;
        o.entity=item;o.copy=item.getItem();
    }
    public static void returned(BlockEntity tunnel,ItemStack sent,ItemStack left){
        var x=active();if(x==null||x.batch==null||x.batch.owner!=tunnel)return;
        var o=x.offer;x.offer=null;
        if(o==null || o.sent!=sent || o.conflict){x.batch.conflict=true;return;}
        if(o.count==0)return;
        if(left==null||!left.isEmpty()){
            if(o.copy!=null || left!=null&&left.getCount()!=o.count)x.batch.conflict=true;
            return;
        }
        if(o.copy==null||x.batch.accepted.size()>=64)x.batch.conflict=true;
        else x.batch.accepted.add(o);
    }
    public static void finish(BlockEntity tunnel,ItemStack rest){
        var x=active();if(x==null||x.batch==null||x.batch.owner!=tunnel)return;
        var b=x.batch;x.batch=null;x.offer=null;
        var level=b.ride.level().get();if(level==null)return;
        var d=NaturalBuildings.tracking(level);if(d==null)return;
        var g=b.ride.g();var r=d.rewards.receipts;
        if(r.trail.onBelt(g.number())!=g)return;
        try{
            int left=r.trail.count(g),steps=0,sum=0;
            var seen=Collections.newSetFromMap(new IdentityHashMap<>());
            for(var o:b.accepted){
                if(!GroundSensors.same(g,o.sent,o.count)||!GroundSensors.same(g,o.copy,o.count)
                        || !seen.add(o.token==null?o.entity:o.token) || o.token!=null&&x.freight.rides.containsKey(o.token)
                        || o.entity!=null && (!GroundSensors.present(level,o.entity)||o.entity.getItem()!=o.copy
                            || r.ground(o.entity.getUUID())!=null||r.trail.retired(o.entity.getUUID())))b.conflict=true;
                sum=Math.addExact(sum,o.count);steps+=o.entity==null?1:2;
            }
            if(b.conflict||steps+r.size()>RewardReceipts.MAX||sum+rest.getCount()!=left
                    || !rest.isEmpty()&&!GroundSensors.same(g,rest,left-sum)){
                NativeTransfers.review(d,level,g.ref());return;
            }
            for(var o:b.accepted){
                int id=r.size()+1;left-=o.count;
                r.add(new Event(g.ref(),DIVERT,0,level.getGameTime(),null,null,null,
                        new Motion(g.number(),id,o.count,left,g.host())));
                var next=r.trail.onBelt(id);
                if(o.entity!=null)r.add(new Event(next.ref(),EJECT,0,level.getGameTime(),null,o.entity.getUUID(),null,
                        new Motion(id,0,o.count,0,g.host())));
                else x.freight.rides.put(o.token,new Ride(next,new WeakReference<>(o.copy),b.ride.level()));
                d.rewardChanged();
            }
            if(left>0)x.loads.put(tunnel,new Load(null,new Ride(g,new WeakReference<>(rest),b.ride.level())));
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
    }
    public static void sawThrow(BlockEntity saw,ItemEntity item){
        var x=active();if(x==null || !Freight.watching(item.getItem()))return;
        Freight.preparing(item.getItem(),item);
        x.thrown.computeIfAbsent(saw,k->new ArrayList<>()).add(item.getItem());
    }
    public static void sawClear(BlockEntity saw){
        var x=active();if(x==null)return;
        var stacks=x.thrown.remove(saw);
        if(stacks!=null)for(var stack:stacks)Freight.ejected(stack,stack);
    }
    public static void sawOffer(BlockEntity saw,ItemStack stack){
        var x=active();if(x==null||x.batch!=null)return;
        var ride=x.freight.rides.get(stack);
        x.offer=ride==null?null:new Offer(saw,ride,stack);
    }
    public static void sawSent(BlockEntity saw,ItemStack left){
        var x=active();if(x==null||x.offer==null||x.offer.owner!=saw)return;
        var o=x.offer;x.offer=null;
        if(!o.conflict && left.isEmpty() && o.token!=null && o.copy!=null){
            x.freight.acceptSaw(o);
        }else if(x.freight.rides.remove(o.sent,o.ride)){
            var level=o.ride.level().get();if(level==null)return;
            var d=NaturalBuildings.tracking(level);
            if(d!=null && d.rewards.receipts.trail.onBelt(o.ride.g().number())==o.ride.g())
                NativeTransfers.review(d,level,o.ride.g().ref());
        }
    }
}
