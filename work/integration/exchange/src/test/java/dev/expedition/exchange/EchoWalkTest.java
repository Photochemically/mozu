package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import static dev.expedition.exchange.EchoSite.*;
import static dev.expedition.exchange.LimboEncounter.*;

class EchoWalkTest {
    static final List<Direction> DIRS=List.of(Direction.WEST,Direction.NORTH,Direction.EAST,Direction.SOUTH);
    static final BlockPos START=new BlockPos(1500,65,22);
    @Test void ignoredSignsStaySilentUntilLeavingOrReequipping(){
        var invitation=new EchoWalk.Invitation();
        assertTrue(invitation.allowed(1500.5,65,22.5));
        invitation.expire(START);
        for(int i=0;i<360;i++)assertFalse(invitation.allowed(1507.5,65,22.5));
        assertTrue(new EchoWalk.Invitation().allowed(1500.5,65,22.5));
        assertTrue(invitation.allowed(1508.5,65,22.5));
        assertTrue(invitation.allowed(1500.5,65,22.5));
    }
    @Test void everyFloorTileAndBothShouldersMustSurviveRecheck(){
        for(var dir:DIRS){
            var lane=new Lane(START,dir);
            var tiles=new HashSet<BlockPos>();
            assertTrue(lane.intact(tiles::add));assertEquals(21,tiles.size());
            assertTrue(tiles.contains(lane.gate()));
            for(var hole:tiles)assertFalse(lane.intact(pos->!hole.equals(pos)));
            assertEquals(lane,EchoSite.lane(START,dir,tiles::contains));
            assertNull(EchoSite.lane(START,dir,pos->!pos.equals(START)));
        }
    }
    @Test void obstructedPathTurnsAndFallingAwayNeverCreatesAPad(){
        var lane=EchoSite.lane(START,Direction.NORTH,pos->!pos.equals(START.north(3)));
        assertEquals(Direction.EAST,lane.forward());
        assertFalse(pad(START,p->!p.equals(START.north().west())));
        assertFalse(pad(START,p->!p.equals(START)));
        assertTrue(pad(START,p->true));
    }
    @Test void destinationsForBothSignsAndAllTidesAreBounded(){
        for(long seed:new long[]{0,1,41303,-88,Long.MAX_VALUE,Long.MIN_VALUE})
            for(int i=-220;i<=220;i++){
                var origin=new BlockPos(i*117-8000,67,i*53+9001);
                var options=destinations(seed,origin);
                assertEquals(PROBES,options.size());assertEquals(PROBES,new HashSet<>(options).size());
                for(var option:options)for(int v:new int[]{2,14}){
                    var q=new BlockPos(option.getMinBlockX()+v,91,option.getMinBlockZ()+v);
                    assertTrue(new EchoThread(new UUID(0,1),origin,q).valid());
                    var zone=LimboTide.zone(seed,q.getX(),q.getZ(),0);
                    assertEquals(4,zone.distance());assertFalse(zone.dangerous());
                    assertFalse(LimboDrift.at(seed,q.getX(),q.getZ(),500).dangerous());
                }
            }
    }
    @Test void exactHomeFirstAndNeverBroadenIntoDistantPlatforms(){
        assertEquals(START,home(START,p->true));
        assertEquals(START.east(2),home(START,START.east(2)::equals));
        assertEquals(START.west(5).above(2),home(START,START.west(5).above(2)::equals));
        assertNull(home(START,START.west(6)::equals));assertNull(home(START,START.above(3)::equals));
        assertNull(home(START,p->false));
    }
    @Test void occupiedExitCanUseASeparateAdjacentLanding(){
        var a=home(START,p->true);
        var b=home(START,p->p.distSqr(a)>=4 && p.getY()==a.getY());
        assertNotNull(b);assertNotEquals(a,b);assertTrue(b.distSqr(a)>=4);
    }
    @Test void aPlayerCannotSpawnInTheDoorOrSneakThroughByAccident(){
        var w=new EchoWalk();
        for(int i=0;i<20;i++)assertFalse(w.walk(false,true,true,true));
        assertEquals(0,w.crossed());assertFalse(w.walk(true,false,false,false));assertEquals(0,w.crossed());
        assertFalse(w.walk(true,false,true,true));assertEquals(1,w.crossed());
        for(int i=0;i<20;i++)assertFalse(w.walk(false,true,true,true));
        assertEquals(2,w.crossed());assertEquals(0,w.held());
        assertFalse(w.walk(false,true,true,false));
        for(int i=1;i<8;i++)assertFalse(w.walk(false,true,true,true));
        assertTrue(w.walk(false,true,true,true));
        for(int i=0;i<20;i++)assertFalse(w.walk(false,true,true,true));
    }
    @Test void cancelledReturnDoesNotCarryOverToNextAttempt(){
        var w=new EchoWalk();
        w.hold(true,false);for(int i=0;i<7;i++)assertFalse(w.hold(true,true));
        w.hold(false,true);assertEquals(0,w.held());
        for(int i=0;i<10;i++)assertFalse(w.hold(true,true));
        w.hold(true,false);for(int i=0;i<7;i++)assertFalse(w.hold(true,true));
        assertTrue(w.hold(true,true));
    }
    @Test void whiteDoorHasLimitedVerticalAndHorizontalReach(){
        assertTrue(EchoWalk.near(START,1504.5,67,22.5,4));
        assertFalse(EchoWalk.near(START,1504.5001,65,22.5,4));
        assertFalse(EchoWalk.near(START,1500.5,68,22.5,4));
        assertFalse(EchoWalk.near(START,Double.NaN,65,22,4));
    }
    private static Pose pose(double x,float look,boolean sneak){return new Pose(x,71,9,look,sneak,true,false);}
    @Test void rehearsalUsesTheActualThreeTrialPredicates(){
        var d=new EchoWalk.Rehearsal();
        for(int i=0;i<10;i++)assertFalse(d.step(pose(0,46,true)));
        assertEquals(0,d.page());
        for(int i=0;i<4;i++)assertFalse(d.step(pose(0,-45,false)));
        assertEquals(1,d.page());
        for(int i=0;i<4;i++)assertFalse(d.step(pose(0,45,true)));
        assertEquals(2,d.page());
        for(int i=0;i<5;i++)assertFalse(d.step(pose(i,0,false)));
        assertFalse(d.step(new Pose(0,71,9,0,false,false,false)));
        for(int i=0;i<3;i++)assertFalse(d.step(pose(2,0,false)));
        assertTrue(d.step(pose(2,0,false)));assertEquals(3,d.page());
        assertFalse(d.step(pose(2,0,false)));
    }
    @Test void signsAreBoundedAndFaceAllFourTravelDirections(){
        for(var dir:DIRS){
            var arch=EchoCurtain.island(dir,2,6);
            assertTrue(arch.size()<40);
            assertTrue(arch.stream().anyMatch(p->p.x()==4*dir.getStepX() && p.z()==4*dir.getStepZ()));
            assertEquals(14,EchoCurtain.home(dir,7).size());
        }
        for(int i=-1;i<=3;i++)for(var p:EchoCurtain.shore(i,8)){
            assertTrue(p.w()>0 && p.d()>0 && p.h()>0);
            assertTrue(Math.abs(p.x())<2 && Math.abs(p.z())<2 && p.y()>=0 && p.y()<3);
        }
    }
}
