package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboDuel.Response.*;
import static dev.expedition.exchange.LimboEncounter.*;

class LimboCoverTest {
    private static final UUID A=new UUID(0,1),B=new UUID(0,2),C=new UUID(0,3),D=new UUID(0,4);
    private static final Pose FEET=new Pose(0,0,0,0,false,true,false);
    private static Cue cue(int page,int age){return new Cue(page,Rule.STILL,page>3,TELL-age,false);}

    @Test void noOneIsForcedToShareDamageAndNoSpareCoverIsBanked(){
        var cover=new LimboCover();
        assertTrue(cover.pair(2,Map.of(A,PARRY,B,PARRY)).isEmpty());
        assertTrue(cover.pair(4,Map.of(A,BLOCK,B,HIT,C,DODGE)).isEmpty());
        assertTrue(cover.pair(6,Map.of(A,HIT)).isEmpty());
    }
    @Test void eachParryCoversOneOtherwiseHitReaderAndRotatesFairly(){
        var cover=new LimboCover();
        var roster=Map.of(A,PARRY,B,HIT,C,HIT,D,BLOCK);
        assertEquals(Map.of(B,A),cover.pair(2,roster));
        assertTrue(cover.pair(2,roster).isEmpty());
        assertEquals(Map.of(C,A),cover.pair(4,roster));
        assertEquals(Map.of(B,A,C,D),cover.pair(6,Map.of(A,PARRY,D,PARRY,B,HIT,C,HIT)));
        assertTrue(cover.pair(4,roster).isEmpty());
    }
    @Test void eightPlayerPairingIsIndependentOfIterationOrderAndDoesNotLeakAcrossFights(){
        var random=new Random(127);
        var ids=new ArrayList<UUID>();
        for(int i=0;i<CAP;i++)ids.add(new UUID(0,i));
        for(int i=0;i<64;i++){
            Collections.shuffle(ids,random);
            var roster=new LinkedHashMap<UUID,LimboDuel.Response>();
            for(UUID id:ids)roster.put(id,id.getLeastSignificantBits()<3?PARRY:HIT);
            var pairs=new LimboCover().pair(2,roster);
            assertEquals(3,pairs.size());
            for(int n=0;n<3;n++)assertEquals(new UUID(0,n),pairs.get(new UUID(0,n+3)));
        }
    }
    @Test void sideStrikeTracksRealHeadingAndWrappingInBothModes(){
        for(boolean reverse:new boolean[]{false,true})for(int page:new int[]{2,4,6}){
            var duel=new LimboDuel();
            float angle=LimboDuel.turn(page,reverse);
            assertEquals(page==2?0:(page==4?-65:65)*(reverse?-1:1),angle);
            assertEquals(WARN,duel.step(cue(page,0),FEET,359,false,false,angle));
            assertEquals(angle==0?"正前":angle>0?"向右转":"向左转",duel.bearing(-1));
            assertEquals("正前",duel.bearing(-1+angle));
            if(page!=2){
                duel.observeSwing(true,359,0,true);
                assertFalse(duel.ready());
                duel.observeSwing(false,359,0,true);
            }
            duel.observeSwing(true,-1+angle,0,true);
            assertTrue(duel.ready());
            for(int i=1;i<12;i++)assertEquals(i<11?WARN:PARRY,duel.step(cue(page,i),FEET,0,false,false,angle));
        }
    }
    @Test void shieldMustFaceTheSideAndStillBeUpAtImpact(){
        for(int direction:new int[]{-65,0,65})for(boolean held:new boolean[]{false,true}){
            var duel=new LimboDuel();
            for(int i=0;i<12;i++){
                var response=duel.step(cue(4,i),FEET,i==0?0:direction,false,i!=11 || held,-65);
                assertEquals(i<11?WARN:held && direction==-65?BLOCK:HIT,response);
            }
        }
    }
    @Test void helperRequiresAnOpenPaidLobbyAndPriorVictory(){
        for(var status:LimboRecord.State.values()){
            var f=new LimboEncounter(new Random(21));
            assertFalse(f.assist(B,FEET,status));
            assertTrue(f.join(A,FEET));
            assertFalse(f.assist(A,FEET,status));
            boolean completed=status==LimboRecord.State.WON || status==LimboRecord.State.CLAIMED;
            assertEquals(completed,f.assist(B,FEET,status));
            assertEquals(completed,f.helper(B));assertFalse(f.helper(A));
            assertFalse(f.assist(B,FEET,status));
        }
        var reverse=new LimboEncounter(new Random(),true);
        assertTrue(reverse.join(A,FEET));assertFalse(reverse.assist(B,FEET,LimboRecord.State.CLAIMED));
    }
    @Test void threeHelperLimitLeavesChallengerSeatsAndLobbyTimeoutApplies(){
        var f=new LimboEncounter(new Random());
        f.join(A,FEET);
        for(UUID id:List.of(B,C,D))assertTrue(f.assist(id,FEET,LimboRecord.State.CLAIMED));
        assertFalse(f.assist(new UUID(0,5),FEET,LimboRecord.State.CLAIMED));
        for(int i=5;i<=8;i++)assertTrue(f.join(new UUID(0,i),FEET));
        assertEquals(CAP,f.players().size());assertFalse(f.join(new UUID(0,9),FEET));
        for(int i=0;i<LOBBY;i++)f.step(Map.of(A,FEET));
        assertFalse(f.assist(B,FEET,LimboRecord.State.WON));
    }
    @Test void departureOrMissingPoseOfLastChallengerCancelsHelp(){
        var f=new LimboEncounter(new Random(8));
        f.join(A,FEET);f.assist(B,FEET,LimboRecord.State.CLAIMED);f.join(C,FEET);
        assertTrue(f.remove(A));assertFalse(f.onlyHelpers());
        var r=f.step(Map.of(B,FEET));
        assertEquals(Result.OUT,r.get(C));assertEquals(Result.DISMISSED,r.get(B));
        assertTrue(f.empty());assertFalse(f.acceptingHelp());
    }
    @Test void aHelperCanSupplyNotesButNeverReceivesAWin(){
        var f=new LimboEncounter(new Random(9));
        f.join(A,FEET);f.assist(B,FEET,LimboRecord.State.WON);
        Map<UUID,Result> r=null;
        for(int i=0;i<LOBBY+ROUNDS*(TELL+HOLD);i++){
            var c=f.cue();
            if(c!=null && c.echo())assertTrue(f.annotated(A,c));
            var correct=c==null?FEET:new Pose(0,0,0,c.rule()==Rule.WATCH?-60:c.rule()==Rule.HIDE?60:0,c.rule()==Rule.HIDE,true,false);
            r=f.step(Map.of(A,correct,B,correct));
        }
        assertEquals(Result.WON,r.get(A));assertEquals(Result.ASSISTED,r.get(B));assertTrue(f.empty());
    }
    @Test void coveringEveryAttackCannotPassTheRecipientsPoseChecks(){
        var fight=new LimboEncounter(new Random(9));
        fight.join(A,FEET);fight.join(B,FEET);
        var cover=new LimboCover();
        int saved=0;
        boolean out=false,won=false;
        for(int t=0;t<LOBBY+ROUNDS*(TELL+HOLD);t++){
            var c=fight.cue();
            Pose right=c==null?FEET:switch(c.rule()){
                case STILL -> FEET;
                case HIDE -> new Pose(0,0,0,58,true,true,false);
                case WATCH -> new Pose(0,0,0,-58,false,true,false);
            };
            var samples=new HashMap<UUID,Pose>();samples.put(A,right);
            if(fight.has(B))samples.put(B,new Pose(0,0,0,0,false,false,false));
            var result=fight.step(samples);
            if(c!=null && LimboDuel.attacks(c) && c.remaining()==TELL-11 && fight.has(B))
                saved+=cover.pair(c.round(),Map.of(A,PARRY,B,HIT)).size();
            if(result.get(B)==Result.LOST)out=true;
            if(result.get(A)==Result.WON)won=true;
            assertNotEquals(Result.WON,result.get(B));
        }
        assertTrue(out && won);assertEquals(1,saved);
    }
}
