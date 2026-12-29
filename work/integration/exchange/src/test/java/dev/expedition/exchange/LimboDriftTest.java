package dev.expedition.exchange;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.LimboDrift.*;
import static dev.expedition.exchange.LimboTide.*;
import static org.junit.jupiter.api.Assertions.*;

class LimboDriftTest {
    @Test void oneDiagonalRotatesWithoutReplacingShorelineOrArchive(){
        for(long seed:new long[]{Long.MIN_VALUE,-1,0,71,Long.MAX_VALUE})for(int x:new int[]{-199,-31,17,326}){
            var r=zone(seed,x,-x,0).region();
            var visited=new HashSet<String>();
            for(int cycle=-1;cycle<=2;cycle++){
                long now=cycle*PERIOD+HIGH;
                var eye=eye(seed,r,now);
                assertTrue(visited.add(eye.location()));
                int eyes=0;
                for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++){
                    int bx=r.x()+i*32,bz=r.z()+j*32;
                    var area=at(seed,bx,bz,now);
                    assertEquals(r,area.region());
                    if(area.eye()){
                        eyes++;
                        assertTrue(eye.contains(bx,bz));assertEquals(1,Math.abs(i));assertEquals(1,Math.abs(j));
                        assertTrue(area.dangerous());assertFalse(zone(seed,bx,bz,now).dangerous());
                        assertNull(LimboArchive.here(seed,bx,bz,now));
                        assertNull(LimboShore.available(area,bx,bz));
                    }else assertEquals(zone(seed,bx,bz,now),area);
                    if(area.distance()==1)assertNotNull(LimboShore.available(area,bx,bz));
                    if(Math.abs(i)==Math.abs(j) && Math.abs(i)==2)assertFalse(area.dangerous());
                }
                assertEquals(1,eyes);
            }
        }
    }
    @Test void phaseChangesUseGameTicksAndPreserveTheOriginalGlobalTimer(){
        var r=zone(-17,8,-129,0).region();
        var e=eye(-17,r,0);
        int x=e.x(),z=e.z();
        assertEquals(Phase.FORMING,e.phase());
        assertFalse(eye(-17,r,HIGH-WARN-1).warns());
        assertTrue(eye(-17,r,HIGH-WARN).warns());
        assertFalse(at(-17,x,z,HIGH-1).dangerous());
        assertTrue(at(-17,x,z,HIGH).eye());
        assertEquals(PERIOD-HIGH,at(-17,x,z,HIGH).ticksToChange());
        assertEquals(1,eye(-17,r,SETTLE-1).left());
        assertTrue(at(-17,x,z,SETTLE-1).dangerous());
        assertEquals(Phase.SILT,eye(-17,r,SETTLE).phase());
        assertFalse(at(-17,x,z,SETTLE).dangerous());
        assertEquals(Phase.QUIET,eye(-17,r,FADE).phase());
        assertEquals(Phase.FORMING,eye(-17,r,PERIOD).phase());
        assertNotEquals(e.location(),eye(-17,r,PERIOD).location());
    }
    @Test void warningsAndActiveExitsReallyLeaveTheCellWithoutSendingPlayersIntoFloodedArms(){
        for(long seed:new long[]{-1,7}){
            var r=zone(seed,0,0,0).region();
            for(int n=0;n<4;n++){
                long t=n*PERIOD+HIGH;
                var e=eye(seed,r,t-1);
                for(int dx=-16;dx<16;dx++)for(int dz=-16;dz<16;dz++){
                    int x=e.x()+dx,z=e.z()+dz;
                    var warn=exit(e,x,z);
                    assertFalse(at(seed,x+warn.dx(),z+warn.dz(),t-1).dangerous());
                    assertFalse(at(seed,x+warn.dx(),z+warn.dz(),t).dangerous());
                    var escape=LimboShore.exit(at(seed,x,z,t),x,z);
                    assertTrue(escape.distance()>=1 && escape.distance()<=16);
                    assertFalse(at(seed,x+escape.dx(),z+escape.dz(),t).dangerous());
                }
            }
        }
    }
    @Test void jumpingBetweenCoreAndEyeCannotUpgradeOrCarryAHunt(){
        var r=zone(8,0,0,0).region();
        var e=eye(8,r,HIGH);
        var core=at(8,r.x(),r.z(),HIGH);
        var unusual=at(8,e.x(),e.z(),HIGH);
        var h=new Hunt(r,0,1,true);
        assertTrue(h.matches(unusual));
        assertFalse(h.matches(core));
        assertFalse(new Hunt(r,0,1).matches(unusual));
        assertEquals(LimboTide.Result.ESCAPED,h.step(core,input(e,true,true)));
        assertEquals(LimboTide.Result.ESCAPED,h.step(unusual,input(e,true,true)));
        assertFalse(new Hunt(r,0,1,true).matches(at(8,e.x(),e.z(),SETTLE)));
    }
    @Test void allNewHuntsCanFinishAndOldStopButtonsCannotPayForAnotherHunt(){
        var r=zone(9,0,0,0).region();
        var e=eye(9,r,HIGH);
        int latest=SETTLE-5*(Hunt.WARNING+Hunt.REPLY);
        var z=at(9,e.x(),e.z(),latest);
        assertTrue(canStart(z,latest));
        assertFalse(canStart(z,latest+1));
        assertTrue(canStart(at(9,r.x(),r.z(),latest+1),latest+1));
        var old=new Hunt(r,0,1,true);
        var h=new Hunt(r,0,1,true);
        assertFalse(h.accepts(old.request,z));
        assertTrue(h.accepts(h.request,z));
        for(int i=0;i<Hunt.WARNING+Hunt.REPLY;i++){
            int t=latest+i*5;
            var result=h.step(at(9,e.x(),e.z(),t),input(e,true,false));
            assertEquals(i==Hunt.WARNING+Hunt.REPLY-1?LimboTide.Result.HIT:LimboTide.Result.ACTIVE,result);
        }
        assertFalse(h.accepts(h.request,z));
    }
    @Test void bothSpeciesCanBeContainedDuringAnActualEyeWindow(){
        for(int x:new int[]{0,160}){
            var r=zone(0,x,0,0).region();
            var e=eye(0,r,HIGH);
            var hunt=new Hunt(r,0,2,true);
            var result=LimboTide.Result.ACTIVE;
            for(int i=1;i<=52 && result==LimboTide.Result.ACTIVE;i++){
                var s=new LimboSurvey.Input(e.x(),64,e.z(),0,i>24 && i<=29?60:0,true,i==26 || i==29,false,true);
                result=hunt.step(at(0,e.x(),e.z(),HIGH+i*5),s);
            }
            assertEquals(LimboTide.Result.CLEARED,result,r.kind().name());
            assertFalse(hunt.accepts(hunt.request,at(0,e.x(),e.z(),HIGH+200)));
        }
    }
    private static LimboSurvey.Input input(Eye e,boolean empty,boolean crouch){
        return new LimboSurvey.Input(e.x(),64,e.z(),0,0,true,crouch,false,empty);
    }
    @Test void lastMomentStartFinishesInQuietAndBadSamplesResetOnlyProgress(){
        var r=zone(0,0,0,0).region();
        var e=eye(0,r,FADE-1);
        var valid=input(e,true,true);
        var g=new Gathering(e,valid);
        for(int i=0;i<8;i++)g.sample(FADE+i*5,valid);
        g.sample(FADE+40,input(e,false,true));assertEquals(0,g.progress());
        g.sample(FADE+45,input(e,true,false));assertEquals(0,g.progress());
        for(int i=1;i<12;i++)assertEquals(LimboDrift.Result.ACTIVE,g.sample(FADE+45+i*5,valid));
        assertEquals(LimboDrift.Result.FINISHED,g.sample(FADE+105,valid));
        assertThrows(IllegalArgumentException.class,()->new Gathering(eye(0,r,FADE),valid));
        assertThrows(IllegalArgumentException.class,()->new Gathering(eye(0,r,HIGH),valid));
    }
    @Test void abandonedGatherCannotFinishFromAnotherRegionOrAfterTimeout(){
        var e=eye(6,zone(6,-600,0,0).region(),SETTLE);
        var in=input(e,true,true);
        var g=new Gathering(e,in);
        assertEquals(LimboDrift.Result.INTERRUPTED,g.sample(SETTLE+5,new LimboSurvey.Input(in.x()+2.01,64,in.z(),0,0,true,true,false,true)));
        assertEquals(LimboDrift.Result.INTERRUPTED,g.sample(SETTLE+10,in));
        assertEquals(LimboDrift.Result.INTERRUPTED,new Gathering(e,in).sample(PERIOD+SETTLE,in));
        var idle=new Gathering(e,in);
        for(int i=1;i<40;i++)assertEquals(LimboDrift.Result.ACTIVE,idle.sample(SETTLE+5*i,input(e,true,false)));
        assertEquals(LimboDrift.Result.TIMEOUT,idle.sample(SETTLE+200,in));
    }
}
