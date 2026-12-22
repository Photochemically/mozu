package dev.expedition.bridge.city;

import java.util.IdentityHashMap;

/** One fresh ticket per object; never infer a new spawn from persisted Forge NBT.
 * A reused natural candidate may be tested multiple times in one spawn pack. */
final class CityOrigins<T> {
    record Tag(long tick,String type,CityPressure.Point cage) {}
    private final IdentityHashMap<T,Tag> tags=new IdentityHashMap<>();
    void mark(long tick,T mob,String type,boolean denied){
        mark(tick,mob,type,denied,null);
    }
    void mark(long tick,T mob,String type,boolean denied,CityPressure.Point cage){
        if(denied){tags.remove(mob);return;}
        if(!"SPAWNER".equals(type))cage=null;
        tags.put(mob,new Tag(tick,type,cage));
    }
    Tag consume(long tick,T mob,boolean disk){
        var tag=tags.remove(mob);
        return !disk&&tag!=null&&tick==tag.tick?tag:null;
    }
    String take(long tick,T mob,boolean disk){
        var tag=consume(tick,mob,disk);
        return tag==null?null:tag.type;
    }
    void clear(){tags.clear();}
}
