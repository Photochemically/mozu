package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import net.minecraft.core.BlockPos;
import static org.junit.jupiter.api.Assertions.*;

class FieldPositionsTest {
    @Test void noAsylumEscapeOrFallbackWhenEveryRoomIsBlocked(){
        var b=new dev.expedition.bridge.domain.BlockBounds(0,0,0,12,7,12);
        var room=new dev.expedition.bridge.domain.InteriorRoom(b,
                List.of(new dev.expedition.bridge.domain.BoardingRouteSearch.Cell(5,1,0)));
        var asylum=new PlagueLayout(List.of(room.move(0,0,-13),room),List.of());
        var start=new BlockPos(5,1,5);
        var survey=new FieldPositions(List.of(new LargeEncounterSites.Sector(List.of(start))),List.of(),32,asylum);
        while(!survey.step(System.nanoTime(),1,p->true)){}
        for(var group:survey.sectors())for(var p:group.feet()){
            assertTrue(LargeEncounterSites.roomSpace(room,p));
            assertTrue(p.getZ()>2||Math.abs(p.getX()-5)>2);
        }
        var empty=new FieldPositions(List.of(),List.of(start),32,asylum);
        assertTrue(empty.step(System.nanoTime(),1,p->fail("No approved room")));
        assertTrue(empty.sectors().isEmpty());
    }
    @Test void blockedWingsLendCapacityButDoNotLoseTheProbeBound(){
        var seeds=new ArrayList<LargeEncounterSites.Sector>();
        for(int i=0;i<12;i++)seeds.add(new LargeEncounterSites.Sector(List.of(new BlockPos(i*40,1,1))));
        var survey=new FieldPositions(seeds,List.of(),32);
        while(!survey.step(System.nanoTime(),Long.MAX_VALUE,p->p.getX()<65)){}
        assertTrue(survey.surveyed().stream().mapToInt(List::size).sum()>=32);
        assertTrue(survey.surveyed().stream().skip(2).allMatch(List::isEmpty));
        assertTrue(survey.probes()<=4096);
    }
    @Test void cannotCrossWallsOrChangeFloors(){
        var search=new FieldPositions(List.of(),List.of(new BlockPos(0,20,0)),18);
        while(!search.step(System.nanoTime(),Long.MAX_VALUE,p->p.getX()!=3)){}
        var feet=search.sectors().stream().flatMap(s->s.feet().stream()).toList();
        assertFalse(feet.isEmpty());
        assertTrue(feet.stream().allMatch(p->p.getX()<3 && p.getY()==20));
        for(var a:feet)for(var b:feet)if(a!=b)assertTrue(a.distSqr(b)>=9);
    }
    @Test void enoughRealSectorsForSixElitesAndOneBoss(){
        var groups=new ArrayList<LargeEncounterSites.Sector>();
        for(int i=0;i<4;i++)groups.add(new LargeEncounterSites.Sector(List.of(new BlockPos(i*60,20,1))));
        var search=new FieldPositions(groups,List.of(),60);
        int steps=0;
        while(!search.step(System.nanoTime(),Long.MAX_VALUE,p->true))assertTrue(++steps<100);
        var ranks=dev.expedition.bridge.domain.FieldGarrison.GIANT_V.ranks();
        assertEquals(60,LargeEncounterSites.place(search.sectors(),ranks,(i,p)->true).size());
        assertTrue(steps>1);
        var blocked=new FieldPositions(groups,List.of(),60);
        assertTrue(blocked.step(System.nanoTime(),Long.MAX_VALUE,p->false));
        assertTrue(blocked.sectors().isEmpty());
    }

    @Test void settleOnlyThroughAirAndStopAtFirstSurface(){
        var root=new BlockPos(5,47,8);
        for(int gap=0;gap<=3;gap++){
            int floor=46-gap;
            assertEquals(root.below(Math.min(gap,2)),FieldPositions.settle(root,p->p.getY()>floor));
        }
        assertEquals(root,FieldPositions.settle(root,p->p.getY()!=46));
        var hole=new FieldPositions(List.of(),List.of(root),8);
        while(!hole.step(System.nanoTime(),1,p->p.getY()==44,p->true)){}
        assertTrue(hole.sectors().isEmpty());
    }
    @Test void campAndAbbeyTemplatesFallBeforeFloodingButNeverHopBetweenFloors(){
        for(int y:List.of(47,50,63)){
            var root=new BlockPos(-8,y,12);
            var survey=new FieldPositions(List.of(),List.of(root,root),10);
            while(!survey.step(System.nanoTime(),1,p->p.getY()==y-2 && p.getX()<-5,
                    p->p.getY()>y-3)){}
            var feet=survey.sectors().stream().flatMap(s->s.feet().stream()).toList();
            assertTrue(feet.size()>=10);
            assertEquals(root.below(2),feet.get(0));
            assertTrue(feet.stream().allMatch(p->p.getY()==y-2 && p.getX()<-5));
            assertTrue(survey.probes()<=4096);
        }
    }
    @Test void explicitAnchorsAndHorizontalExpansionNeverProbeForLowerFloors(){
        var root=new BlockPos(0,47,0);
        var fixed=new FieldPositions(List.of(new LargeEncounterSites.Sector(List.of(root))),List.of(root),8);
        while(!fixed.step(System.nanoTime(),1,p->false,p->fail("fixed anchors are exact"))){}
        assertTrue(fixed.sectors().isEmpty());
        var villagers=new FieldPositions(List.of(),List.of(root),6);
        while(!villagers.step(System.nanoTime(),1,p->p.getX()<2,p->{
            assertTrue(Math.abs(p.getX())+Math.abs(p.getZ())<=1);
            return false;
        })){}
        assertFalse(villagers.sectors().isEmpty());
    }

