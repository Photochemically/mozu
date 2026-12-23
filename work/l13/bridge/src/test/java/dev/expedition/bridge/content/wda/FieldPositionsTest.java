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
}
