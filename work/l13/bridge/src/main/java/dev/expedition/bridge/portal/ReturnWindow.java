package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.ReturnArea;
import java.util.*;
import java.util.function.*;

/** One synchronous return attempt. A column may depend on a cold chunk outside the search area. */
final class ReturnWindow<T> {
    record Tile(int x,int z) {}
    private final int margin;
    private final Predicate<Tile> loaded;
    private final BiPredicate<Integer,Integer> inside;
    private final BiFunction<Integer,Integer,Optional<T>> probe;
    private final Map<Tile,Boolean> ready=new HashMap<>();
    private final Set<Tile> missing=new LinkedHashSet<>(),single=new LinkedHashSet<>();

    ReturnWindow(int margin, Predicate<Tile> loaded, BiPredicate<Integer,Integer> inside,
                 BiFunction<Integer,Integer,Optional<T>> probe) {
        if(margin<1 || margin>16)throw new IllegalArgumentException("Invalid return clearance");
        this.margin=margin;
        this.loaded=loaded;
        this.inside=inside;
        this.probe=probe;
    }

    Optional<T> search(ReturnArea primary,long seed,long rotation,Consumer<Tile> restore) {
        ready.clear();missing.clear();single.clear();
        var hit=primary.search(seed,null,this::column);
        if(hit.isPresent())return hit;
        var outer=primary.expanded();
        boolean deferred=missing.isEmpty();
        if(!deferred) {
            hit=retry(primary,null,seed,rotation,restore);
            if(hit.isPresent())return hit;
        }
        hit=outer.search(seed,primary,this::column);
        if(hit.isPresent() || !deferred || missing.isEmpty())return hit;
        return retry(outer,primary,seed,rotation,restore);
    }

    private Optional<T> column(int x,int z) {
        if(!inside.test(x,z))return Optional.empty();
        Tile cold=null;
        int count=0;
        for(int cx=(x-margin)>>4;cx<=(x+margin)>>4;cx++)
            for(int cz=(z-margin)>>4;cz<=(z+margin)>>4;cz++){
                var tile=new Tile(cx,cz);
                if(!ready.computeIfAbsent(tile,loaded::test)){
                    cold=tile;count++;missing.add(tile);
                }
            }
        if(count==1)single.add(cold);
        return count==0?probe.apply(x,z):Optional.empty();
    }

    private Optional<T> retry(ReturnArea area,ReturnArea skip,long seed,long rotation,Consumer<Tile> restore) {
        // Prefer a single missing dependency. Revisit its whole overlap, including the loaded side.
        var candidates=single.isEmpty()?missing:single;
        var cold=candidates.stream().skip(Math.floorMod(rotation,candidates.size())).findFirst().orElseThrow();
        restore.accept(cold);
        ready.clear();
        int left=cold.x()*16,top=cold.z()*16;
        return area.search(seed,skip,(x,z)->x+margin>=left && x-margin<=left+15
                && z+margin>=top && z-margin<=top+15?column(x,z):Optional.empty());
    }
}
