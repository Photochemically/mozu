package dev.expedition.exchange;

import java.util.*;
import java.util.function.Function;

/** Two explicit requests. An offer is bound to the online peer session, not a reusable name. */
final class WorkshopPair {
    static final int MAX=8, TIMEOUT=1200;
    private Object peer;
    private int left;
    void invite(Object other){
        peer=Objects.requireNonNull(other);
        left=TIMEOUT;
    }
    void reset(){peer=null;left=0;}
    void step(){if(left>0 && --left==0)reset();}
    boolean accepts(Object other){return left>0 && peer==other;}
    int left(){return left;}

    // Empty result means an invalid union. Never truncate or replace a selection on failure.
    static <T> List<T> combine(List<T> first,List<T> second,Function<T,Object> key){
        var seen=new IdentityHashMap<Object,Boolean>();
        List<T> merged=new ArrayList<>();
        for(var group:List.of(first,second))for(T item:group){
            if(seen.put(key.apply(item),Boolean.TRUE)==null)merged.add(item);
            if(merged.size()>MAX)return List.of();
        }
        return List.copyOf(merged);
    }
}
