package dev.expedition.bridge.worldgen;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Per active overworld session. A preview depends on this generator's spread home,
 * not the farm or its local terrain. Never retain a chunk, pool, generator or level. */
final class VillagePreviews {
    static final int CAPACITY=64, PIECES=512;
    private final Map<Long,List<BoundingBox>> entries=new LinkedHashMap<>(CAPACITY,0.75f,true);
    private long hits,misses;
    record Stats(long hits,long misses,int entries){}
    synchronized Stats stats(){return new Stats(hits,misses,entries.size());}
    private static List<BoundingBox> copy(List<BoundingBox> boxes){
        return boxes.stream().map(b->new BoundingBox(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ())).toList();
    }
    List<BoundingBox> nearby(long home,Supplier<List<BoundingBox>> generate){
        List<BoundingBox> hit;
        synchronized(this){
            hit=entries.get(home);
            if(hit==null)misses++;
            else hits++;
        }
        if(hit!=null)return copy(hit);
        // Never hold a monitor during recursive template generation. Two workers
        // may independently miss on a home. Each sees a complete plan or an exception.
        var plan=generate.get();
        if(plan.size()<=PIECES){
            var snapshot=copy(plan);
            synchronized(this){
                entries.put(home,snapshot);
                if(entries.size()>CAPACITY)entries.remove(entries.keySet().iterator().next());
            }
        }
        return plan;
    }
}
