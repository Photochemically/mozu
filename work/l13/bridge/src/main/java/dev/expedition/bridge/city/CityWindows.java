package dev.expedition.bridge.city;

import java.util.*;
import static dev.expedition.bridge.city.CityPressure.Point;

/** Bounded observation only. Operator keys never enter a report or an admission decision. */
final class CityWindows {
    static final int MAX=4;
    static final class Full extends IllegalStateException {}
    private final Map<UUID,CityTrace> traces=new LinkedHashMap<>();
    CityTrace get(UUID owner){return traces.get(owner);}
    boolean begin(UUID owner,long now,CityTrace trace){
        if(!traces.containsKey(owner)&&traces.size()>=MAX){
            var expired=traces.entrySet().stream().filter(e->!e.getValue().accepts(now,e.getValue().center)).findFirst();
            if(expired.isEmpty())return false;
            traces.remove(expired.get().getKey());
        }
        traces.put(owner,trace);
        return true;
    }
    boolean watching(long tick,Point at){
        for(var w:traces.values())if(w.accepts(tick,at))return true;
        return false;
    }
    Collection<CityTrace> all(){return traces.values();}
}
