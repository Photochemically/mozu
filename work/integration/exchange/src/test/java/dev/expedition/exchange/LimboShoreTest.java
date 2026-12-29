package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboShore.*;
import static dev.expedition.exchange.LimboTide.*;
import static dev.expedition.exchange.ArmorSets.Family.*;
import static dev.expedition.exchange.Weaves.Effect.ARCANE;
import static dev.expedition.exchange.Weaves.Effect.DEBRIS;
import static dev.expedition.exchange.Weaves.Effect.DROWN;
import static dev.expedition.exchange.Weaves.Effect.COLD;
import static dev.expedition.exchange.Weaves.Effect.HEAT;
import static dev.expedition.exchange.Weaves.Effect.BRUSH;

class LimboShoreTest {
    private static final Region R=new Region(16,16,Kind.MIRROR);
    private static final Zone EBB=new Zone(R,1,false,1700);
    static LimboSurvey.Input pose(float yaw,boolean sneak,boolean lamp){
        return new LimboSurvey.Input(16,70,-16,yaw,0,true,sneak,lamp,!lamp);
    }
    static final LimboSurvey.Input FRONT=pose(0,false,false),BACK=pose(180,false,false),
        LOW=pose(0,true,false),LIGHT=pose(0,false,true),LIT_LOW=pose(0,true,true);

