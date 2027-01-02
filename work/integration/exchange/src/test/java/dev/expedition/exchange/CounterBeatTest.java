package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import static dev.expedition.exchange.CounterBeat.*;
import static dev.expedition.exchange.CounterBeat.Answer.*;

class CounterBeatTest {
    static final Paths BOTH=new Paths(true,true);
    static void pass(CounterBeat b,int ticks){
        for(int n=0;n<ticks;n++)b.step(false,false);
    }
    static CounterBeat ready(boolean sea,Answer a){
        var b=new CounterBeat(sea,BOTH);
        switch(a){
            case PARRY -> {pass(b,BRIGHT+6);assertTrue(b.parry(true,5,true));}
            case STRIKE -> {pass(b,BRIGHT);b.swing(1,1);assertEquals(12,b.strike(1,8,true,false));}
            case STEEL -> {for(int i=0;i<BRACE;i++)b.step(true,false);}
            case SPELL -> {pass(b,BRIGHT-1);for(int i=0;i<FOCUS;i++)b.step(false,true);}
            default -> fail();
        }
        assertEquals(a,b.answer());
        return b;
    }
    @Test void oneWayToInterceptEachBeamIncludingBothNativeHits(){
        for(var a:new Answer[]{STEEL,SPELL,STRIKE,PARRY}){
            var b=ready(true,a);
            pass(b,60-b.age());
            assertFalse(b.beam(800,false));
            assertFalse(b.skull(800,12));
            assertTrue(b.beam(800,true));
            assertFalse(b.beam(800,true));
            assertTrue(b.beam(800,false));
            assertFalse(b.beam(800,false));
            assertFalse(b.beam(801,false));
            assertEquals(0,b.charges());
        }
    }
    @Test void secondBeamComponentCannotCarryOverToLaterContact(){
        var b=ready(true,STEEL);
        assertTrue(b.beam(40,true));assertFalse(b.beam(41,false));
        var late=ready(true,SPELL);
        pass(late,BEAM_LIMIT-late.age());
        assertFalse(late.beam(50,true));assertTrue(late.echo());
    }
    @Test void steelProtectsAgainstTwoImpactsEvenWhenBlastsInterleave(){
        var b=ready(false,STEEL);
        assertEquals(2,b.charges());assertFalse(b.skull(20,-1));
        assertTrue(b.skull(20,100));assertTrue(b.skull(20,101));
        assertTrue(b.skull(20,100));assertTrue(b.skull(20,101));
        assertFalse(b.skull(20,102));assertFalse(b.skull(21,101));assertEquals(0,b.charges());
    }
    @Test void singleChargeIsNotAnExplosionOrBeamBuff(){
        for(var a:new Answer[]{SPELL,STRIKE,PARRY}){
            var b=ready(false,a);
            assertFalse(b.beam(200,true));assertTrue(b.skull(200,1));
            assertTrue(b.skull(200,1));assertFalse(b.skull(200,2));
            b=ready(false,a);pass(b,SKULL_TIME-1);
            assertTrue(b.skull(999,42));pass(b,1);assertFalse(b.skull(999,42));
        }
    }
    @Test void aSingleMissedTickRestartsStanceOrFocus(){
        var b=new CounterBeat(true,BOTH);
        pass(b,BRIGHT-BRACE);
        for(int i=0;i<BRACE-1;i++)b.step(true,false);
        for(int i=0;i<FOCUS-1;i++)b.step(false,true);
        pass(b,1);
        for(int i=0;i<FOCUS-1;i++)b.step(false,true);
        assertEquals(OPEN,b.answer());b.step(false,true);
        assertEquals(SPELL,b.answer());assertEquals(1,b.charges());
    }
    @Test void lookingAtTheBossBeforeTheChimeDoesNotStealAMeleeOpening(){
        var b=new CounterBeat(true,BOTH);
        for(int i=0;i<BRIGHT+FOCUS-2;i++)b.step(false,true);
        assertTrue(b.bright());
        b.swing(20,1);assertEquals(6,b.strike(20,4,true,false));assertEquals(STRIKE,b.answer());
    }
    @Test void mixedSuitCannotStackAndEachActionRemainsSelectable(){
        for(var a:new Answer[]{STEEL,SPELL,STRIKE}){
            var b=ready(false,a);
            for(int i=0;i<FOCUS;i++)b.step(true,true);
            b.swing(2,1);
            assertEquals(a==SPELL?14:10,b.strike(2,10,true,false));
            assertEquals(a,b.answer());
            assertEquals(a==STEEL?2:1,b.charges());
        }
    }
    @Test void eligibilityCannotBeBorrowedBeforeOrAfterCue(){
        var b=new CounterBeat(false,Paths.BASIC);
        b.retain(BOTH);
        for(int i=0;i<FOCUS;i++){b.step(false,true);b.step(true,false);}
        assertEquals(OPEN,b.answer());
        b.swing(11,1);assertEquals(9,b.strike(11,6,true,false));
        for(var a:new Answer[]{STEEL,SPELL}){
            b=ready(false,a);
            b.retain(Paths.BASIC);b.retain(BOTH);
            assertFalse(b.skull(21,1));assertEquals(5,b.strike(21,5,false,true));
        }
    }
    @Test void magicEchoSpendsExactlyOnceOnRealDamage(){
        var b=ready(false,SPELL);
        assertEquals(0,b.strike(1,0,true,false));assertTrue(Float.isNaN(b.strike(1,Float.NaN,true,false)));
        assertEquals(9,b.strike(1,9,false,false));assertTrue(b.echo());
        assertEquals(7,b.strike(2,5,false,true));assertFalse(b.echo());
        assertEquals(5,b.strike(2,5,true,false));assertTrue(b.skull(3,234));
        var capped=ready(true,SPELL);assertEquals(104,capped.strike(100,100,true,false));
        var late=ready(true,SPELL);pass(late,ECHO_TIME);assertFalse(late.live());
        assertEquals(12,late.strike(100,12,true,false));
    }
    @Test void deliberateMeleeNeedsSameTickChargedPrimaryAttackAndPositiveDamage(){
        var b=new CounterBeat(true,Paths.BASIC);
        pass(b,BRIGHT-1);b.swing(0,1);assertEquals(4,b.strike(0,4,true,false));
        pass(b,1);assertTrue(b.bright());
        b.swing(1,.89f);assertEquals(4,b.strike(1,4,true,false));
        b.swing(2,1);assertEquals(4,b.strike(2,4,false,true));assertEquals(4,b.strike(3,4,true,false));
        b.swing(4,1);assertEquals(0,b.strike(4,0,true,false));assertEquals(OPEN,b.answer());
        b.swing(5,.9f);assertEquals(105,b.strike(5,100,true,false));
        assertEquals(100,b.strike(5,100,true,false));
    }
    @Test void everyTimingBoundaryKeepsTheBaseRouteFree(){
        for(boolean sea:new boolean[]{false,true})for(int age=0;age<100;age++){
            var b=new CounterBeat(sea,Paths.BASIC);
            pass(b,age);b.swing(1,1);
            boolean yes=age>=18 && age<48;
            assertEquals(yes?6:4,b.strike(1,4,true,false));
            assertEquals(yes,sea?b.beam(5,true):b.skull(5,7));
        }
    }
    @Test void stationaryDiveAllowsDescentButNotFlightOrDrift(){
        assertTrue(planted(.75,0,false,true));assertTrue(planted(.3,.25,true,false));
        assertFalse(planted(.6,.6,true,false));assertFalse(planted(0,0,false,false));
        assertFalse(planted(Double.NaN,0,true,false));
        assertTrue(aimed(.94));assertFalse(aimed(.93));assertFalse(aimed(Double.NaN));
        assertEquals(300,air(280,300));assertEquals(30,air(-30,300));assertEquals(401,air(401,300));
    }
    @Test void freshShieldNeedsTheActualUsePeriodDirectionAndChime(){
        var b=new CounterBeat(false,Paths.BASIC);
        pass(b,BRIGHT+5);
        assertFalse(b.parry(true,6,true));assertFalse(b.parry(true,4,true));
        assertFalse(b.parry(true,5,false));assertFalse(b.parry(false,5,true));
        assertTrue(b.parry(true,5,true));assertEquals(PARRY,b.answer());
        b.swing(9,1);assertEquals(8,b.strike(9,8,true,false));
        assertFalse(b.parry(true,5,true));
        var late=new CounterBeat(true,BOTH);pass(late,CLOSE);
        assertFalse(late.parry(true,6,true));
    }
    @Test void aLostLockNeverRestoresTheWardEvenIfTheSameTargetReturns(){
        for(boolean sea:new boolean[]{true,false}){
            var b=ready(sea,SPELL);b.detach();pass(b,3);
            assertFalse(b.guard());assertTrue(b.live());
            assertFalse(b.beam(3,true));assertFalse(b.skull(3,10));assertEquals(0,b.charges());
            assertEquals(14,b.strike(3,10,false,true));assertFalse(b.live());
            b=ready(sea,STEEL);b.detach();assertFalse(b.live());
            b=new CounterBeat(sea,BOTH);b.detach();pass(b,BRIGHT);
            assertFalse(b.live());assertFalse(b.bright());
        }
    }
    @Test void independentClocksNeverShareChargesOrEchoes(){
        var one=ready(false,STEEL);var two=ready(false,SPELL);
        assertTrue(one.skull(2,14));assertTrue(one.skull(3,15));assertFalse(one.skull(4,16));
        assertTrue(two.skull(4,16));pass(one,120);
        assertFalse(one.live());assertTrue(two.echo());
    }
}
