package dev.expedition.exchange.client;

import dev.expedition.exchange.LimboEffect;
import dev.expedition.exchange.LimboRole;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboRole.*;
import static dev.expedition.exchange.client.LimboShapes.*;

class LimboMotionTest {
    private static void frame(Part[] parts){
        assertTrue(parts.length>0 && parts.length<=128);
        for(var p:parts){
            var det=(p.ay()*p.bz()-p.az()*p.by())*p.cx()
                +(p.az()*p.bx()-p.ax()*p.bz())*p.cy()
                +(p.ax()*p.by()-p.ay()*p.bx())*p.cz();
            assertTrue(det>0 && det<5000);
            assertTrue(Math.abs(p.x())<64 && Math.abs(p.y())<64 && Math.abs(p.z())<64);
        }
    }
    @Test void entranceJoinsTheNormalLoopWithNoSecondTriggerDuringIdle(){
        for(var role:LimboRole.values())for(int cue=0;cue<4;cue++){
            int end=LimboMotion.arrival(role);
            for(int t=0;t<end;t++){
                var parts=LimboRenderer.figure(role,cue,t);
                frame(parts);
                assertSame(parts,LimboRenderer.figure(role,cue,t+.35f));
            }
            assertEquals(model(role,cue,LimboMotion.idle(role,end)),LimboMotion.enter(role,cue,end));
            assertSame(LimboRenderer.figure(role,cue,end),LimboRenderer.figure(role,cue,end+128));
        }
    }
    @Test void burstsEndAndOnlyLeasedEffectsLoop(){
        for(var fx:LimboEffect.values())for(int cue=0;cue<4;cue++){
            for(int age=0;age<fx.ticks;age++){
                var parts=LimboRenderer.overlay(fx,cue,age);
                frame(parts);
                assertSame(parts,LimboRenderer.overlay(fx,cue,age));
            }
            if(fx.looping){
                assertSame(LimboRenderer.overlay(fx,cue,0),LimboRenderer.overlay(fx,cue,fx.ticks));
            }else{
                assertEquals(0,LimboRenderer.overlay(fx,cue,fx.ticks).length);
                assertEquals(0,LimboRenderer.overlay(fx,cue,100000).length);
            }
        }
    }
    @Test void everySubjectHasItsOwnDepartureAndCollectionIsVisible(){
        for(var role:new LimboRole[]{MOTH,HART,GUEST,KNOCK,MIRROR}){
            var fx=LimboEffect.valueOf(role.name()+"_OUT");
            assertSame(role,fx.source());
            assertNotEquals(LimboMotion.effect(fx,0,7),LimboMotion.effect(fx,2,7));
        }
        assertNotEquals(LimboMotion.effect(LimboEffect.CRYSTAL,1,5),LimboMotion.effect(LimboEffect.CRYSTAL,2,5));
    }
    @Test void distinctWaterMarksStayLowAndClearOfTheCentre(){
        for(int t=0;t<40;t++){
            var silhouettes=new java.util.HashSet<java.util.List<Part>>();
            for(int cue=0;cue<4;cue++){
                var parts=LimboRenderer.overlay(LimboEffect.TIDE,cue,t);
                assertTrue(silhouettes.add(java.util.Arrays.asList(parts)));
                for(var p:parts){
                    assertTrue(p.y()<18 && p.y()>0);
                    assertTrue(Math.hypot(p.x(),p.z())>=24);
                }
            }
        }
    }
    @Test void weatherClearsThePlayersBodyAndBordersDoNotProjectPastTheSegment(){
        for(int age=0;age<40;age++)for(int cue=0;cue<4;cue++){
            for(var fx:new LimboEffect[]{LimboEffect.HUSH,LimboEffect.CINDER,LimboEffect.LANDMARK,
                    LimboEffect.PORTENT,LimboEffect.SHORE}){
                var parts=LimboRenderer.overlay(fx,cue,age);
                assertTrue(parts.length<=80);
                for(var p:parts){
                    double margin=Math.hypot(p.ax(),p.az())+Math.hypot(p.bx(),p.bz())+Math.hypot(p.cx(),p.cz());
                    assertTrue(Math.hypot(p.x(),p.z())-margin>24);
                }
            }
            for(var p:LimboRenderer.overlay(LimboEffect.RIM,cue,age)){
                assertTrue(Math.abs(p.x())+Math.abs(p.ax())+Math.abs(p.bx())+Math.abs(p.cx())<30);
                assertTrue(p.z()>=0 && p.y()>0 && p.y()<12);
            }
        }
    }
    @Test void eachRuinKeepsItsSignsOverheadAndOnlyAddsCompletedSteps(){
        for(var fx:new LimboEffect[]{LimboEffect.CANOPY,LimboEffect.CARILLON,
                LimboEffect.LEAVES,LimboEffect.SIGNAL,LimboEffect.THREAD}){
            for(int age=0;age<40;age++){
                var start=LimboRenderer.overlay(fx,0,age);
                var after=LimboRenderer.overlay(fx,1,age);
                for(var p:start)assertTrue(p.y()-Math.abs(p.ay())-Math.abs(p.by())-Math.abs(p.cy())>-9);
                int n=fx==LimboEffect.SIGNAL?2:3;
                assertEquals(start.length+1,after.length);
                assertArrayEquals(java.util.Arrays.copyOfRange(start,n,start.length),
                    java.util.Arrays.copyOfRange(after,n+1,after.length));
            }
        }
    }
    @Test void trainAndBorrowedShadowNeverAppearInEmptyLanes(){
        for(int i=0;i<32;i++){
            assertEquals(model(LANE,0,i),model(LANE,2,i));
            assertTrue(model(TRAIN,0,i).stream().anyMatch(p->p.z()>16));
            for(int lane=0;lane<3;lane++){
                var parts=model(BORROWER,lane,i);
                var fingers=parts.stream().filter(p->p.y()<0 && p.z()>18).toList();
                assertEquals(3,fingers.size());
                for(var p:fingers){
                    if(lane==1)assertTrue(Math.abs(p.x())<2);
                    else assertEquals(lane-1,Math.signum(p.x()));
                }
            }
        }
    }
}
