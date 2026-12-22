package dev.expedition.bridge.city;

import java.util.*;
import static dev.expedition.bridge.city.CityPressure.Point;

/** Bounded observation only. Operator keys never enter a report or an admission decision. */
final class CityWindows {
    static final int MAX=4;
    static final class Full extends IllegalStateException {}
    private final Map<UUID,CityTrace> traces=new LinkedHashMap<>();
    private long until=Long.MIN_VALUE;
    boolean active(long tick){return tick<until;}
    CityTrace get(UUID owner){return traces.get(owner);}
    boolean begin(UUID owner,long now,CityTrace trace){
        if(!traces.containsKey(owner)&&traces.size()>=MAX){
            var expired=traces.entrySet().stream().filter(e->!e.getValue().accepts(now,e.getValue().center)).findFirst();
            if(expired.isEmpty())return false;
            traces.remove(expired.get().getKey());
        }
        traces.put(owner,trace);until=now+CityTrace.DURATION;
        return true;
    }
    boolean watching(long tick,Point at){
        if(!active(tick))return false;
        for(var w:traces.values())if(w.accepts(tick,at))return true;
        return false;
    }
    // An ephemeral event token exists only for an actual overlap. Never use
    // an operator/entity id, or consume the world's spawn RNG for correlation.
    UUID overlap(long tick,Point at){
        if(!active(tick)||traces.size()<2)return null;
        boolean first=false;
        for(var w:traces.values())if(w.accepts(tick,at)){
            if(first)return UUID.randomUUID();
            first=true;
        }
        return null;
    }
    Collection<CityTrace> all(){return traces.values();}
}
