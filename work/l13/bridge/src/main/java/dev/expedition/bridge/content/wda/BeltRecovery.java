package dev.expedition.bridge.content.wda;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.lang.ref.WeakReference;
import java.util.*;

/** Opt-in server save metadata alongside Inventory, outside every ItemStack.
 * Pending queue metadata is negative evidence only. Never recreate stacks. */
public final class BeltRecovery {
    private record Pending(BeltStamp stamp,WeakReference<TransportedItemStack> token,WeakReference<ItemStack> item){}
    private final List<Pending> pending=new ArrayList<>();
    public interface Waiting { List<TransportedItemStack> expedition$awaiting(); }
    private final List<BeltStamp> gaps=new ArrayList<>();
    private BeltRecovery(){}
    public static void write(BlockEntity belt,CompoundTag tag,List<TransportedItemStack> items,Object inventory,BeltRecovery paused){
        tag.remove(BeltStamp.KEY);tag.remove(BeltStamp.QUEUED);
        if(!(inventory instanceof Waiting queue))return;
        if(!(belt.getLevel() instanceof ServerLevel level)||belt.isRemoved()||items.size()>256)return;
        var d=NaturalBuildings.pendingSave(level,paused==null?null:
                !paused.pending.isEmpty()?paused.pending.get(0).stamp.run():
                !paused.gaps.isEmpty()?paused.gaps.get(0).run():null);
        if(d==null)return;
        try{
            var raw=tag.getCompound("Inventory").getList("Items",Tag.TAG_COMPOUND);
            if(raw.size()!=items.size())return;
            var stamps=new ArrayList<BeltStamp>();var r=d.rewards.receipts;
            for(int i=0;i<items.size();i++){
                var token=items.get(i);var ride=d.freight.rides.get(token);
                if(ride==null||ride.level().get()!=level||ride.original().get()!=token.stack)continue;
                var g=ride.g();
                if(r.trail.onBelt(g.number())!=g||g.plain()!=0||g.refs().size()!=1
                        ||!g.host().equals(level.dimension().location().toString())
                        ||!GroundSensors.same(g,token.stack,r.trail.count(g))
                        ||!raw.getCompound(i).equals(token.serializeNBT()))continue;
                stamps.add(new BeltStamp(d.id,d.epoch(),g.host(),belt.getBlockPos().asLong(),i,
                        g.number(),r.size(),g.ref(),token.stack.getCount()));
            }
            var incoming=queue.expedition$awaiting();
            if(!incoming.isEmpty()&&incoming.size()<=256){
                var missing=new ArrayList<BeltStamp>();
                for(int i=0;i<incoming.size();i++){
                    var token=incoming.get(i);var ride=d.freight.rides.get(token);
                    if(ride==null||ride.level().get()!=level||ride.original().get()!=token.stack||items.contains(token))continue;
                    var g=ride.g();
                    if(g.plain()!=0||g.refs().size()!=1||r.trail.onBelt(g.number())!=g
                            ||!g.host().equals(level.dimension().location().toString())
                            ||!GroundSensors.same(g,token.stack,r.trail.count(g)))continue;
                    missing.add(new BeltStamp(d.id,d.epoch(),g.host(),belt.getBlockPos().asLong(),i,
                            g.number(),r.size(),g.ref(),token.stack.getCount()));
                }
                if(!missing.isEmpty()){
                    BeltStamp.unique(missing);var rows=new ListTag();
                    for(var entry:missing)rows.add(entry.save());
                    tag.put(BeltStamp.QUEUED,rows);
                }
            }
            if(paused!=null&&!d.observing()&&stamps.isEmpty()&&!tag.contains(BeltStamp.QUEUED)){
                String host=level.dimension().location().toString();long pos=belt.getBlockPos().asLong();
                for(var row:paused.pending){
                    var token=row.token.get();var proof=row.stamp;int i=proof.index();
                    if(token==null||i>=items.size()||items.get(i)!=token||token.stack!=row.item.get()
                            ||!raw.getCompound(i).equals(token.serializeNBT()))continue;
                    var g=proof.parked(d,host,pos);
                    if(g!=null&&GroundSensors.same(g,token.stack,proof.count()))stamps.add(proof);
                }
                // A missing queued item remains negative evidence only.
                var absent=new ListTag();
                for(var gap:paused.gaps)if(gap.parked(d,host,pos)!=null)absent.add(gap.save());
                if(!absent.isEmpty())tag.put(BeltStamp.QUEUED,absent);
            }
            if(!stamps.isEmpty()){
                BeltStamp.unique(stamps);var list=new ListTag();
                for(var stamp:stamps)list.add(stamp.save());
                tag.put(BeltStamp.KEY,list);
            }
        }catch(RuntimeException|LinkageError ignored){/* leave the in-flight entry unresolved */}
    }
    public static BeltRecovery read(CompoundTag tag,List<TransportedItemStack> items){
        var raw=tag.getList(BeltStamp.KEY,Tag.TAG_COMPOUND);
        var absent=tag.getList(BeltStamp.QUEUED,Tag.TAG_COMPOUND);
        if(raw.isEmpty()&&absent.isEmpty()||absent.size()>256||raw.size()>items.size()||items.size()>256)return null;
        try{
            if(tag.getCompound("Inventory").getList("Items",Tag.TAG_COMPOUND).size()!=items.size())return null;
            var stamps=new ArrayList<BeltStamp>();
            for(int i=0;i<raw.size();i++)stamps.add(BeltStamp.read(raw.getCompound(i)));
            BeltStamp.unique(stamps);
            var state=new BeltRecovery();
            var seen=new HashSet<Integer>();for(var stamp:stamps)seen.add(stamp.bundle());
            for(int i=0;i<absent.size();i++){
                var gap=BeltStamp.read(absent.getCompound(i));
                if(!seen.add(gap.bundle()))return null;
                state.gaps.add(gap);
            }
            BeltStamp.unique(state.gaps);
            for(var proof:stamps){
                var token=items.get(proof.index());
                state.pending.add(new Pending(proof,new WeakReference<>(token),new WeakReference<>(token.stack)));
            }
            return state;
        }catch(RuntimeException|LinkageError ignored){return null;}
    }
    public boolean done(BlockEntity belt,List<TransportedItemStack> items){
        if(!(belt.getLevel() instanceof ServerLevel level)||belt.isRemoved())return true;
        var d=NaturalBuildings.tracking(level);if(d==null)return false;
        String host=level.dimension().location().toString();long pos=belt.getBlockPos().asLong();
        var chunk=level.getChunkSource().getChunkNow(belt.getBlockPos().getX()>>4,belt.getBlockPos().getZ()>>4);
        if(chunk==null||chunk.getBlockEntities().get(belt.getBlockPos())!=belt)return true;
        for(var p:pending)try{
            var token=p.token.get();
            if(token==null || token.stack!=p.item.get() || d.freight.rides.containsKey(token)
                    || !items.contains(token))continue;
            var g=p.stamp.match(d,host,pos,p.stamp.epoch()==d.epoch());
            if(g==null || !GroundSensors.same(g,token.stack,p.stamp.count()))continue;
            var next=p.stamp.consume(d,host,pos,level.getGameTime(),RewardReceipts.Action.REJOIN,
                    chunk,BeltStamp.KEY,p.stamp.save());
            if(next!=null)d.freight.rides.put(token,new Freight.Ride(next,new WeakReference<>(token.stack),new WeakReference<>(level)));
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
        for(var gap:gaps)try{
            boolean local=gap.epoch()==d.epoch();
            var g=gap.match(d,host,pos,local);
            if(g==null||local&&!d.freight.chunks.claim(host,pos,chunk,BeltStamp.QUEUED,gap.save()))continue;
            d.rewards.receipts.add(new RewardReceipts.Event(g.ref(),RewardReceipts.Action.QUEUE_GAP,0,
                    level.getGameTime(),null,null,null,new GroundTrail.Motion(g.number(),0,gap.count(),0,host)));
            d.rewardChanged();
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
        return true;
    }
}
