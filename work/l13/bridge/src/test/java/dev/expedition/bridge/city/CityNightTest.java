package dev.expedition.bridge.city;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.city.CityNight.*;
import static dev.expedition.bridge.city.CityTraceTest.*;

class CityNightTest {
    @Test void clockTracksWrapAndEndpointsWithoutChangingDaylight(){
        for(long offset:new long[]{-24000,0,24000,240000000000L}){
            assertFalse(night(offset+12999));assertTrue(night(offset+13000));
            assertTrue(night(offset+22999));assertFalse(night(offset+23000));
        }
    }
    @Test void rangesAreHintsAboutTheCenterNotClaimsAboutNearbySpawns(){
        assertEquals(Range.NO_PLAYER,range(Double.POSITIVE_INFINITY));
        assertEquals(Range.CLOSE,range(24*24));
        assertEquals(Range.IN_RANGE,range(24*24+0.1));assertEquals(Range.IN_RANGE,range(128*128));
        assertEquals(Range.FAR,range(128*128+0.1));assertThrows(IllegalArgumentException.class,()->range(Double.NaN));
    }
    @Test void framesAreBoundedAndDuplicateTicksDoNotAccumulate(){
        var w=sample(R);
        for(long tick=99;tick<=5100;tick++)if(w.due(tick)){
            var f=new Frame(tick,21000,Range.FAR,false,true,false,-1);
            w.frame(f);assertFalse(w.due(tick));
            assertThrows(IllegalArgumentException.class,()->w.frame(f));
        }
        var frames=w.night.snapshot().frames();
        assertEquals(120,frames.size());assertEquals(100,frames.get(0).tick());assertEquals(2480,frames.get(119).tick());
    }
    @Test void perZoneSummariesStayIndependentAndFreezeWhenExported(){
        var audit=new CityNight();
        int[] reads={0};
        for(int i=0;i<2000;i++)
            audit.phase(Step.TYPE_FAIL,CityPlan.Zone.CELLAR,13000,100+i,CENTER,()->++reads[0]);
        var saved=audit.snapshot();
        audit.phase(Step.TYPE_FAIL,CityPlan.Zone.CELLAR,13000,2101,CENTER,()->++reads[0]);
        audit.phase(Step.TYPE_FAIL,CityPlan.Zone.STREET,13000,2101,CENTER,()->++reads[0]);
        audit.phase(Step.TYPE_FAIL,CityPlan.Zone.STREET,0,2101,CENTER,()->++reads[0]);
        assertEquals(1,saved.phases().size());assertEquals(2000,saved.phases().get(0).count());
        assertEquals(3,reads[0]);assertEquals(3,audit.snapshot().phases().size());
        assertEquals(1,audit.snapshot().phases().get(0).firstBlockLight());
    }
    @Test void observerReplacementDoesNotExtendAnotherPlayersDeadline(){
        var windows=new CityWindows();var a=UUID.randomUUID();var b=UUID.randomUUID();
        assertFalse(windows.active(100));
        assertTrue(windows.begin(a,100,sample(R)));
        var second=new CityTrace("lostcities:lostcity",110,R,CityFormation.Policy.defaults(),
                CityFarm.Limits.defaults(),preview(CityRoom.State.DARK,R));
        assertTrue(windows.begin(b,110,second));
        assertFalse(windows.get(a).accepts(2500,CENTER));assertTrue(windows.watching(2500,CENTER));
        assertFalse(windows.watching(2510,CENTER));assertFalse(windows.active(2510));
    }
}
