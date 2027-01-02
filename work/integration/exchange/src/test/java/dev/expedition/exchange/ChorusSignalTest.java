package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import static dev.expedition.exchange.ChorusSignal.*;
import static dev.expedition.exchange.ChorusSignal.Cell.*;
import static org.junit.jupiter.api.Assertions.*;

class ChorusSignalTest {
    static BlockPos sightAt(BlockPos start,int h,int distance,Cell floor,boolean wall){
        var eye=Vec3.atCenterOf(start.above(h));
        return sight(eye,new Vec3(0,0,1),p->{
            if(p.getZ()==start.getZ()+1 && wall)return OTHER;
            if(p.getZ()!=start.getZ()+distance)return CLEAR;
            return p.getY()>=start.getY()?STEM:floor;
        });
    }
    @Test void onlyAVisibleRootedOuterStemWithinReachAnswers(){
        for(int x:new int[]{-1541,2001}){
            var origin=new BlockPos(x,77,-4);
            for(int h=0;h<=4;h++)assertEquals(origin.south(6),sightAt(origin,h,6,STONE,false));
            assertNull(sightAt(origin,5,3,STONE,false));
            assertNull(sightAt(origin,1,7,STONE,false));
            assertNull(sightAt(origin,0,5,STONE,true));
            assertNull(sightAt(origin,0,3,CLEAR,false));
            assertNull(sightAt(origin,2,2,OTHER,false));
        }
        assertNull(sightAt(new BlockPos(3,67,3),1,4,STONE,false));
        assertNull(sight(Vec3.ZERO,Vec3.ZERO,p->fail("empty ray")));
    }
    @Test void unloadedCellStopsTheRayWithoutReadingThroughIt(){
        var seen=new ArrayList<BlockPos>();
        assertNull(sight(new Vec3(-2048.5,67.5,1.5),new Vec3(1,0,0),p->{
            seen.add(p.immutable());return p.getX()<-2048?CLEAR:OTHER;
        }));
        assertFalse(seen.isEmpty());assertTrue(seen.stream().allMatch(b->b.getX()<=-2048));
    }
    @Test void ringCursorIsBoundedResumableAndNeverDuplicatesAChunk(){
        for(int view:new int[]{-1,0,1,3,5,8,18}){
            int r=Math.max(0,Math.min(view,8));
            var sweep=new Sweep(new BlockPos(-1547,81,-67),view);
            var found=new LinkedHashSet<Offset>();
            boolean done=false;int beats=0;
            while(!done){
                int n=found.size();
                done=sweep.advance(d->assertTrue(found.add(d)));
                assertTrue(found.size()>n && found.size()-n<=25);
                assertTrue(++beats<=12);
            }
            assertTrue(sweep.advance(d->fail("rescan")));
            assertEquals((2*r+1)*(2*r+1),found.size());
            int last=0;
            for(var d:found){
                int current=Math.max(Math.abs(d.x()),Math.abs(d.z()));
                assertTrue(current>=last && current<=r);last=current;
            }
        }
    }
    @Test void nearestSignalPerKindAndDistanceMeasuredFromListener(){
        var pos=new BlockPos(2000,72,-2000);
        var sweep=new Sweep(pos,8);
        sweep.hear(pos.west(50),true,p->true);
        sweep.hear(pos.south(45),false,p->true);
        sweep.hear(pos.east(30),false,p->true);
        sweep.hear(pos.north(6),true,p->true);
        sweep.hear(pos.south(5),true,p->false);
        var line=sweep.report(pos.getX()+1,pos.getZ());
        assertTrue(line.contains("末地城在东方约 29 格"),line);
        assertTrue(line.contains("折跃门在北方约 6 格"),line);
        assertTrue(line.contains("虚空"));
    }
    @Test void brokenGateAndUnloadedCityAreDroppedBeforeReporting(){
        var pos=new BlockPos(1530,70,261);
        var sweep=new Sweep(pos,7);
        assertTrue(sweep.hear(pos.east(3),true,p->true));
        assertTrue(sweep.hear(pos.west(12),false,p->true));
        assertFalse(sweep.hear(pos.south(15),false,p->true));
        sweep.prune(p->false,p->true);
        assertFalse(sweep.report(1530,261).contains("折跃门"));
        assertTrue(sweep.report(1530,261).contains("末地城"));
        sweep.prune(p->true,p->false);
        assertTrue(sweep.report(1530,261).contains("没听到回应"));
    }
    @Test void neverGiveDirectionsToMainIslandOrFarSideOfTheWorldBorder(){
        var pos=new BlockPos(1040,72,0);
        var sweep=new Sweep(pos,8);
        sweep.hear(pos.west(25),false,p->true);
        sweep.hear(pos.north(129),true,p->true);
        sweep.hear(pos.east(43),false,p->false);
        assertTrue(sweep.report(1040,0).contains("没听到回应"));
        sweep.hear(pos.north(128),true,p->true);
        assertTrue(sweep.report(1040,0).contains("折跃门"));
        assertFalse(sweep.report(1040,0).contains("末地城"));
    }
}
