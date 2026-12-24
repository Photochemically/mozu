package dev.expedition.bridge.storage;

import dev.expedition.bridge.domain.FieldTrace;
import net.minecraft.nbt.*;
import java.util.*;

final class FieldTraceNbt {
    private FieldTraceNbt(){}
    static CompoundTag write(FieldTrace trace){
        var tag=new CompoundTag();
        tag.putUUID("Portal",trace.portal()); tag.putUUID("Run",trace.run());
        tag.putInt("Pocket",trace.pocket()); tag.putLong("Seed",trace.seed());
        if(trace.resident()!=null){
            tag.putUUID("Resident",trace.resident());
            tag.putIntArray("Station",trace.station().xyz());
        }
        var plots=new ListTag();
        for(var plot:trace.plots()){
            var entry=new CompoundTag();
            entry.putString("Site",plot.id());entry.putIntArray("Origin",plot.origin().xyz());
            plots.add(entry);
        }
        tag.put("Plots",plots);
        return tag;
    }
    private static FieldTrace.Point point(int[] v){
        if(v.length!=3)throw new IllegalArgumentException("Invalid field location");
        return new FieldTrace.Point(v[0],v[1],v[2]);
    }
    static FieldTrace read(CompoundTag tag){
        if(!tag.hasUUID("Portal")||!tag.hasUUID("Run")||!tag.contains("Seed",Tag.TAG_LONG)
                ||!tag.contains("Pocket",Tag.TAG_INT)||tag.contains("Resident")!=tag.contains("Station")
                ||tag.contains("Resident")&&!tag.hasUUID("Resident")
                ||!(tag.get("Plots") instanceof ListTag rows)||rows.size()>4
                ||!rows.isEmpty()&&rows.getElementType()!=Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Malformed field receipt");
        var plots=new ArrayList<FieldTrace.Plot>();
        for(int i=0;i<rows.size();i++){
            var plot=rows.getCompound(i);
            plots.add(new FieldTrace.Plot(plot.getString("Site"),point(plot.getIntArray("Origin"))));
        }
        return new FieldTrace(tag.getUUID("Portal"),tag.getInt("Pocket"),tag.getLong("Seed"),tag.getUUID("Run"),
                plots,tag.contains("Resident")?tag.getUUID("Resident"):null,
                tag.contains("Station")?point(tag.getIntArray("Station")):null);
    }
}
