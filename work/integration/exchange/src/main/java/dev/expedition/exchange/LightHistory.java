package dev.expedition.exchange;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

/** A single durable fact per cleared 128-block district. No running battles, personal claim or player NBT. */
final class LightHistory extends SavedData {
    static final String FILE="expedition_last_light";
    record Memory(BlockPos centre,long tick){}
    private final Map<Long,Memory> rows=new LinkedHashMap<>();
    private CompoundTag unknown;
    static long district(BlockPos pos){return ((long)(pos.getX()>>7)<<32) | ((pos.getZ()>>7)&0xffffffffL);}
    boolean valid(){return unknown==null;}
    int count(){return rows.size();}
    Memory seen(BlockPos pos){return rows.get(district(pos));}
    boolean ready(BlockPos pos,long now){
        var old=seen(pos);
        return valid() && now>=0 && (old==null || now>=old.tick && now-old.tick>=12000);
    }
    boolean remember(BlockPos pos,long now){
        if(!ready(pos,now))return false;
        boolean first=rows.put(district(pos),new Memory(pos.immutable(),now))==null;
        setDirty();
        return first;
    }
    static LightHistory read(CompoundTag input){
        var out=new LightHistory();
        if(out.parse(input))return out;
        out.rows.clear();out.unknown=input.copy();return out;
    }
    private boolean parse(CompoundTag tag){
        if(tag.size()!=2 || !tag.contains("schema",Tag.TAG_INT) || tag.getInt("schema")!=1
                || !(tag.get("lights") instanceof ListTag list)
                || !list.isEmpty() && list.getElementType()!=Tag.TAG_COMPOUND)return false;
        for(int i=0;i<list.size();i++){
            var row=list.getCompound(i);
            if(row.size()!=2 || !row.contains("centre",Tag.TAG_LONG) || !row.contains("tick",Tag.TAG_LONG))return false;
            var p=BlockPos.of(row.getLong("centre"));
            long tick=row.getLong("tick");
            if(Math.abs(p.getX())>30000000 || Math.abs(p.getZ())>30000000 || tick<0 ||
                    rows.putIfAbsent(district(p),new Memory(p,tick))!=null)return false;
        }
        return true;
    }
    @Override public CompoundTag save(CompoundTag tag){
        if(!valid())return unknown.copy();
        var list=new ListTag();
        for(var memory:rows.values()){
            var row=new CompoundTag();
            row.putLong("centre",memory.centre.asLong());row.putLong("tick",memory.tick);
            list.add(row);
        }
        tag.putInt("schema",1);
        tag.put("lights",list);
        return tag;
    }
}
