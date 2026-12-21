package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import static dev.expedition.bridge.content.wda.GroundTrail.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;

/** Reads existing entities only. Never spawns, inserts, force-loads or cancels. */
public final class GroundSensors {
    private record Pair(Ground dst,Ground src,ItemEntity other,int base,int count){}
    private record Intake(Ground ground,Container box,ItemStack sample,int before,int count,Action action,HopperLots.View slots){}
    private final Map<ItemEntity,Pair> pairs=new IdentityHashMap<>();
    private final Map<ItemEntity,Intake> intakes=new IdentityHashMap<>();
    void clear(){pairs.clear();intakes.clear();}
    private static String host(ServerLevel l){return l.dimension().location().toString();}
    static boolean present(ServerLevel l,ItemEntity e){
        return e.level()==l && !e.isRemoved() && l.getEntity(e.getUUID())==e;
    }
    static boolean matches(RewardReceipts r,Ground g,ServerLevel level,ItemEntity entity){
        return g!=null && g==r.ground(entity.getUUID()) && g.host().equals(host(level))
                && present(level,entity) && same(g,entity.getItem(),r.trail.count(g));
    }
    static boolean same(Ground g,ItemStack stack,int count){
        return !stack.isEmpty() && stack.getCount()==count && g.identity().equals(NativeTransfers.identity(stack));
    }
    private static void reject(BuildingDiscovery d,ServerLevel l,Ground a,Ground b){
        var r=d.rewards.receipts;
        if(a!=null && a==r.ground(a.uuid()))NativeTransfers.review(d,l,a.ref());
        if(b!=null && b==r.ground(b.uuid()))NativeTransfers.review(d,l,b.ref());
    }
    static void skipped(BuildingDiscovery d){d.rewards.skip();d.rewardChanged();}
    public static void merging(ItemEntity dst,ItemStack before,ItemEntity src,ItemStack offered){
        if(!(dst.level() instanceof ServerLevel l))return;
        var d=NaturalBuildings.tracking(l);if(d==null)return;
        var r=d.rewards.receipts;var a=r.ground(dst.getUUID());var b=r.ground(src.getUUID());
        if(a==null && b==null)return;
        try{
            var g=a==null?b:a;
            if(dst==src || !present(l,dst)||!present(l,src)||before!=dst.getItem()||offered!=src.getItem()
                    || (a!=null&&!matches(r,a,l,dst)) || (b!=null&&!matches(r,b,l,src))
                    || !same(g,before,before.getCount())||!same(g,offered,offered.getCount())
                    || r.trail.retired(src.getUUID()) || r.trail.retired(dst.getUUID())
                    || d.sensors.pairs.containsKey(dst)){
                reject(d,l,a,b);return;
            }
            d.sensors.pairs.put(dst,new Pair(a,b,src,before.getCount(),offered.getCount()));
        }catch(RuntimeException|LinkageError bad){reject(d,l,a,b);skipped(d);}
    }
    public static void merged(ItemEntity dst,ItemEntity src){
        if(!(dst.level() instanceof ServerLevel l))return;
        var d=NaturalBuildings.tracking(l);if(d==null)return;
        var p=d.sensors.pairs.remove(dst);if(p==null)return;
        var r=d.rewards.receipts;
        try{
            var g=p.dst==null?p.src:p.dst;
            if(src!=p.other || r.ground(dst.getUUID())!=p.dst || r.ground(src.getUUID())!=p.src
                    || !present(l,dst) || !src.isRemoved() || !src.getItem().isEmpty()
                    || !same(g,dst.getItem(),Math.addExact(p.count,p.base))){
                reject(d,l,p.dst,p.src);return;
            }
            var m=new Motion(p.src==null?0:p.src.number(),p.dst==null?0:p.dst.number(),p.count,p.base,host(l));
            r.add(new Event(g.ref(),MERGE,0,l.getGameTime(),null,dst.getUUID(),null,m));d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){reject(d,l,p.dst,p.src);skipped(d);}
    }
    // Called on the result of Entity.changeDimension before ItemEntity scans its neighbours.
    public static void travelled(ItemEntity old,ServerLevel target,Entity result){
        if(!(old.level() instanceof ServerLevel l))return;
        var d=NaturalBuildings.tracking(l);if(d==null)return;
        var r=d.rewards.receipts;var g=r.ground(old.getUUID());if(g==null)return;
        try{
            if(result==null && matches(r,g,l,old))return;
            if(!old.isRemoved() || !(result instanceof ItemEntity next) || !g.host().equals(host(l))
                    || target.getServer()!=l.getServer() || !present(target,next)
                    || !same(g,next.getItem(),r.trail.count(g))){
                reject(d,l,g,null);return;
            }
            var m=new Motion(g.number(),0,r.trail.count(g),0,host(target));
            r.add(new Event(g.ref(),TRAVEL,0,l.getGameTime(),null,next.getUUID(),null,m));d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){reject(d,l,g,null);skipped(d);}
    }
    private static Action device(ServerLevel l,Container c){
        if(c instanceof HopperBlockEntity h && c.getClass()==HopperBlockEntity.class
                && h.getLevel()==l && !h.isRemoved() && !h.saveWithoutMetadata().contains("LootTable")){
            var pos=h.getBlockPos();var chunk=l.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk!=null && chunk.getBlockEntities().get(pos)==h)return HOPPER;
        }
        if(c instanceof MinecartHopper h && c.getClass()==MinecartHopper.class
                && h.level()==l && !h.isRemoved() && l.getEntity(h.getUUID())==h && h.getLootTable()==null)return CART;
        return null;
    }
    public static void collecting(Container c,ItemEntity item){
        if(!(item.level() instanceof ServerLevel l))return;
        var d=NaturalBuildings.tracking(l);if(d==null)return;
        var r=d.rewards.receipts;var g=r.ground(item.getUUID());if(g==null)return;
        try{
            if(!matches(r,g,l,item)||d.sensors.intakes.containsKey(item)){reject(d,l,g,null);return;}
            var action=device(l,c);
            if(action==null)return; // do not read slots in unopened loot containers
            var sample=item.getItem().copy();
            d.sensors.intakes.put(item,new Intake(g,c,sample,NativeTransfers.count(c,sample),sample.getCount(),action,
                    c instanceof HopperBlockEntity h?new HopperLots.View(h):null));
        }catch(RuntimeException|LinkageError bad){reject(d,l,g,null);skipped(d);}
    }
    public static void collected(Container c,ItemEntity item,boolean removed){
        if(!(item.level() instanceof ServerLevel l))return;
        var d=NaturalBuildings.tracking(l);if(d==null)return;
        var p=d.sensors.intakes.remove(item);if(p==null)return;
        var r=d.rewards.receipts;
        try{
            int left=removed?0:item.getItem().getCount();
            if(p.box!=c || p.ground!=r.ground(item.getUUID()) || device(l,c)!=p.action
                    || (removed?!item.isRemoved():!present(l,item)||!same(p.ground,item.getItem(),left))){
                reject(d,l,p.ground,null);return;
            }
            int n=RewardReceipts.delta(p.before,NativeTransfers.count(c,p.sample),p.count,left);
            if(n<0){reject(d,l,p.ground,null);return;}
            if(n>0){
                r.withdraw(p.ground,new GroundTrail.Intake(host(l),p.count,left,n),p.action,null,l.getGameTime());
                d.rewardChanged();
                if(p.box instanceof HopperBlockEntity hopper){
                    d.freight.lots.arrive(hopper,p.slots,r,p.ground,n);
                    d.freight.remember(l,hopper,r,p.ground);
                }
            }
        }catch(RuntimeException|LinkageError bad){reject(d,l,p.ground,null);skipped(d);}
    }
}
