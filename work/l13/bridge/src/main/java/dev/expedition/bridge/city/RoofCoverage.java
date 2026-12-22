package dev.expedition.bridge.city;

import net.minecraft.nbt.*;
import java.util.*;
import java.util.function.LongConsumer;

/**
 * Overworld, server thread only. A bit says a LevelChunk notification was
 * processed after its roof handoff. It grants no permission to read the chunk.
 * Only neighbourhoods of pending ordinary proposals survive a save.
 */
public final class RoofCoverage {
    private static final String KEY="CityRoofCoverageV1";
    private static final int RECENT=64, WORDS=16;
    private final Runnable dirty;
    private final Map<Long,Integer> sources=new HashMap<>();
    private final Map<Long,Integer> refs=new HashMap<>();
    private final Map<Long,BitSet> pinned=new HashMap<>();
    private final LinkedHashMap<Long,BitSet> recent=new LinkedHashMap<>(RECENT,0.75f,true);

    public RoofCoverage(Runnable dirty){this.dirty=dirty;}
    private static long region(int x,int z){return RoofBook.pack(x>>5,z>>5);}
    private static int bit(int x,int z){return (x&31)|((z&31)<<5);}
    private static void regions(long chunk,int reach,LongConsumer action) {
        int x=(int)chunk,z=(int)(chunk>>32);
        for(int rx=(x-reach)>>5;rx<=((x+reach)>>5);rx++)
            for(int rz=(z-reach)>>5;rz<=((z+reach)>>5);rz++)action.accept(RoofBook.pack(rx,rz));
    }
    private void cache(long key,BitSet mask){
        recent.put(key,mask);
        if(recent.size()>RECENT)recent.remove(recent.keySet().iterator().next());
    }
    public void watch(long source,int distance) {
        if(distance<16||distance>256)throw new IllegalArgumentException("Invalid roof spacing");
        int reach=(distance+15)/16;
        var old=sources.putIfAbsent(source,reach);
        if(old!=null){
            if(old!=reach)throw new IllegalStateException("Roof spacing changed for a pinned save");
            return;
        }
        regions(source,reach,key->{
            if(refs.merge(key,1,Integer::sum)==1) {
                var seen=recent.remove(key);
                if(seen!=null){pinned.put(key,seen);dirty.run();}
            }
        });
    }
    public void finish(long source) {
        var reach=sources.remove(source);
        if(reach==null)return;
        regions(source,reach,key->{
            if(refs.merge(key,-1,Integer::sum)==0){
                refs.remove(key);
                var seen=pinned.remove(key);
                if(seen!=null){cache(key,seen);dirty.run();}
            }
        });
    }
    public void observe(long chunk) {
        int x=(int)chunk,z=(int)(chunk>>32);
        long key=region(x,z);
        boolean keep=refs.containsKey(key);
        var mask=keep?pinned.computeIfAbsent(key,k->new BitSet(1024)):recent.get(key);
        if(mask==null){mask=new BitSet(1024);cache(key,mask);}
        int bit=bit(x,z);
        if(!mask.get(bit)){
            mask.set(bit);
            if(keep)dirty.run();
        }
    }
    public boolean seen(int x,int z) {
        long key=region(x,z);
        var mask=pinned.get(key);
        if(mask==null)mask=recent.get(key);
        return mask!=null&&mask.get(bit(x,z));
    }
    public record Stats(int watchingChunks,int savedRegions,int recentRegions){}
    public Stats stats(){return new Stats(sources.size(),pinned.size(),recent.size());}
    public void write(CompoundTag tag) {
        if(pinned.isEmpty()){tag.remove(KEY);return;}
        var list=new ListTag();
        for(var e:pinned.entrySet()){
            long[] row=new long[1+WORDS],mask=e.getValue().toLongArray();
            row[0]=e.getKey();System.arraycopy(mask,0,row,1,mask.length);
            list.add(new LongArrayTag(row));
        }
        tag.put(KEY,list);
    }
    /** Restore owners from the authoritative pending list, never from mask contents. */
    public void read(CompoundTag tag,int distance,java.util.stream.LongStream pending) {
        if(!tag.contains(KEY))return;
        if(!(tag.get(KEY) instanceof ListTag list)||list.isEmpty()||list.getElementType()!=Tag.TAG_LONG_ARRAY)
            throw new IllegalArgumentException("Invalid roof coverage list");
        pending.forEach(source->watch(source,distance));
        for(var child:list){
            var row=((LongArrayTag)child).getAsLongArray();
            if(row.length!=1+WORDS||!refs.containsKey(row[0]))throw new IllegalArgumentException("Unowned roof evidence");
            var mask=BitSet.valueOf(Arrays.copyOfRange(row,1,row.length));
            if(mask.isEmpty()||pinned.putIfAbsent(row[0],mask)!=null)throw new IllegalArgumentException("Invalid roof evidence");
        }
    }
}
