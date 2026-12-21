package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import net.minecraft.nbt.*;
import java.util.*;
import java.util.regex.Pattern;

/** Evidence of the original roll only. No stack NBT, player data or retroactive revaluation. */
record PriceGaps(Map<String,Integer> items,int remainder) {
    private static final int LIMIT=16;
    private static final Pattern ID=Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static boolean eligible(String id){return id.length()<=128 && ID.matcher(id).matches();}
    PriceGaps {
        items=Collections.unmodifiableMap(new TreeMap<>(items));
        if(items.size()>LIMIT || remainder<0 || remainder>32768
                || items.entrySet().stream().anyMatch(e->!eligible(e.getKey())||e.getValue()<1||e.getValue()>32768)
                || total(items,remainder)<1 || total(items,remainder)>32768)
            throw new IllegalArgumentException("Invalid unpriced breakdown");
    }
    private static int total(Map<String,Integer> map,int rest){
        for(int count:map.values())rest+=count;
        return rest;
    }
    int size(){return total(items,remainder);}
    static PriceGaps capture(List<Row> rows,int expected){
        if(expected==0)return null;
        var counts=new TreeMap<String,Integer>();
        for(var row:rows){
            // Appended items and gems have no base component; they spend the dynamic allowance.
            if(row.base36()!=0 || row.source()==Source.EXTRA || row.source()==Source.GEM)continue;
            if(eligible(row.id()))counts.merge(row.id(),row.count(),Integer::sum);
        }
        var detail=new TreeMap<String,Integer>();
        counts.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry::getKey)).limit(LIMIT).forEach(e->detail.put(e.getKey(),e.getValue()));
        return new PriceGaps(detail,expected-total(detail,0));
    }
    JsonObject report(){
        var out=new JsonObject();var ids=new JsonObject();
        items.forEach(ids::addProperty);
        out.add("items",ids);out.addProperty("remainder",remainder);return out;
    }
    CompoundTag save(){
        var out=new CompoundTag();var ids=new CompoundTag();
        items.forEach(ids::putInt);out.put("Items",ids);out.putInt("Remainder",remainder);return out;
    }
    static PriceGaps load(Tag raw,int expected){
        if(!(raw instanceof CompoundTag tag) || !tag.contains("Remainder",Tag.TAG_INT)
                || !(tag.get("Items") instanceof CompoundTag ids)||ids.size()>LIMIT)
            throw new IllegalArgumentException("Invalid unpriced evidence");
        var detail=new TreeMap<String,Integer>();
        for(var id:ids.getAllKeys()){
            if(!ids.contains(id,Tag.TAG_INT))throw new IllegalArgumentException("Invalid unpriced count");
            detail.put(id,ids.getInt(id));
        }
        var saved=new PriceGaps(detail,tag.getInt("Remainder"));
        if(saved.size()!=expected)throw new IllegalArgumentException("Unpriced count changed");
        return saved;
    }
}
