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
    // A cursor only saves work on intermediate WAITs. Before a definitive
    // result the skipped prefix is checked again, including pending roofs.
    // A different candidate in the same chunk can evict this hint safely.
    private record Cursor(int x,int z,int distance,int offset,long additions){}
    private final Map<Long,Cursor> progress=new LinkedHashMap<>(){
        @Override protected boolean removeEldestEntry(Map.Entry<Long,Cursor> eldest){return size()>1024;}
    };
    int cursors(){return progress.size();}
    public Result check(int x,int z,int distance,RoofBook book,BiPredicate<Integer,Integer> observed) {
        if(distance<16||distance>256)throw new IllegalArgumentException("Invalid spacing");
        int cx=x>>4,cz=z>>4,reach=(distance+15)/16;
        int side=reach*2+1;
        long source=RoofBook.pack(cx,cz);
        var hint=progress.remove(source);
        int start=hint!=null && hint.x==x && hint.z==z && hint.distance==distance
                && hint.additions==book.additions()?hint.offset:0;
        var later=scan(x,z,distance,book,observed,reach,side,start,side*side,source);
        if(start==0||later==Result.WAIT)return later;
        var earlier=scan(x,z,distance,book,observed,reach,side,0,start,source);
        return earlier==Result.CLEAR?later:earlier;
    }
    private Result scan(int x,int z,int distance,RoofBook book,BiPredicate<Integer,Integer> observed,
                        int reach,int side,int start,int end,long source){
        for(int i=start;i<end;i++){
            int nx=(x>>4)+i/side-reach,nz=(z>>4)+i%side-reach;
            if(!RoofSite.conflicts(x,z,distance,nx,nz))continue;
            long key=RoofBook.pack(nx,nz);
            if(book.get(key)!=null)return Result.RESERVED;
            if(!observed.test(nx,nz)){
                progress.put(source,new Cursor(x,z,distance,i,book.additions()));
                await(source,key);
                return Result.WAIT;
            }
        }
        return Result.CLEAR;
    }
    /** Also wake a deferred village reference when its actual start chunk becomes resident. */
    public void await(long source,long key){
        onLoad.computeIfAbsent(key,k->new HashSet<>()).add(source);
        bySource.computeIfAbsent(source,k->new HashSet<>()).add(key);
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
        progress.remove(source);
        detach(source);
    }
    /** Remove stale wake-up subscriptions, keep the last offset while resident. */
    public void detach(long source) {
        var keys=bySource.remove(source);
        if(keys==null)return;
        for(long key:keys){
            var sources=onLoad.get(key);sources.remove(source);
            if(sources.isEmpty())onLoad.remove(key);
        }
    }
}
