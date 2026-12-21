package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.CompoundTag;
import java.util.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;

/** Private controller-side proof. Only the next confirmed session can use it.
 * Require the original controller, an unchanged in-flight branch, and one
 * unambiguous serialized inventory slot. Never match nearby similar items. */
record BeltStamp(String run,int epoch,String host,long controller,int index,int bundle,
                 int through,Ref source,int count) {
    static final String KEY="expedition_bridge:freight_v1";
    BeltStamp {
        if(!run.matches("[0-9a-f]{16}") || epoch<0 || epoch==Integer.MAX_VALUE || !Cargo.vanilla(host)
                || index<0 || index>=256 || bundle<1 || bundle>16*MAX || through<1 || through>MAX
                || source.sample()<1 || source.sample()>256 || source.slot()<0 || source.slot()>=64
                || source.branch()<0 || source.branch()>16*MAX || count<=0 || count>64)
            throw new IllegalArgumentException("Invalid controller stamp");
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putString("Run",run);n.putString("Host",host);n.putLong("Controller",controller);
        n.putIntArray("Route",new int[]{epoch,index,bundle,through,source.sample(),source.slot(),source.branch(),count});
        return n;
    }
    static BeltStamp read(CompoundTag n){
        int[] a=n.getIntArray("Route");
        if(a.length!=8)throw new IllegalArgumentException("Invalid route");
        var proof=new BeltStamp(n.getString("Run"),a[0],n.getString("Host"),n.getLong("Controller"),
                a[1],a[2],a[3],new Ref(a[4],a[5],a[6]),a[7]);
        if(!proof.save().equals(n))throw new IllegalArgumentException("Noncanonical controller stamp");
        return proof;
    }
    static void unique(List<BeltStamp> rows){
        var slots=new HashSet<Integer>();var ids=new HashSet<Integer>();
        for(var row:rows)if(!slots.add(row.index)||!ids.add(row.bundle))
            throw new IllegalArgumentException("Ambiguous controller stamp");
    }
    GroundTrail.Ground match(BuildingDiscovery d,String dimension,long pos){
        if(!d.observing()||!run.equals(d.id)||epoch+1!=d.epoch()||!host.equals(dimension)||controller!=pos)return null;
        var r=d.rewards.receipts;var g=r.trail.onBelt(bundle);
        if(g==null||g.plain()!=0||g.refs().size()!=1||!g.ref().equals(source)||!host.equals(g.host())
                ||r.trail.count(g)!=count||!r.unchanged(g,through)||r.size()>=MAX)return null;
        return g;
    }
    GroundTrail.Ground consume(BuildingDiscovery d,String dimension,long pos,long tick){
        return consume(d,dimension,pos,tick,Action.REJOIN);
    }
    GroundTrail.Ground consume(BuildingDiscovery d,String dimension,long pos,long tick,Action action){
        if(!action.reattaches()||match(d,dimension,pos)==null)return null;
        var r=d.rewards.receipts;int next=r.size()+1;
        r.add(new Event(source,action,0,tick,null,null,null,new GroundTrail.Motion(bundle,next,count,0,host)));
        d.rewardChanged();
        return r.trail.onBelt(next);
    }
}
