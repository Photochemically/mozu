package dev.expedition.bridge.content.wda;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity;
import com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity;
import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import java.lang.ref.WeakReference;
import java.util.*;
import static dev.expedition.bridge.content.wda.MachineStamp.Bank;
import static dev.expedition.bridge.content.wda.MachineStamp.Bank.*;

/** Resume only the deserialized object, never a replacement of equal type.
 * An unloaded, changed or transferred machine cannot claim a stale proof. */
public final class MachineRecovery {
    public interface Tunnel { ItemStack expedition$bufferedStack(); }
    private record Buffer(IItemHandler inv,List<ItemStack> queue){
        Buffer(IItemHandler inv){this(inv,null);}
        Buffer(List<ItemStack> queue){this(null,queue);}
        int slots(){return inv==null?queue.size():inv.getSlots();}
        ItemStack item(int slot){return inv==null?queue.get(slot):inv.getStackInSlot(slot);}
        boolean matches(Bank bank,CompoundTag n,int slot,ItemStack item){
            return !item.isEmpty()&&bank.matches(n,slots(),slot,item.save(new CompoundTag()));
        }
    }
    private record Pending(MachineStamp stamp,WeakReference<ItemStack> item){}
    private final List<Pending> waiting=new ArrayList<>();
    private MachineRecovery(){}
    private static Map<Bank,Buffer> buffers(BlockEntity machine){
        if(machine instanceof BasinFreight.Slots b)
            return Map.of(BASIN_SIDE,new Buffer(b.expedition$overflow()),
                    BASIN_IN,new Buffer(b.expedition$inputs()),BASIN_OUT,new Buffer(b.expedition$outputs()));
        if(machine instanceof MillstoneBlockEntity m)
            return Map.of(MILL_IN,new Buffer(m.inputInv),MILL_OUT,new Buffer(m.outputInv));
        if(machine instanceof SawBlockEntity s)return Map.of(SAW,new Buffer(s.inventory));
        if(machine instanceof CrushingWheelControllerBlockEntity c)return Map.of(CRUSH,new Buffer(c.inventory));
        if(machine instanceof Tunnel t)return Map.of(TUNNEL,new Buffer(List.of(t.expedition$bufferedStack())));
        return Map.of();
    }
    public static void write(BlockEntity tile,CompoundTag n,MachineRecovery paused){
        n.remove(MachineStamp.KEY);
        if(!(tile.getLevel() instanceof ServerLevel l)||tile.isRemoved())return;
        var d=NaturalBuildings.pendingSave(l,paused==null||paused.waiting.isEmpty()?null:
                paused.waiting.get(0).stamp.ticket().run());
        if(d==null)return;
        try{
            var result=new ListTag();var r=d.rewards.receipts;
            var buffers=buffers(tile);
            for(var entry:buffers.entrySet()){
                var bank=entry.getKey();var inv=entry.getValue();
                if(inv.slots()>64)return;
                for(int i=0;i<inv.slots();i++){
                    var stack=inv.item(i);if(stack.isEmpty())continue;
                    var ride=bank==TUNNEL?d.freight.machines.parked(tile,
                            old->old instanceof TransportedItemStack token&&token.stack.isEmpty()):d.freight.rides.get(stack);
                    if(ride==null||ride.level().get()!=l||ride.original().get()!=stack)continue;
                    var g=ride.g();
                    if(r.trail.onBelt(g.number())!=g||g.plain()!=0||g.refs().size()!=1
                            ||!g.host().equals(l.dimension().location().toString())
                            ||!GroundSensors.same(g,stack,r.trail.count(g))||!inv.matches(bank,n,i,stack))continue;
                    var proof=new BeltStamp(d.id,d.epoch(),g.host(),tile.getBlockPos().asLong(),i,
                            g.number(),r.size(),g.ref(),stack.getCount());
                    if(result.size()>=64)return;
                    result.add(new MachineStamp(bank,proof).save());
                }
            }
            if(paused!=null&&!d.observing()&&result.isEmpty()){
                String host=l.dimension().location().toString();long pos=tile.getBlockPos().asLong();
                for(var row:paused.waiting){
                    var stamp=row.stamp;var proof=stamp.ticket();var inv=buffers.get(stamp.bank());
                    int i=proof.index();var item=row.item.get();
                    if(inv==null||item==null||i>=inv.slots()||inv.item(i)!=item||!inv.matches(stamp.bank(),n,i,item))continue;
                    var g=proof.parked(d,host,pos);
                    if(g!=null&&GroundSensors.same(g,item,proof.count()))result.add(stamp.save());
                }
            }
            if(!result.isEmpty()){
                MachineStamp.read(result,buffers.keySet());
                n.put(MachineStamp.KEY,result);
            }
        }catch(RuntimeException|LinkageError ignored){/* no speculative recovery */}
    }
    public static MachineRecovery read(BlockEntity tile,CompoundTag n){
        if(!n.contains(MachineStamp.KEY))return null;
        try{
            var state=new MachineRecovery();var buffers=buffers(tile);
            var tags=n.getList(MachineStamp.KEY,Tag.TAG_COMPOUND);
            for(var stamp:MachineStamp.read(tags,buffers.keySet())){
                var inv=buffers.get(stamp.bank());int i=stamp.ticket().index();
                if(i>=inv.slots())return null;
                var item=inv.item(i);
                if(!inv.matches(stamp.bank(),n,i,item))return null;
                state.waiting.add(new Pending(stamp,new WeakReference<>(item)));
            }
            return state;
        }catch(RuntimeException|LinkageError ignored){return null;}
    }
    public boolean done(BlockEntity tile){
        if(!(tile.getLevel() instanceof ServerLevel l)||tile.isRemoved())return true;
        var d=NaturalBuildings.tracking(l);if(d==null)return false;
        var pos=tile.getBlockPos();
        var chunk=l.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null||chunk.getBlockEntities().get(pos)!=tile)return true;
        String host=l.dimension().location().toString();
        try{
            var buffers=buffers(tile);
            for(var p:waiting){
                var proof=p.stamp.ticket();var bank=p.stamp.bank();var item=p.item.get();
                var inv=buffers.get(bank);
                if(item==null||item.isEmpty()||inv==null||proof.index()>=inv.slots()||inv.item(proof.index())!=item
                        ||d.freight.rides.containsKey(item)||bank==TUNNEL&&d.freight.machines.hasLoad(tile))continue;
                var g=proof.match(d,host,pos.asLong(),proof.epoch()==d.epoch());
                if(g==null||!GroundSensors.same(g,item,proof.count()))continue;
                var next=proof.consume(d,host,pos.asLong(),l.getGameTime(),bank.resume(),chunk,MachineStamp.KEY,p.stamp.save());
                if(next==null)continue;
                var ride=new Freight.Ride(next,new WeakReference<>(item),new WeakReference<>(l));
                if(bank==TUNNEL)d.freight.machines.resume(tile,ride);
                else d.freight.rides.put(item,ride);
            }
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
        return true;
    }
}
