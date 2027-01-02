package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import net.minecraft.core.Direction;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.SeatRite.*;
import static dev.expedition.exchange.Vacancy.Seat;
import static dev.expedition.exchange.SeatRite.Result.*;

class SeatRiteTest {
    static Result correct(SeatRite s){
        return switch(s.move()){
            case LIFT -> s.advance(1,-45,false,false);
            case LOWER -> s.advance(1,45,false,false);
            case BOW,FOLD -> s.advance(1,55,true,false);
            case RISE -> s.advance(1,0,false,false);
            case READ -> s.advance(1,0,true,false);
            case ROOT -> s.advance(1,22,false,true);
            case BACK -> s.advance(-1,0,true,false);
        };
    }
    @Test void onlyTheMatchingRelicShortensBothGestures(){
        for(var seat:Seat.values())for(int mask:new int[]{-1,0,1,2,4,6,7,8,9,15,31}){
            var r=new SeatRite(seat,mask);
            int n=(mask>0 && (mask<=7 || mask==15) && (mask&seat.bit())!=0)?2:4;
            assertFalse(r.turned());
            for(int i=1;i<n;i++)assertEquals(WAIT,correct(r));
            assertEquals(TURN,correct(r));assertTrue(r.turned());
            for(int i=1;i<n;i++)assertEquals(WAIT,correct(r));
            assertEquals(FOUND,correct(r));
        }
    }
    @Test void aWrongPoseResetsOnlyThatGesture(){
        var r=new SeatRite(Seat.LETTER,0);
        for(int i=0;i<4;i++)correct(r);
        assertEquals(Move.FOLD,r.move());
        for(int i=0;i<3;i++)correct(r);
        assertEquals(WAIT,r.advance(-1,45,true,false));
        assertTrue(r.turned());assertEquals(0,r.held());
        for(int i=0;i<3;i++)assertEquals(WAIT,correct(r));
        assertEquals(FOUND,correct(r));
    }
    @Test void noIdleCompletionAndFiniteDeadlines(){
        for(var seat:Seat.values()){
            var r=new SeatRite(seat,7);
            for(int i=0;i<60;i++)assertEquals(WAIT,r.advance(1,0,false,false));
            assertEquals(EXPIRED,correct(r));assertEquals(EXPIRED,correct(r));
        }
        assertFalse(Move.BACK.accepts(Double.NaN,0,true,false));
        assertFalse(Move.LIFT.accepts(1,-99,false,false));
    }
    @Test void lookingAtTheActualStemComesBeforeTurningAway(){
        var r=new SeatRite(null,15);
        for(int i=0;i<5;i++)assertEquals(WAIT,r.advance(-1,0,true,false));
        for(int i=0;i<3;i++)correct(r);
        r.advance(1,0,false,false);assertEquals(0,r.held());
        for(int i=0;i<3;i++)assertEquals(WAIT,correct(r));
        assertEquals(TURN,correct(r));
        for(int i=0;i<5;i++)r.advance(1,0,true,true);
        assertEquals(0,r.held());
        for(int i=0;i<3;i++)assertEquals(WAIT,correct(r));
        assertEquals(FOUND,correct(r));
    }
    @Test void signedWorldYawIsStableAcrossWrap(){
        for(int n=-3;n<=3;n++){
            assertEquals(1,aim(n*360,0,3),1e-8);
            assertEquals(1,aim(n*360-90,2,0),1e-8);
            assertEquals(-1,aim(n*360+90,2,0),1e-8);
            assertEquals(-1,aim(n*360,0,-2),1e-8);
        }
        assertEquals(0,aim(0,0,0));
    }
    @Test void returnStrikeRequiresEightConsecutiveTicksWithTheRelic(){
        for(int gap=0;gap<5;gap++){
            var t=new Turn();
            for(int i=0;i<9;i++)t.tick(true,true,true,-1);
            t.tick(gap!=0,gap!=1,gap!=2,gap==3?-.69:gap==4?Double.NaN:-1);
            for(int i=0;i<7;i++)t.tick(true,true,true,-1);
            assertFalse(t.answers(true,true,true));
            t.tick(true,true,true,-.7);
            assertTrue(t.answers(true,true,true));
            assertFalse(t.answers(false,true,true));
            assertFalse(t.answers(true,false,true));
            assertFalse(t.answers(true,true,false));
        }
    }
    @Test void traditionalDodgeAndBlockKeepTheirWindow(){
        var pulse=new AfterglowRhythm(true);var t=new Turn();
        for(int i=0;i<36;i++)pulse.tick();
        pulse.resolve(AfterglowRhythm.Answer.STEP,true);
        assertEquals(28,pulse.left());
        for(int i=0;i<28;i++){
            t.tick(true,true,i>=20,-1);
            assertEquals(i==27,pulse.tick());
        }
        assertTrue(t.answers(true,true,true));
        pulse.resolve(AfterglowRhythm.Answer.BLOCK,false);
        assertEquals(48,pulse.left());
        assertEquals(AfterglowRhythm.Beat.OPEN,pulse.beat());
    }
    @Test void lowParticlePresentationIsBoundedAndVisuallyDistinct(){
        for(var dir:new Direction[]{Direction.EAST,Direction.WEST,Direction.NORTH,Direction.SOUTH}){
            var unique=new java.util.HashSet<java.util.List<LimboBackdrop.Piece>>();
            for(var seat:Seat.values())for(boolean turn:new boolean[]{true,false}){
                var pieces=VacantScene.chair(dir,seat,turn,false);
                assertTrue(unique.add(pieces),seat+" repeated the same silhouette");
                assertTrue(pieces.size()<=25,seat+" over display limit: "+pieces.size());
                for(var p:pieces){
                    assertTrue(p.y()>0 && p.y()+p.h()<3);
                    assertTrue(p.x()*dir.getStepX()+p.z()*dir.getStepZ()>=1.5);
                    assertTrue(p.w()>0 && p.h()>0 && p.d()>0);
                }
            }
        }
        assertEquals(12,VacantScene.root(1,false).size());
        assertEquals(19,VacantScene.root(7,true).size());
    }
}
