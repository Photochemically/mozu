package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.IslandCursor.Chunk;
import java.util.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BuildWindowsTest {
    private static class Source implements TerrainChunkWindow.Access {
        final Set<Chunk> held = new LinkedHashSet<>();
        final Set<Chunk> cold = new HashSet<>(), refused = new HashSet<>();
        int max;
        public void request(Chunk chunk) { held.add(chunk); max=Math.max(max,held.size()); }
        public boolean loaded(Chunk chunk) { return held.contains(chunk) && !cold.contains(chunk); }
        public void release(Chunk chunk) {
            if(refused.contains(chunk)) throw new IllegalStateException("refused");
            assertTrue(held.remove(chunk),"duplicate release "+chunk);
        }
    }

    @Test void coldIndexAnchorsBlockOnlyUntilReadyAndNeverDuplicateRollingTickets() {
        var src=new Source();
        var grid=new StructureIndexGrid(-19,-16,15,0);
        var registered=new HashSet<StructureIndexGrid.Anchor>();
        int tick=0, placed=0;
        try(var window=new TerrainChunkWindow(grid,src)){
            for(int z=grid.minZ();z<=grid.maxZ();z++)for(int x=grid.minX();x<=grid.maxX();x++){
                var target=new Chunk(x,z);
                var key=grid.anchorFor(x,z);
                var anchor=registered.add(key)?new Chunk(key.x(),key.z()):null;
                if(anchor!=null){
                    src.cold.add(anchor);
                    assertFalse(window.ready(target,anchor,tick++));
                    assertFalse(window.canBatch());
                    assertTrue(src.held.containsAll(List.of(target,anchor)));
                    src.cold.clear();
                }
                assertTrue(window.ready(target,anchor,tick++));
                assertTrue(src.loaded(target));
                placed++;
            }
            assertEquals(35*17,placed);
            assertEquals(6,window.waitTicks());
            assertEquals(4,src.max);
        }
        assertTrue(src.held.isEmpty());
    }

    @Test void waterRequestsOnlyWetChunksAndNeverConsumesCellsOnAColdPoll() {
        var src=new Source();
        var plan=new IslandPlan(new BlockBounds(-16,4,15,31,38,22),20,8,6,5,IslandPlan.Surface.WATER,6);
        var writer=new IslandCursor(plan,true);
        int tick=0,cells=0;
        var visited=new HashSet<Chunk>();
        try(var window=new TerrainChunkWindow(plan,src,true)){
            while(writer.hasNext()){
                var next=writer.peekChunk();
                assertTrue(visited.add(next));
                src.cold.add(next);
                assertFalse(window.ready(next,tick++));
                assertEquals(next,writer.peekChunk());
                src.cold.clear();
                assertTrue(window.ready(next,tick++));
                while(writer.hasNext()&&writer.peekChunk().equals(next)){
                    var cell=writer.next();
                    assertTrue(plan.inBasin(cell.x(),cell.z()));
                    cells++;
                }
            }
            assertEquals(50*10*6,cells);
            assertEquals(visited.size(),window.requests());
            assertEquals(visited.size(),window.waitTicks());
            assertEquals(3,src.max);
        }
        assertTrue(src.held.isEmpty());
    }

    @Test void timeoutOnPlacementDoesNotDisableIndexLookaheadOrRewind() {
        var src=new Source();
        var grid=new StructureIndexGrid(-1,1,9,1);
        try(var place=new TerrainChunkWindow(grid,src);var index=new TerrainChunkWindow(grid,src)){
            var first=new Chunk(-1,1);
            assertTrue(place.ready(first,0));
            var next=new Chunk(0,1);
            src.cold.add(next);
            for(int t=1;t<=40;t++)assertFalse(place.ready(next,t));
            assertTrue(place.ready(next,41));
            assertTrue(place.fallback());
            assertEquals(3,src.held.size());
            assertFalse(place.canBatch());
            place.close(); // release before switching to the index pass
            assertTrue(index.ready(first,42));
            assertFalse(index.fallback());
            assertEquals(3,src.held.size());
        }
        assertTrue(src.held.isEmpty());
    }

    @Test void partialReleaseDrainsOtherChunksThenRetriesOnlyFailures() {
        var src=new Source();
        var window=new TerrainChunkWindow(new StructureIndexGrid(-4,2,-2,2),src);
        assertTrue(window.ready(new Chunk(-4,2),0));
        src.refused.addAll(List.of(new Chunk(-4,2),new Chunk(-3,2)));
        assertEquals(1,assertThrows(IllegalStateException.class,window::close).getSuppressed().length);
        assertEquals(src.refused,src.held);
        src.refused.clear();
        window.close();
        window.close();
        assertTrue(src.held.isEmpty());
    }

    @Test void fieldFailureAlsoReleasesUnaffectedChunksAndNoPartialRequestIsLost() {
        var src=new Source(){
            @Override public void request(Chunk c){
                super.request(c);
                if(held.size()==3)throw new IllegalStateException("partial request");
            }
        };
        var window=new FieldWindow(src);
        var group=List.of(new Chunk(1,2),new Chunk(2,2),new Chunk(3,2));
        assertThrows(IllegalStateException.class,()->window.ready(group,0));
        src.refused.add(group.get(1));
        assertThrows(IllegalStateException.class,window::close);
        assertEquals(src.refused,src.held);
        src.refused.clear();
        window.close();
        assertTrue(src.held.isEmpty());
    }
}
