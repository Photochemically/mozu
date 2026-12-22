package dev.expedition.bridge.city;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.city.CityDanger.*;
import static dev.expedition.bridge.city.CityPressure.*;

class CityPressureTest {
    static final Point ORIGIN=new Point(-16,70,-21);
    final CityPressure<Object> meter=new CityPressure<>();
    Count read(long tick,Source s){return meter.count(tick,s,new Live<>(ORIGIN));}
    @Test void freshEvidenceIsSingleUsePerObjectAndTick(){
        var origins=new CityOrigins<Object>();
        Object a=new String("same"),b=new String("same");
        origins.mark(42,a,"NATURAL",false);
        assertNull(origins.take(42,b,false));
        assertEquals("NATURAL",origins.take(42,a,false));
        assertNull(origins.take(42,a,false));
        origins.mark(42,a,"SPAWNER",false);
        assertNull(origins.take(42,a,true));
        origins.mark(42,a,"SPAWNER",false);
        assertNull(origins.take(43,a,false));
        origins.mark(43,b,"EVENT",false);
        origins.mark(43,b,"EVENT",true);
        assertNull(origins.take(43,b,false));
        origins.mark(43,b,"EVENT",false);
        origins.clear();assertNull(origins.take(43,b,false));
    }
    @Test void boundariesAreCylindersNotChunkBoxes(){
        assertTrue(ORIGIN.local(new Point(-28,66,-21)));
        assertFalse(ORIGIN.local(new Point(-28,66,-22)));
        assertFalse(ORIGIN.local(new Point(-16,75,-21)));
        assertTrue(ORIGIN.district(new Point(-16,80,11)));
        assertFalse(ORIGIN.district(new Point(-16,81,-21)));
        assertFalse(ORIGIN.district(new Point(Integer.MAX_VALUE,70,Integer.MIN_VALUE)));
    }
    @Test void sameTickReservationsDoNotCountAgainWhenIndexed(){
        Object a=new Object(),b=new Object();
        meter.reserve(10,a,ORIGIN,Source.CAGE);meter.reserve(10,a,ORIGIN,Source.CAGE);
        meter.reserve(10,b,ORIGIN,Source.NATURAL);
        var live=new Live<>(ORIGIN);
        live.add(a,ORIGIN);live.add(new Object(),new Point(-40,70,-21));
        assertEquals(new Count(2,3,1,2),meter.count(10,Source.CAGE,live));
        assertEquals(new Count(2,3,0,2),meter.count(10,Source.EVENT,live));
        meter.settle(10,m->m==b);
        assertEquals(new Count(0,0,0,1),read(11,Source.CAGE));
        assertEquals(new Count(0,0,1,1),read(11,Source.NATURAL));
    }
    @Test void patrolSharesEventWindowButNeverOverlapsDistantSources(){
        meter.reserve(100,new Object(),ORIGIN,Source.PATROL);
        meter.reserve(100,new Object(),new Point(40,70,-21),Source.EVENT);
        meter.settle(100,m->true);
        assertEquals(new Count(0,0,1,2),read(299,Source.EVENT));
        assertEquals(1,read(299,Source.PATROL).source());
        assertEquals(0,read(299,Source.SUMMON).source());
        assertEquals(Count.EMPTY,read(300,Source.EVENT));
    }
    @Test void removalAndRestartDoNotGrantAnExtraLiveSlot(){
        meter.reserve(10,new Object(),ORIGIN,Source.CAGE);meter.settle(10,m->true);
        assertEquals(1,read(11,Source.CAGE).source());
        var restart=new CityPressure<Object>();
        var live=new Live<>(ORIGIN);for(int i=0;i<5;i++)live.add(new Object(),ORIGIN);
        var count=restart.count(12,Source.CAGE,live);
        assertEquals(0,count.source());
        assertTrue(decide(Rules.defaults(),Band.STREET,Source.CAGE,false,count).deny());
        assertEquals(Count.EMPTY,read(0,Source.CAGE));
    }
    @Test void twoPlayersShareBurstAndDimensionAndSeparateLevelsDoNot(){
        for(int i=0;i<4;i++)meter.reserve(44,new Object(),ORIGIN,Source.CAGE);
        assertEquals(Reason.SOURCE,decide(Rules.defaults(),Band.DEEP,Source.CAGE,false,read(44,Source.CAGE)).reason());
        assertEquals(Reason.PASS,decide(Rules.defaults(),Band.DEEP,Source.NATURAL,false,read(44,Source.NATURAL)).reason());
        for(int i=4;i<56;i++)meter.reserve(44,new Object(),new Point(100*i,70,100),Source.SUMMON);
        assertEquals(Reason.DIMENSION,decide(Rules.defaults(),Band.DEEP,Source.NATURAL,false,read(44,Source.NATURAL)).reason());
        assertEquals(Count.EMPTY,new CityPressure<>().count(44,Source.CAGE,new Live<>(ORIGIN)));
        meter.settle(44,m->false);assertEquals(Count.EMPTY,read(45,Source.CAGE));
    }
}
