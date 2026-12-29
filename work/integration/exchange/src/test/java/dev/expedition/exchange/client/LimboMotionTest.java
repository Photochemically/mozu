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
    @Test void everyBurstEndsAndOnlyWaterLoops(){
        for(var fx:LimboEffect.values())for(int cue=0;cue<4;cue++){
            for(int age=0;age<fx.ticks;age++){
                var parts=LimboRenderer.overlay(fx,cue,age);
                frame(parts);
                assertSame(parts,LimboRenderer.overlay(fx,cue,age));
            }
            if(fx==LimboEffect.TIDE){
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