    @Test void narrowAislesReachOpenRoomsButNeverSupplyFeetOrCrossVoids(){
        var seed=new BlockPos(1,20,0);
        var survey=new FieldPositions(List.of(),List.of(seed),8);
        while(!survey.step(System.nanoTime(),1,p->p.getX()>=5&&p.getX()!=10&&Math.abs(p.getZ())<=4,
                p->false,p->p.getZ()==0&&p.getX()>=0&&p.getX()<5)){}
        var feet=survey.sectors().stream().flatMap(s->s.feet().stream()).toList();
        assertTrue(feet.size()>=6);
        assertEquals(5,survey.passages());
        assertEquals(45,survey.clearCells());
        assertTrue(feet.stream().allMatch(p->p.getX()>=5&&p.getX()<10&&p.getY()==20));
        var fixed=new FieldPositions(List.of(new LargeEncounterSites.Sector(List.of(seed))),List.of(seed),6);
        assertTrue(fixed.step(System.nanoTime(),Long.MAX_VALUE,p->false,p->false,p->fail("authored sector")));
        assertEquals(0,fixed.passages());
    }
    @Test void repackTightResidentRoomsWithoutCrossingAnotherWing(){
        var seed=BlockPos.ZERO;
        var survey=new FieldPositions(List.of(),List.of(seed),4);
        while(!survey.step(System.nanoTime(),Long.MAX_VALUE,
                p->Math.abs(p.getX())<=2&&Math.abs(p.getZ())<=2)){}
        assertEquals(4,survey.sectors().get(0).feet().size());
        assertEquals(25,survey.clearCells());
    }
    @Test void firstPairReachesDistantWingAndIgnoresEntityOrdering(){
        var left=BlockPos.ZERO;
        var right=left.east(22);
        var middle=left.east(6);
        for(var seeds:List.of(List.of(left,middle,right),List.of(right,middle,left))){
            var survey=new FieldPositions(List.of(),seeds,2);
            while(!survey.step(System.nanoTime(),Long.MAX_VALUE,seeds::contains)){}
            var chosen=new ArrayList<BlockPos>();
            LargeEncounterSites.place(survey.sectors(),List.of("guard","guard"),(slot,p)->chosen.add(p));
            assertEquals(List.of(left,right),chosen);
        }
    }

    @Test void pubChecksRoomsBeforeYardAndKeepsExistingThreats(){
        var seat=new BlockPos(0,68,0);
        var bed=seat.east(6);
        var survey=new FieldPositions(List.of(),List.of(seat),3);
        survey.pubReserve(List.of(bed),62,2,p->fail("existing guards and one indoor site suffice"));
        while(!survey.step(System.nanoTime(),1,p->p.equals(bed.east()))){}
        assertEquals(1,survey.reserveStage());
        assertEquals(0,survey.yardSites());
        assertEquals(List.of(bed.east()),survey.sectors().get(0).feet());
    }
    @Test void pubLawnIsExactAndNeverBorrowsBasementOrUnsafePositions(){
        var seat=new BlockPos(0,68,0);
        var survey=new FieldPositions(List.of(),List.of(seat,seat.below(20)),12);
        var lawn=Set.of(new BlockPos(3,62,0),new BlockPos(-7,62,0));
        while(!survey.step(System.nanoTime(),1,p->p.getY()<=62&&p.getY()>=59&&p.getX()!=-7,
                p->true,p->false)){}
        assertEquals(0,survey.reserveStage());
        var pub=new FieldPositions(List.of(),List.of(seat,seat.below(20)),12);
        pub.pubReserve(List.of(),62,0,lawn::contains);
        while(!pub.step(System.nanoTime(),1,p->p.getY()<=62&&p.getY()>=59&&p.getX()!=-7,
                p->true,p->false)){}
        assertEquals(2,pub.reserveStage());
        assertEquals(1,pub.yardSites());
        assertEquals(List.of(new BlockPos(3,62,0)),pub.sectors().get(0).feet());
        var basement=new FieldPositions(List.of(),List.of(seat.below(20)),12);
        basement.pubReserve(List.of(seat),62,0,p->fail("no above-ground resident"));
        assertTrue(basement.step(System.nanoTime(),Long.MAX_VALUE,p->false));
        assertEquals(0,basement.reserveStage());
    }

    @Test void pubWallSignPermitsAccessToFloorButNeverADeploymentCell(){
        var seat=new BlockPos(1,69,2);
        var sign=seat.east().below();
        var aisle=sign.north();
        var test=new FieldPositions(List.of(),List.of(seat),2);
        while(!test.step(System.nanoTime(),1,p->p.equals(aisle),sign::equals,sign::equals)){}
        assertEquals(1,test.passages());
        assertEquals(List.of(aisle),test.sectors().get(0).feet());
        var water=new FieldPositions(List.of(),List.of(seat),2);
        while(!water.step(System.nanoTime(),1,p->p.equals(aisle),p->false,sign::equals)){}
        assertTrue(water.sectors().isEmpty());
    }
}
