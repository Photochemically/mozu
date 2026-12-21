package dev.expedition.bridge.content.wda;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

/** Observe serialized slots without touching an unopened loot table or
 * changing the native transfer result. No inventory or location in reports. */
public final class HopperRecovery {
    private record Waiting(HopperStamp proof,WeakReference<ItemStack> stack){}
    private final List<Waiting> pending=new ArrayList<>();
    private HopperRecovery(){}
    public static void write(HopperBlockEntity h,CompoundTag n){
        n.remove(HopperStamp.KEY);
        if(!(h.getLevel() instanceof ServerLevel level)||h.isRemoved()||n.contains("LootTable")||!n.contains("Items"))return;
        var d=NaturalBuildings.saving(level);if(d==null)return;
        try{
            String host=level.dimension().location().toString();var tags=new ListTag();
            for(int i=0;i<5;i++){
                var stamp=d.freight.lots.stamp(h,d,host,i);
                if(stamp!=null&&stamp.matches(n,h.getItem(i).save(new CompoundTag())))tags.add(stamp.save());
            }
            if(!tags.isEmpty()){HopperStamp.read(tags);n.put(HopperStamp.KEY,tags);}
        }catch(RuntimeException|LinkageError ignored){/* native save still succeeds */}
    }
    public static HopperRecovery read(HopperBlockEntity h,CompoundTag n){
        if(n.contains("LootTable")||!n.contains(HopperStamp.KEY))return null;
        try{
            var result=new HopperRecovery();
            for(var stamp:HopperStamp.read(n.getList(HopperStamp.KEY,Tag.TAG_COMPOUND))){
                var item=h.getItem(stamp.slot());
                if(!stamp.matches(n,item.save(new CompoundTag())))return null;
                result.pending.add(new Waiting(stamp,new WeakReference<>(item)));
            }
            return result;
        }catch(RuntimeException|LinkageError bad){return null;}
    }
    public boolean done(HopperBlockEntity h){
        if(!(h.getLevel() instanceof ServerLevel level)||h.isRemoved())return true;
        var d=NaturalBuildings.tracking(level);if(d==null)return false;
        try{
            if(!Freight.visible(h,level))return true;
            var pos=h.getBlockPos();var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            for(var row:pending){
                var proof=row.proof;var stack=row.stack.get();
                if(stack==null||stack!=h.getItem(proof.slot())||stack.getCount()!=proof.stock().left()
                        ||!proof.valid(d,level.dimension().location().toString(),pos.asLong(),chunk))continue;
                d.freight.lots.recover(h,d,proof,stack,level.getGameTime());
            }
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
        return true;
    }
}
