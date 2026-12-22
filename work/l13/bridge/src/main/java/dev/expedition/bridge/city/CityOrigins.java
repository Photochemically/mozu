package dev.expedition.bridge.city;

import java.util.IdentityHashMap;

/** One fresh ticket per object; never infer a new spawn from persisted Forge NBT.
 * A reused natural candidate may be tested multiple times in one spawn pack. */
final class CityOrigins<T> {
    private record Tag(long tick,String type) {}
    private final IdentityHashMap<T,Tag> tags=new IdentityHashMap<>();
    void mark(long tick,T mob,String type,boolean denied){
        if(denied)tags.remove(mob);
        else tags.put(mob,new Tag(tick,type));
    }
    String take(long tick,T mob,boolean disk){
        var tag=tags.remove(mob);
        return !disk&&tag!=null&&tick==tag.tick?tag.type:null;
    }
    void clear(){tags.clear();}
}
