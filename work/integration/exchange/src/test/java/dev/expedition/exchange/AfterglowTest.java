package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.AfterglowRhythm.*;
import static dev.expedition.exchange.AfterglowRhythm.Answer.*;
import static dev.expedition.exchange.AfterglowRhythm.Beat.*;

class AfterglowTest {
    private static void telegraph(AfterglowRhythm r,int ticks){
        assertTrue(r.pinned());assertTrue(r.tells());
        assertThrows(IllegalStateException.class,()->r.resolve(STEP,true));
        for(int i=1;i<ticks;i++)assertFalse(r.tick());
        assertTrue(r.tick());assertFalse(r.tick());
    }
    @Test void aSinglePulseThenMeleeIsReleased(){
        for(var answer:Answer.values()){
            var r=new AfterglowRhythm(false);
            assertEquals(MARK,r.beat());
            telegraph(r,36);r.resolve(answer,true);
            assertEquals(OPEN,r.beat());assertTrue(r.pinned());
            int span=switch(answer){case STEP->34;case BLOCK->48;case HIT->18;};
            assertEquals(span,r.left());
            for(int i=0;i<span;i++)assertFalse(r.tick());
            assertFalse(r.pinned());assertEquals(CHASE,r.beat());
            for(int i=0;i<55;i++)assertFalse(r.tick());
            assertEquals(DONE,r.beat());
        }
    }
    @Test void shieldEndsDoubleAndNoFollowUpIfTheNewMarkIsUnsafe(){
        for(boolean safe:new boolean[]{false,true})for(var first:Answer.values()){
            var r=new AfterglowRhythm(true);
            telegraph(r,36);r.resolve(first,safe);
            if(safe && first!=BLOCK){
                assertEquals(RETURN,r.beat());
                telegraph(r,28);r.resolve(STEP,true);
            }
            assertEquals(OPEN,r.beat());
        }
    }
    @Test void namedMobMustCarryExactNativeMarkerAndBeOutsideTheMainIsland(){
        var saved=new CompoundTag();
        assertFalse(WorldRules.faded(saved));WorldRules.mark(saved);
        assertFalse(WorldRules.faded(saved));WorldRules.fade(saved,26,40,7);
        assertTrue(WorldRules.faded(saved.copy()));WorldRules.take(saved);
        assertFalse(WorldRules.faded(saved));
        assertFalse(WorldRules.outside(1023.99,0));assertTrue(WorldRules.outside(-1024,0));
        assertTrue(WorldRules.outside(900,900));assertFalse(WorldRules.outside(0,Double.POSITIVE_INFINITY));
        assertFalse(WorldRules.outside(Double.NaN,6000));
    }
    @Test void counterNeedsRaisedShieldAndFacing(){
        assertTrue(facing(1,0,5,0));assertTrue(facing(.1,.1,3,2));
        assertFalse(facing(0,0,0,5));assertFalse(facing(1,0,0,0));
        assertFalse(facing(1,0,-1,0));assertFalse(facing(1,0,.49,.88));
        for(boolean shield:new boolean[]{false,true})for(boolean facing:new boolean[]{false,true}){
            assertEquals(STEP,answer(false,shield,facing));
            assertEquals(shield && facing?BLOCK:HIT,answer(true,shield,facing));
        }
    }
    @Test void footprintMatchesVisibleEdgeAndCannotBeDodgedByJumpingInPlace(){
        assertTrue(inside(1.5,1.25,-1.5));assertFalse(inside(1.51,0,0));assertFalse(inside(0,-2,0));
        for(boolean second:new boolean[]{false,true}){
            var scene=AfterglowHunt.outline(second);
            assertEquals(8,scene.size());
            for(var part:scene){
                assertEquals(HALF,Math.max(Math.abs(part.x()),Math.abs(part.z())));
                if(part.w()>1 || part.d()>1)
                    assertEquals(second?"red_concrete":"amethyst_block",part.block());
            }
        }
    }
    @Test void escapeRequiresTwoConsecutiveTilesInTheSameDirection(){
        assertFalse(AfterglowHunt.escape((x,z)->Math.abs(x)+Math.abs(z)==1));
        assertFalse(AfterglowHunt.escape((x,z)->x==1 || z==2));
        for(int sign:new int[]{-1,1}){
            assertTrue(AfterglowHunt.escape((x,z)->x*sign>0));
            assertTrue(AfterglowHunt.escape((x,z)->z*sign>0));
        }
    }
}
