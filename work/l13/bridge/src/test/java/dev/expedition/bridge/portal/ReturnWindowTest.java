package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.ReturnWindow.Tile;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import net.minecraft.core.*;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReturnWindowTest {
    private static final ReturnArea REGION=new ReturnArea(-32,-32,15,15);

    @Test void negativeNetherEdgeRecheckedOnLoadedSide() {
        var cold=new Tile(-2,-1);
        var loaded=new HashSet<Tile>();
        var window=new ReturnWindow<String>(1,t->!cold.equals(t)||loaded.contains(t),
                (x,z)->x==-16&&z==-6,(x,z)->Optional.of(x+","+z));
        assertEquals("-16,-6",window.search(REGION,2,8,loaded::add).orElseThrow());
        assertEquals(Set.of(cold),loaded);
    }

    @Test void endGatewayDependsOnAChunkOutsideTheWholeRegion() {
        var cold=new Tile(2,-1);
        var loaded=new HashSet<Tile>();
        var window=new ReturnWindow<Integer>(5,t->!cold.equals(t)||loaded.contains(t),
                (x,z)->x==27&&z==-8,(x,z)->Optional.of(x));
        assertEquals(27,window.search(REGION,73,0,loaded::add).orElseThrow());
        assertEquals(Set.of(cold),loaded);
    }

    @Test void coldCornerConsumesOnlyOneChunkPerAttemptAndWillNotAssumeAvailability() {
        var loaded=new HashSet<>(Set.of(new Tile(-1,-1)));
        var probes=new AtomicInteger();
        var window=new ReturnWindow<Integer>(5,loaded::contains,(x,z)->x==-1&&z==-1,
                (x,z)->Optional.of(probes.incrementAndGet()));
        assertTrue(window.search(REGION,3,1,t->{}).isEmpty());
        for(int i=0;i<3;i++){
            assertEquals(i==2,window.search(REGION,3,1,loaded::add).isPresent());
            assertEquals(2+i,loaded.size());
        }
        assertEquals(1,probes.get());
    }

    @Test void completelyLoadedPreservesOrderAndCachesChunkReads() {
        var expected=new ArrayList<String>();
        var actual=new ArrayList<String>();
        var reads=new HashSet<Tile>();
        for(var area:List.of(REGION,REGION.expanded()))
            area.search(9,area==REGION?null:REGION,(x,z)->{expected.add(x+","+z);return Optional.empty();});
        var window=new ReturnWindow<String>(5,t->{assertTrue(reads.add(t));return true;},
                (x,z)->true,(x,z)->{actual.add(x+","+z);return Optional.empty();});
        assertTrue(window.search(REGION,9,3,t->fail()).isEmpty());
        assertEquals(expected,actual);assertEquals(49,reads.size());
    }

    @Test void oneMissingDependencyPreferredToThreeAndOuterRingStillSearched() {
        var loaded=new HashSet<>(Set.of(new Tile(-1,-1),new Tile(1,1)));
        BiPredicate<Integer,Integer> inside=(x,z)->(x==-1&&z==-1)||(x==-16&&z==-8)||(x==22&&z==22);
        var window=new ReturnWindow<Integer>(5,loaded::contains,inside,
                (x,z)->x==22?Optional.of(z):Optional.empty());
        assertEquals(22,window.search(REGION,75,-1,loaded::add).orElseThrow());
        assertEquals(3,loaded.size());assertTrue(loaded.contains(new Tile(-2,-1)));
    }

    @Test void exactCorridorCannotBeReplacedByAnotherClearDirection() {
        var door=new BlockPos(3,61,4);var feet=door.west(2);
        assertTrue(EntryApproach.stillClear(door,feet,p->true));
        for(int i=1;i<=3;i++){
            var obstruction=door.west(i);
            assertFalse(EntryApproach.stillClear(door,feet,p->!p.equals(obstruction)));
        }
        for(var other:List.of(door,door.east(3),feet.above(),feet.north()))
            assertFalse(EntryApproach.stillClear(door,other,p->true));
    }

    @Test void wholeStandingBoxMustFitEvenAtNegativeEdge() {
        var room=new BlockBounds(-5,18,-3,-3,21,0);
        var box=new AABB(-5,20,-3,-2,22,1);
        assertTrue(SafeLanding.contained(box,room));
        assertTrue(SafeLanding.contained(box,null));
        for(var d:Direction.values())assertFalse(SafeLanding.contained(box.move(
                d.getStepX()*.01,d.getStepY()>0?.01:d.getStepY()*3,d.getStepZ()*.01),room));
    }
}
