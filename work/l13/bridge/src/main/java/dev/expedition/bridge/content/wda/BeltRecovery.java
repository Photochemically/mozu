package dev.expedition.bridge.content.wda;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.lang.ref.WeakReference;
import java.util.*;

/** Opt-in server save metadata alongside Inventory, outside every ItemStack.
 * No client packet, no lazyClientItem, no queue or neighbouring block scan. */
public final class BeltRecovery {
    private record Pending(BeltStamp stamp,WeakReference<TransportedItemStack> token,WeakReference<ItemStack> item){}
    private final List<Pending> pending=new ArrayList<>();
    private BeltRecovery(){}
    public static void write(BlockEntity belt,CompoundTag tag,List<TransportedItemStack> items){
        if(!(belt.getLevel() instanceof ServerLevel level)||belt.isRemoved()||items.isEmpty()||items.size()>256)return;
        var d=NaturalBuildings.saving(level);if(d==null)return;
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
            if(!stamps.isEmpty()){
                BeltStamp.unique(stamps);var list=new ListTag();
                for(var stamp:stamps)list.add(stamp.save());
                tag.put(BeltStamp.KEY,list);
            }
        }catch(RuntimeException|LinkageError ignored){/* leave the in-flight entry unresolved */}
    }
    public static BeltRecovery read(CompoundTag tag,List<TransportedItemStack> items){
        var raw=tag.getList(BeltStamp.KEY,Tag.TAG_COMPOUND);
        if(raw.isEmpty()||raw.size()>items.size()||items.size()>256)return null;
        try{
            if(tag.getCompound("Inventory").getList("Items",Tag.TAG_COMPOUND).size()!=items.size())return null;
            var stamps=new ArrayList<BeltStamp>();
            for(int i=0;i<raw.size();i++)stamps.add(BeltStamp.read(raw.getCompound(i)));
            BeltStamp.unique(stamps);
            var state=new BeltRecovery();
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
            var g=p.stamp.match(d,host,pos);
            if(g==null || !GroundSensors.same(g,token.stack,p.stamp.count()))continue;
            var next=p.stamp.consume(d,host,pos,level.getGameTime());
            if(next!=null)d.freight.rides.put(token,new Freight.Ride(next,new WeakReference<>(token.stack),new WeakReference<>(level)));
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
        return true;
    }
}
