package dev.expedition.bridge.city;

import dev.expedition.bridge.worldgen.EntranceRetries;
import java.util.*;
import java.util.function.*;

/** Ordinary proposals only. Check proximity to an actual roof before consuming
 * the ordinary slot. Wake on the first missing neighbour rather than rescanning
 * every nearby proposal on every load. Observed chunks need not be resident
 * together. Pending roof reservations still take precedence over history. */
public final class RoofPriority {
    public enum Result { CLEAR, WAIT, RESERVED }
    private final EntranceRetries retries=new EntranceRetries();
    public EntranceRetries retries(){return retries;}
    private final Map<Long,Set<Long>> onLoad=new HashMap<>();
    private final Map<Long,Set<Long>> bySource=new HashMap<>();
    public Result check(int x,int z,int distance,RoofBook book,BiPredicate<Integer,Integer> observed) {
        if(distance<16||distance>256)throw new IllegalArgumentException("Invalid spacing");
        int cx=x>>4,cz=z>>4,reach=(distance+15)/16;
        for(int dx=-reach;dx<=reach;dx++)for(int dz=-reach;dz<=reach;dz++) {
            int nx=cx+dx,nz=cz+dz;
            if(!RoofSite.conflicts(x,z,distance,nx,nz))continue;
            long key=RoofBook.pack(nx,nz);
            if(book.get(key)!=null)return Result.RESERVED;
            if(!observed.test(nx,nz)){
                long source=RoofBook.pack(cx,cz);
                onLoad.computeIfAbsent(key,k->new HashSet<>()).add(source);
                bySource.computeIfAbsent(source,k->new HashSet<>()).add(key);
                return Result.WAIT;
            }
        }
        return Result.CLEAR;
    }
    public void loaded(long key,LongConsumer revisit) {
        retries.cancel(key);
        var sources=onLoad.remove(key);
        if(sources!=null)for(long source:sources) {
            var keys=bySource.get(source);keys.remove(key);
            if(keys.isEmpty())bySource.remove(source);
            revisit.accept(source);
        }
    }
    public void forget(long source) {
        var keys=bySource.remove(source);
        if(keys==null)return;
        for(long key:keys){
            var sources=onLoad.get(key);sources.remove(source);
            if(sources.isEmpty())onLoad.remove(key);
        }
    }
}