    @Test void everySeedAndRegionExposesAllThreeOnTheFourDryArms(){
        for(long seed:new long[]{0,-1,Long.MIN_VALUE,4853503,Long.MAX_VALUE})
            for(int x:new int[]{-176,-1,0,205,127829})for(int z:new int[]{-961,-2,433}){
                var r=zone(seed,x,z,HIGH).region();
                int sites=0;
                var seen=EnumSet.noneOf(Pair.class);
                for(int dx=-64;dx<=64;dx+=32)for(int dz=-64;dz<=64;dz+=32){
                    int a=r.x()+dx,b=r.z()+dz;
                    var here=zone(seed,a,b,HIGH);
                    var prior=zone(seed,a,b,HIGH-1);
                    assertNull(available(prior,a,b));
                    var pair=available(here,a,b);
                    assertEquals(prior.dangerous() && !here.dangerous(),pair!=null);
                    if(pair!=null){seen.add(pair);sites++;}
                }
                assertEquals(EnumSet.allOf(Pair.class),seen);assertEquals(4,sites);
                assertEquals(Pair.BELL,pair(r,r.x(),r.z()-32));
                assertEquals(Pair.SHADOW,pair(r,r.x()+32,r.z()));
                assertEquals(Pair.RETURN,pair(r,r.x()-32,r.z()));
            }
    }
    @Test void edgeIsExactlyOutsideTheCrossForEveryBlockAndForecastUsesTheNextFlood(){
        for(int time:new int[]{0,HIGH,PERIOD-200}){
            for(int x=-160;x<0;x++)for(int z=-160;z<0;z++){
                var area=zone(0,x,z,time);
                var e=exit(area,x,z);
                if(!area.dangerous() && !warning(area)){assertNull(e);continue;}
                int check=warning(area)?PERIOD:time;
                assertNotNull(e);
                assertTrue(e.distance()>=1 && e.distance()<=48);
                assertFalse(zone(0,x+e.dx(),z+e.dz(),check).dangerous());
                assertTrue(zone(0,x+e.dx()-Integer.signum(e.dx()),z+e.dz()-Integer.signum(e.dz()),check).dangerous());
                for(int n=1;n<e.distance();n++){
                    assertTrue(zone(0,x+n,z,check).dangerous());
                    assertTrue(zone(0,x-n,z,check).dangerous());
                    assertTrue(zone(0,x,z+n,check).dangerous());
                    assertTrue(zone(0,x,z-n,check).dangerous());
                }
            }
        }
    }
    @Test void fleeingAnimalsTurnTowardTheForecastExitAcrossZero(){
        for(var e:List.of(new Exit(0,2),new Exit(0,-2),new Exit(-2,0),new Exit(2,0))){
            for(float start:new float[]{359,-179,88,-730}){
                assertEquals(start,e.fleeingYaw(start,0),.001);
                assertTrue(Math.abs(e.fleeingYaw(start,5)-start)<=90.01);
                double yaw=Math.toRadians(e.fleeingYaw(start,10));
                assertEquals(e.dx(),-Math.sin(yaw)*2,.001);
                assertEquals(e.dz(),Math.cos(yaw)*2,.001);
            }
        }
    }
    @Test void tideTimerOpensOnTheFirstEbbTickAndNotTheLastMinute(){
        for(int time=-PERIOD;time<2*PERIOD;time++){
            int t=Math.floorMod(time,PERIOD);
            var z=zone(0,80,48,time);
            assertEquals(t>=HIGH && t<HIGH+OPEN,available(z,80,48)!=null);
            assertEquals(t<HIGH?HIGH-t:t<HIGH+OPEN?0:PERIOD+HIGH-t,waitTicks(z));
        }
    }
    static void watch(Pair kind,LimboSurvey.Input... poses){
        var session=new Watch(kind,R,FRONT);
        for(int i=0;i<poses.length*4;i++)assertEquals(i==poses.length*4-1?LimboShore.Result.FINISHED:LimboShore.Result.WAIT,
            session.step(EBB,poses[i/4],true));
        assertEquals(LimboShore.Result.FINISHED,session.step(EBB,FRONT,false));
    }
    @Test void pairSequencesRequireDifferentResponses(){
        watch(Pair.BELL,LIT_LOW,FRONT);
        watch(Pair.SHADOW,LOW,BACK,FRONT);
        watch(Pair.RETURN,BACK,LIGHT);
    }
    @Test void interruptingAHoldResetsJustThatStepAndFinalSampleStillCounts(){
        var w=new Watch(Pair.RETURN,R,FRONT);
        for(int i=0;i<4;i++)w.step(EBB,BACK,true);
        for(int i=0;i<3;i++)w.step(EBB,LIGHT,true);
        for(int i=7;i<LIMIT-HOLD;i++)assertEquals(LimboShore.Result.WAIT,w.step(EBB,FRONT,true));
        assertEquals(1,w.phase());
        for(int i=0;i<3;i++)assertEquals(LimboShore.Result.WAIT,w.step(EBB,LIGHT,true));
        assertEquals(LimboShore.Result.FINISHED,w.step(EBB,LIGHT,true));
    }
    @Test void crouchingThroughACompletedWatchDoesNotStartAnotherOne(){
        var book=new LimboSurvey.Reading();
        book.consume();
        for(int i=0;i<100;i++)assertFalse(book.ready(true));
        assertFalse(book.ready(false));
        for(int i=1;i<=8;i++)assertEquals(i==8,book.ready(true));
    }
    @Test void noImplicitCompletionFromStandingIdle(){
        for(var pair:Pair.values()){
            var w=new Watch(pair,R,FRONT);
            for(int i=1;i<LIMIT;i++)assertEquals(LimboShore.Result.WAIT,w.step(EBB,FRONT,true));
            assertEquals(LimboShore.Result.EXPIRED,w.step(EBB,FRONT,true));
        }
    }
    @Test void changingRegionFloodCoreBookAndLeashAllCancel(){
        for(var z:List.of(new Zone(R,1,true,500),new Zone(R,0,false,1700),new Zone(R,2,false,1700),
                new Zone(new Region(-144,16,Kind.KNOCK),1,false,1700))){
            var w=new Watch(Pair.BELL,R,FRONT);
            assertEquals(LimboShore.Result.CANCELLED,w.step(z,LIT_LOW,true));
            assertEquals(LimboShore.Result.CANCELLED,w.step(EBB,LIT_LOW,true));
        }
        assertEquals(LimboShore.Result.CANCELLED,new Watch(Pair.BELL,R,FRONT).step(EBB,FRONT,false));
        var moved=new LimboSurvey.Input(16,76.01,-16,0,0,true,true,true,false);
        assertEquals(LimboShore.Result.CANCELLED,new Watch(Pair.BELL,R,FRONT).step(EBB,moved,true));
    }
    @Test void noPrizeOrSurveyWritesAndDamagedNotesAreNeverRepairedByGranting(){
        var tag=new CompoundTag();
        tag.putInt(LimboSurvey.KEY,15);tag.putInt(LimboTide.KEY,3);tag.putLong(LimboRecord.KEY,-1L);
        for(var pair:Pair.values()){
            assertTrue(LimboShore.collect(tag,pair));assertFalse(LimboShore.collect(tag,pair));
        }
        assertEquals(7,LimboShore.read(tag.copy()));assertEquals(4,tag.size());
        assertEquals(15,LimboSurvey.read(tag));assertEquals(3,LimboTide.read(tag));
        assertEquals(-1,tag.getLong(LimboRecord.KEY));
        for(int n:new int[]{-1,8,255}){
            tag.putInt(LimboShore.KEY,n);
            assertFalse(LimboShore.collect(tag,Pair.BELL));assertEquals(n,tag.getInt(LimboShore.KEY));
        }
        tag.putString(LimboShore.KEY,"1");
        assertFalse(LimboShore.collect(tag,Pair.BELL));assertEquals("1",tag.getString(LimboShore.KEY));
        assertEquals(-1,LimboShore.read(null));
    }
    @Test void rewardsRequireBothRecordsAndRealPairsNeverStackWithParts(){
        var combo=new ArmorSets.Result(Map.of(COPPER,2,THREAD,2),Set.of());
        for(int flags=0;flags<8;flags++)for(int tides=0;tides<=3;tides++)for(int folio=0;folio<=7;folio++){
            var gift=new LimboGuard(flags,tides,folio);
            assertEquals((flags&1&tides)!=0?12:0,gift.protection(combo,DEBRIS));
            assertEquals((flags&2&tides)!=0?8:0,gift.protection(combo,ARCANE));
            assertEquals((flags&4&folio)!=0?12:0,gift.protection(combo,DROWN));
            for(var other:List.of(COLD,HEAT,BRUSH))assertEquals(0,gift.protection(combo,other));
            assertEquals(17,gift.strongest(17,combo,DROWN));
        }
        var all=new LimboGuard(7,3,15);
        assertEquals(12,all.strongest(7,combo,DEBRIS));
        var mismatched=new ArmorSets.Result(Map.of(COPPER,1,NETHERITE,1,THREAD,1,REALITY,1),Set.of());
        assertEquals("无",all.summary(mismatched));
        var steel=new ArmorSets.Result(Map.of(STEEL,4),Set.of(STEEL));
        assertEquals(12,all.protection(steel,DEBRIS));assertEquals(0,all.protection(steel,DROWN));
        assertEquals(0,all.protection(steel,ARCANE));
        assertEquals("无",LimboGuard.read(null).summary(combo));
    }
}
