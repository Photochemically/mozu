package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import net.minecraft.core.BlockPos;
import static org.junit.jupiter.api.Assertions.*;

class FieldPositionsTest {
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
