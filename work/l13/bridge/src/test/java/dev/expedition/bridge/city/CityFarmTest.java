package dev.expedition.bridge.city;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.city.CityPressure.*;
import static dev.expedition.bridge.city.CityDanger.*;

class CityFarmTest {
    static final Point LOW=new Point(-18,70,-16),HIGH=new Point(-16,73,-16),CAGE=new Point(-17,71,-16);
    static final Rules RULES=Rules.defaults();
    static final CityFarm.Limits FARM=CityFarm.Limits.defaults();
    static final CityFormation.Unit ELITE=new CityFormation.Unit(CityFormation.Role.RANGED,true);
    final CityPressure<Object> pressure=new CityPressure<>();
    static CityFloors deck(){return new CityFloors(p->p.y()==72);}
    @Test void continuousDeckSplitsLocalPressureButKeepsDistrictThreatAndCageOrigin(){
        var mob=new Object();
        pressure.reserve(100,mob,LOW,Source.CAGE,ELITE,CAGE);
        var live=new Live<Object>(HIGH,deck());live.add(mob,LOW,ELITE);
        var w=pressure.window(100,live,CAGE);
        assertEquals(new Count(0,1,0,1),w.forSource(Source.CAGE));
        assertEquals(1,live.separated());assertEquals(1,w.across(Source.CAGE));
        assertEquals(new CityFormation.Stock(0,1,0,0,0,0),live.stock());
        assertEquals(new CityFarm.Traffic(1,1,1),w.traffic());
        pressure.settle(100,t->true);
        assertEquals(1,pressure.window(101,new Live<>(HIGH),CAGE).forSource(Source.CAGE).source());
        assertEquals(0,pressure.window(101,new Live<>(HIGH,deck()),CAGE).forSource(Source.CAGE).source());
    }
    @Test void stairsOpeningsUnloadedCellsAndDiagonalHolesDoNotHidePressure(){
        assertTrue(deck().divided(LOW,HIGH));assertTrue(deck().divided(HIGH,LOW));
        assertFalse(new CityFloors(p->p.x()!=-17).divided(LOW,HIGH));
        assertFalse(deck().divided(LOW,new Point(-18,72,-16)));
        assertFalse(new CityFloors(p->p.x()==p.z()).divided(new Point(-1,0,-1),new Point(1,3,1)));
        assertTrue(new CityFloors(p->p.y()==73).divided(LOW,new Point(-18,74,-16)));
        assertFalse(deck().divided(LOW,new Point(-5,73,-16)));
    }
    @Test void geometryIsBoundedAndCachedForOneQueryOnly(){
        int[] calls={0};var floor=new CityFloors(p->{calls[0]++;return true;});
        for(int i=0;i<100;i++)assertTrue(floor.divided(LOW,HIGH));
        assertEquals(3,calls[0]);
        for(int x=-12;x<=12;x++)for(int z=-12;z<=12;z++)floor.divided(LOW,new Point(LOW.x()+x,73,LOW.z()+z));
        assertEquals(CityFloors.MAX_READS,floor.reads());
        assertEquals(floor.reads(),calls[0]);
        assertFalse(floor.divided(LOW,new Point(LOW.x(),67,LOW.z())));
    }
    @Test void departureIsNotACancellationAndDoesNotRemainLive(){
        var harvested=new Object();var cancelled=new Object();
        pressure.reserve(9,harvested,LOW,Source.CAGE,ELITE,CAGE);pressure.leave(harvested);pressure.leave(harvested);
        pressure.leave(cancelled);
        var w=pressure.window(9,new Live<>(LOW),CAGE);
        assertEquals(new Count(0,0,1,1),w.forSource(Source.CAGE));
        pressure.reserve(9,cancelled,LOW,Source.CAGE,ELITE,CAGE);
        assertFalse(pressure.departed(cancelled));assertTrue(pressure.departed(harvested));
        pressure.settle(9,t->false);
        assertFalse(pressure.departed(harvested));
        assertEquals(1,pressure.window(208,new Live<>(LOW),CAGE).traffic().origin());
        assertEquals(0,pressure.window(209,new Live<>(LOW),CAGE).traffic().dimension());
    }
    @Test void movingTheLandingPadDoesNotRefreshTheCageOrGiveEachPlayerABudget(){
        for(int i=0;i<4;i++)pressure.reserve(20,new Object(),LOW,Source.CAGE,ELITE,CAGE);
        var other=new Point(25,72,0);
        var counts=pressure.window(20,new Live<>(other),CAGE);
        assertEquals(new Count(0,0,0,4),counts.forSource(Source.CAGE));
        assertEquals(Reason.CAGE_ORIGIN,counts.traffic().limit(FARM,CAGE));
        assertTrue(pressure.saturated(20,other,Source.CAGE,CAGE,RULES,FARM));
        assertFalse(pressure.saturated(20,other,Source.CAGE,null,RULES,FARM));
        assertFalse(pressure.saturated(20,other,Source.NATURAL,null,RULES,FARM));
        assertEquals(0,new CityPressure<>().window(20,new Live<>(other),CAGE).traffic().origin());
    }
    @Test void unknownCagesAndDifferentFloorsStillContributeToLargerLimits(){
        for(int i=0;i<28;i++)pressure.reserve(2,new Object(),i<12?LOW:new Point(i*100,72,0),Source.CAGE);
        var w=pressure.window(2,new Live<>(HIGH,deck()),null);
        assertEquals(new CityFarm.Traffic(0,12,28),w.traffic());
        assertEquals(Reason.CAGE_DISTRICT,w.traffic().limit(FARM,null));
        assertEquals(Reason.CAGE_TOTAL,pressure.window(2,new Live<>(new Point(90,30,0)),null).traffic().limit(FARM,null));
        assertFalse(pressure.saturated(2,HIGH,Source.NATURAL,null,RULES,FARM));
        assertTrue(pressure.saturated(2,HIGH,Source.CAGE,null,RULES,FARM));
        assertEquals(Reason.PASS,w.traffic().limit(new CityFarm.Limits(false,0,0,0),null));
        assertThrows(IllegalArgumentException.class,()->new CityFarm.Limits(true,-1,2,3));
    }
    @Test void fastPathNeverSuppressesAnAllowedEncounter(){
        var rng=new Random(27781);
        for(int round=0;round<180;round++){
            var p=new CityPressure<Object>();
            for(int n=rng.nextInt(68);n>0;n--){
                var here=new Point(LOW.x()+rng.nextInt(25)-12,LOW.y()+rng.nextInt(9)-4,LOW.z());
                var s=Source.values()[rng.nextInt(5)];
                p.reserve(39,new Object(),here,s,ELITE,s==Source.CAGE&&rng.nextBoolean()?CAGE:null);
            }
            for(var s:Source.values())if(s.managed()){
                var origin=s==Source.CAGE?CAGE:null;
                var live=new Live<Object>(LOW,deck());
                var w=p.window(39,live,origin);
                var n=w.forSource(s);
                var baseline=decide(RULES,Band.DEEP,s,false,new Count(0,0,n.source(),n.dimension()));
                var decision=CityFarm.gate(Mode.ENFORCE,baseline,s,FARM,origin,w.traffic());
                if(p.saturated(39,LOW,s,origin,RULES,FARM))assertTrue(decision.deny());
                assertFalse(p.saturated(39,LOW,s,origin,CityDangerTest.mode(Mode.OBSERVE),FARM));
            }
        }
    }
    @Test void exactOwnerProofIsConsumedOnceAndNeverFollowsAnotherReason(){
        var tags=new CityOrigins<Object>();var mob=new Object();
        tags.mark(14,mob,"SPAWNER",false,CAGE);
        assertEquals(CAGE,tags.consume(14,mob,false).cage());assertNull(tags.consume(14,mob,false));
        tags.mark(14,mob,"SPAWNER",false,CAGE);assertNull(tags.consume(14,mob,true));
        tags.mark(14,mob,"SPAWNER",false,CAGE);tags.mark(14,mob,"COMMAND",false,CAGE);
        assertNull(tags.consume(14,mob,false).cage());
        tags.mark(14,mob,"SPAWNER",false,CAGE);assertNull(tags.consume(15,mob,false));
    }
    @Test void manyPlayersOnOneFloorCannotMultiplyAnAdmissionWindow(){
        int blocked=0;
        for(int request=0;request<2048;request++){
            if(pressure.saturated(3,LOW,Source.CAGE,CAGE,RULES,FARM)){blocked++;continue;}
            pressure.reserve(3,new Object(),LOW,Source.CAGE,ELITE,CAGE);
        }
        assertEquals(2044,blocked);
        assertEquals(4,pressure.window(3,new Live<>(LOW),CAGE).traffic().origin());
        pressure.settle(3,t->true);
        assertTrue(pressure.saturated(202,LOW,Source.CAGE,CAGE,RULES,FARM));
        assertFalse(pressure.saturated(203,LOW,Source.CAGE,CAGE,RULES,FARM));
    }
    @Test void crowdedDistrictCutoffNeverChangesAdmissionEvenWithMultiStoreyPressure(){
        var rules=Rules.defaults();
        assertEquals(Integer.MAX_VALUE,scanLimit(rules,true));
        assertEquals(Integer.MAX_VALUE,scanLimit(CityDangerTest.mode(Mode.OBSERVE),false));
        assertEquals(Integer.MAX_VALUE,scanLimit(CityDangerTest.mode(Mode.OFF),false));
        var random=new Random(1222);
        for(int i=0;i<1500;i++){
            int cap=1+random.nextInt(64);
            var r=new Rules(Mode.ENFORCE,2,3,5,7,9,cap,8,4,4,5,56);
            var at=new Point(0,60,0);
            var district=new ArrayList<Point>();
            var capped=new ArrayList<Point>();
            int count=random.nextInt(180);
            for(int n=0;n<count;n++){
                var p=new Point(random.nextInt(69)-34,random.nextInt(25)+48,random.nextInt(69)-34);
                if(!at.district(p))continue;
                district.add(p);
                if(capped.size()<scanLimit(r,false))capped.add(p);
            }
            assertEquals(Math.min(cap,district.size()),capped.size());
            for(var band:List.of(Band.QUIET,Band.LIT,Band.STREET,Band.BUILDING,Band.DEEP)){
                var a=decide(r,band,Source.NATURAL,false,new Count((int)district.stream().filter(at::local).count(),district.size(),0,0));
                var b=decide(r,band,Source.NATURAL,false,new Count((int)capped.stream().filter(at::local).count(),capped.size(),0,0));
                assertEquals(a.deny(),b.deny());
                if(!a.deny())assertEquals(district,capped);
            }
        }
    }
    @Test void extraLimitsRespectObservationProtectionAndExemption(){
        var over=new CityFarm.Traffic(4,5,10);
        var pass=decide(RULES,Band.DEEP,Source.CAGE,false,Count.EMPTY);
        var observation=CityFarm.gate(Mode.OBSERVE,pass,Source.CAGE,FARM,CAGE,over);
        assertTrue(observation.wouldDeny());assertFalse(observation.deny());
        assertSame(pass,CityFarm.gate(Mode.ENFORCE,pass,Source.NATURAL,FARM,null,over));
        for(boolean exempt:List.of(false,true)){
            var base=decide(RULES,Band.SHELTER,Source.CAGE,exempt,Count.EMPTY);
            assertSame(base,CityFarm.gate(Mode.ENFORCE,base,Source.CAGE,FARM,CAGE,over));
        }
    }
}
