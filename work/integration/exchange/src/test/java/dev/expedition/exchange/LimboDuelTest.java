package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboDuel.Response.*;
import static dev.expedition.exchange.LimboEncounter.*;
import static dev.expedition.exchange.LimboEncounterTest.*;

class LimboDuelTest {
    static final Pose START=pose(0,0,false);
    private static Cue cue(int index){return new Cue(2,Rule.STILL,false,TELL-index,false);}
    private static LimboDuel begin(boolean swinging){
        var duel=new LimboDuel();
        assertEquals(WARN,duel.step(cue(0),START,359,swinging,false));
        return duel;
    }
    private static LimboDuel.Response end(LimboDuel duel,double x,float yaw,boolean block){
        for(int i=1;i<11;i++)assertEquals(WARN,duel.step(cue(i),START,yaw,false,false));
        return duel.step(cue(11),pose(x,0,false),yaw,false,block);
    }
    @Test void freshSwingHasToFaceTheLockedEye(){
        var d=begin(false);d.observeSwing(true,1,0,true);assertEquals(PARRY,end(d,0,1,false));
        d=begin(true);d.observeSwing(true,1,0,true);assertEquals(HIT,end(d,0,1,false));
        d=begin(true);d.observeSwing(false,1,0,true);d.observeSwing(true,360,2,true);
        assertEquals(PARRY,end(d,0,1,false));
        for(var wrong:new float[][]{{90,0},{0,-60},{0,60}}){
            d=begin(false);d.observeSwing(true,wrong[0],wrong[1],true);
            assertEquals(HIT,end(d,0,1,false));
        }
    }
    @Test void guardPromptUsesActualFacingAndCannotLatchADroppedShield(){
        for(float yaw:new float[]{359,0,58,60,180,298,300})for(boolean blocking:new boolean[]{true,false}){
            var d=begin(false);
            assertTrue(d.guarded(0,true));
            boolean ready=d.guarded(yaw,blocking);
            assertEquals(blocking && (yaw==359 || yaw==0 || yaw==58 || yaw==300),ready);
            assertEquals(ready?BLOCK:HIT,end(d,0,yaw,blocking));
        }
    }
    @Test void aShieldMustBeActiveAtImpactAndTheHintExplainsWhatWasMissing(){
        for(int n=0;n<4;n++){
            var d=begin(false);
            var face=n==2?95f:0f;
            boolean blocking=n>=2,using=n!=0;
            d.trackShield(true);
            var status=d.guard(face,using,blocking);
            assertEquals(switch(n){
                case 0 -> LimboDuel.Guard.INTERRUPTED;
                case 1 -> LimboDuel.Guard.RAISING;
                case 2 -> LimboDuel.Guard.TURN;
                default -> LimboDuel.Guard.READY;
            },status);
            assertEquals(n==3?BLOCK:HIT,end(d,0,face,blocking));
            if(n!=3)assertNotEquals("落笔命中",LimboDuel.miss(status));
            d.step(new Cue(4,Rule.STILL,true,TELL,false),START,0,false,false);
            assertEquals(LimboDuel.Guard.NONE,d.guard(0,false,false));
        }
    }
    @Test void wrappedAnglesAreInclusiveAtSixtyDegrees(){
        var d=begin(false);
        for(float yaw:new float[]{-61,59,299,419,659})assertTrue(d.guarded(yaw,true));
        for(float yaw:new float[]{-61.1f,59.1f,298.9f,419.1f,Float.NaN})assertFalse(d.guarded(yaw,true));
        assertFalse(d.guarded(359,false));
    }
    @Test void blockingOrDodgingProtectsOnlyTheRespondingPlayer(){
        var a=begin(false);var b=begin(false);
        assertEquals(BLOCK,end(a,0,1,true));
        assertEquals(HIT,end(b,0,180,true));
        assertEquals(DODGE,end(begin(false),1.25,190,false));
        assertEquals(HIT,end(begin(false),1.24,0,false));
        assertEquals(NONE,a.step(cue(11),START,0,false,false));
        assertFalse(a.live());
    }
    @Test void entireFightHasExactlyThreeStrikesAndNoHoldOverlap(){
        for(boolean reverse:new boolean[]{false,true}){
            var f=new LimboEncounter(new Random(31),reverse);
            f.join(A,START);var d=new LimboDuel();
            var hit=new ArrayList<Integer>();int count=0;
            Result last=null;
            while(!f.empty()){
                var c=f.cue();
                var p=c==null?START:comply(c.rule(),0);
                var response=d.step(c,p,0,false,false);
                if(c==null || c.holding() || c.round()%2!=0)assertEquals(NONE,response);
                if(response==HIT)hit.add(c.round());
                last=f.step(Map.of(A,p)).get(A);
                assertTrue(++count<=LOBBY+6*(TELL+HOLD));
            }
            assertEquals(List.of(2,4,6),hit);
            assertEquals(Result.WON,last);
        }
    }
    @Test void noEarlyOrRetainedParryAfterLeavingAnAttack(){
        var d=begin(false);
        d.observeSwing(true,0,0,false);
        assertEquals(HIT,end(d,0,0,false));
        d.observeSwing(true,0,0,true);
        assertEquals(WARN,d.step(cue(0),START,359,false,false));
        assertEquals(HIT,end(d,0,0,false));
        assertEquals(NONE,d.step(null,START,359,false,false));
        assertNull(d.anchor());
    }
}
