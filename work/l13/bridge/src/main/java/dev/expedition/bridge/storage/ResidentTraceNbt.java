package dev.expedition.bridge.storage;

import dev.expedition.bridge.domain.ResidentTrace;
import dev.expedition.bridge.domain.FieldTrace.Point;
import net.minecraft.nbt.*;
import java.util.*;

final class ResidentTraceNbt {
    private ResidentTraceNbt(){}
    static CompoundTag write(ResidentTrace trace){
        var tag=new CompoundTag();
        tag.putUUID("Portal",trace.portal());tag.putUUID("Run",trace.run());
        tag.putInt("Pocket",trace.pocket());tag.putLong("Seed",trace.seed());
        tag.putString("Target",trace.target());tag.putInt("Tier",trace.tier());
        tag.putInt("Filtered",trace.filtered());
        var people=new ListTag();
        for(var person:trace.people()){
            var entry=new CompoundTag();
            entry.putUUID("Id",person.id());entry.putIntArray("At",person.spawn().xyz());
            entry.putBoolean("Cleared",person.stalePotential());people.add(entry);
        }
        var sites=new ListTag();
        for(var site:trace.sites()){
            var entry=new CompoundTag();
            entry.putString("Block",site.block());entry.putIntArray("At",site.at().xyz());
            sites.add(entry);
        }
        tag.put("People",people);tag.put("Sites",sites);
        return tag;
    }
    private static Point location(CompoundTag row){
        var v=row.getIntArray("At");
        if(v.length!=3)throw new IllegalArgumentException("Invalid WDA resident position");
        return new Point(v[0],v[1],v[2]);
    }
    private static ListTag rows(CompoundTag tag,String key,int limit){
        if(!(tag.get(key) instanceof ListTag list)||list.size()>limit
                ||!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Invalid WDA village list");
        return list;
    }
    static ResidentTrace read(CompoundTag tag){
        if(!tag.hasUUID("Portal")||!tag.hasUUID("Run")||!tag.contains("Seed",Tag.TAG_LONG)
                ||!tag.contains("Pocket",Tag.TAG_INT)||!tag.contains("Tier",Tag.TAG_INT)
                ||!tag.contains("Filtered",Tag.TAG_INT))throw new IllegalArgumentException("Incomplete WDA village receipt");
        var people=new ArrayList<ResidentTrace.Person>();
        for(var raw:rows(tag,"People",ResidentTrace.MAX_PEOPLE)){
            var row=(CompoundTag)raw;
            if(!row.hasUUID("Id")||!row.contains("Cleared",Tag.TAG_BYTE)||(row.getByte("Cleared")&~1)!=0)
                throw new IllegalArgumentException("Invalid WDA resident");
            people.add(new ResidentTrace.Person(row.getUUID("Id"),location(row),row.getBoolean("Cleared")));
        }
        var sites=new ArrayList<ResidentTrace.Site>();
        for(var raw:rows(tag,"Sites",ResidentTrace.MAX_SITES)){
            var row=(CompoundTag)raw;
            sites.add(new ResidentTrace.Site(location(row),row.getString("Block")));
        }
        return new ResidentTrace(tag.getUUID("Portal"),tag.getInt("Pocket"),tag.getLong("Seed"),tag.getUUID("Run"),
                tag.getString("Target"),tag.getInt("Tier"),tag.getInt("Filtered"),people,sites);
    }
}
