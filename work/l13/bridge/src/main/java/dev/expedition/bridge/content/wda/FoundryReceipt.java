package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Rebuild deterministic chest quotas from ALL signed coordinates, including already opened chests. */
record FoundryReceipt(FoundryBudget.Stock original,Map<String,Integer> tables,int cages) {
    FoundryReceipt {
        tables=Map.copyOf(tables);
        if(cages<0||cages>16384||tables.entrySet().stream().anyMatch(e->FoundryBudget.limit(e.getKey())==0
                ||e.getValue()<1||e.getValue()>32768))throw new IllegalArgumentException("Invalid foundry receipt");
    }
    static FoundryReceipt from(FoundryLayout layout){
        return new FoundryReceipt(layout.stock,layout.roots,
                Math.toIntExact(layout.features.stream().filter(f->f.kind().equals("cage")).count()));
    }
    SiteEndowment endow(int tier){return new SiteEndowment(FoundrySite.keep(tier,original).units(),List.of(),this);}
    CompoundTag save(){
        var tag=new CompoundTag();
        tag.putIntArray("Original",original.pack());tag.putInt("Cages",cages);
        var counts=new CompoundTag();
        tables.forEach(counts::putInt);
        tag.put("Tables",counts);
        return tag;
    }
    static FoundryReceipt load(CompoundTag n){
        if(!n.contains("Tables",10)||!n.contains("Cages",3))throw new IllegalArgumentException("Incomplete foundry receipt");
        var t=n.getCompound("Tables");
        var map=new TreeMap<String,Integer>();
        for(String id:t.getAllKeys())map.put(id,t.getInt(id));
        return new FoundryReceipt(FoundryBudget.Stock.unpack(n.getIntArray("Original")),map,n.getInt("Cages"));
    }
    JsonObject snapshot(int tier){
        var out=new JsonObject();
        var kept=FoundrySite.keep(tier,original);
        out.addProperty("stock36",kept.units());
        out.addProperty("debris",kept.debris());out.addProperty("goldBlocks",kept.goldBlocks());
        out.addProperty("goldOre",kept.goldOre());out.addProperty("original36",original.units());
        out.addProperty("spawners",cages);
        var mix=new JsonObject();new TreeMap<>(tables).forEach(mix::addProperty);out.add("tables",mix);
        return out;
    }
}
