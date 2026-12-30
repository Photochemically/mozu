package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** One bounded, per-player list of counters. Missing devices can never become zero inventory. */
final class StockBook {
    static final String KEY="expedition_exchange_workshop_stock_v1";
    private static final int MAX_FIELDS=160;
    private final NavigableMap<String,Map<String,Long>> sites=new TreeMap<>();
    record Change(String site,String key,Long before,Long after){
        String describe(){
            return site+" · "+key+" "+(before==null?"无":before)+" → "+(after==null?"无":after);
        }
    }
    private static void validate(String name){
        if(name.isBlank() || name.length()>256 || name.chars().anyMatch(c->c<32 || c==127))
            throw new IllegalArgumentException("stock key");
    }
    void capture(String site,Map<String,Long> values){
        validate(site);
        if(sites.size()>=WorkshopPair.MAX || values.isEmpty() || values.size()>MAX_FIELDS || sites.containsKey(site))
            throw new IllegalArgumentException("stock scope");
        for(var row:values.entrySet()){
            validate(row.getKey());
            if(row.getValue()<0)throw new IllegalArgumentException("negative stock");
        }
        sites.put(site,Map.copyOf(values));
    }
    int size(){return sites.size();}
    CompoundTag write(){
        if(sites.isEmpty())throw new IllegalArgumentException("no samples");
        var out=new CompoundTag();
        sites.forEach((name,values)->{
            var counter=new CompoundTag();
            values.forEach(counter::putLong);
            out.put(name,counter);
        });
        return out;
    }
    static StockBook read(CompoundTag tag){
        var book=new StockBook();
        if(tag.isEmpty() || tag.size()>WorkshopPair.MAX)throw new IllegalArgumentException("stock sites");
        for(var site:tag.getAllKeys()){
            var entry=tag.getCompound(site);
            if(entry.size()>MAX_FIELDS)throw new IllegalArgumentException("stock fields");
            var values=new TreeMap<String,Long>();
            for(var k:entry.getAllKeys()){
                if(!entry.contains(k,Tag.TAG_LONG))throw new IllegalArgumentException("stock value");
                values.put(k,entry.getLong(k));
            }
            book.capture(site,values);
        }
        return book;
    }
    boolean matches(StockBook other){return !sites.isEmpty() && sites.keySet().equals(other.sites.keySet());}
    List<Change> compare(StockBook now){
        if(!matches(now))throw new IllegalArgumentException("different selection");
        var result=new ArrayList<Change>();
        sites.forEach((site,old)->{
            var current=now.sites.get(site);
            var keys=new TreeSet<>(old.keySet());
            keys.addAll(current.keySet());
            for(var k:keys)if(!Objects.equals(old.get(k),current.get(k)))
                result.add(new Change(site,k,old.get(k),current.get(k)));
        });
        return result;
    }
}
