package dev.expedition.exchange;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LimboEncounter.*;
import static dev.expedition.exchange.LimboDuel.Response.*;

class LimboActsTest {
    private static Pose pose(double x,boolean sneak){return new Pose(x,10,0,0,sneak,true,false);}
    private static Cue tell(int page,int tick){return new Cue(page,Rule.STILL,page>3,TELL-tick,false);}
    private static LimboDuel.Response play(LimboActs seat,int page,boolean reverse,int mirrorTicks,int guardTicks,boolean block,boolean parry){
        var edge=new LimboDuel();
        var result=NONE;
        for(int t=0;t<LimboDuel.WINDOW;t++){
            float angle=LimboDuel.turn(page,reverse);
            float yaw=t==0?0:t<=mirrorTicks?-angle:angle;
            var p=pose(0,t>0 && (t<=mirrorTicks || t<=guardTicks));
            var cue=tell(page,t);
            if(parry && t==6)edge.observeSwing(true,yaw,0,true);
            result=seat.sample(cue,p,yaw,reverse,edge,edge.step(cue,p,yaw,false,block,angle));
            if(t<LimboDuel.WINDOW-1)assertEquals(WARN,result);
        }
        return result;
    }
    @Test void sixPagesThreeActsOriginalAttackWindowsInBothModes(){
        assertThrows(IllegalArgumentException.class,()->LimboActs.phase(0));
        assertThrows(IllegalArgumentException.class,()->LimboActs.phase(7));
        for(boolean reverse:new boolean[]{false,true}){
            var seat=new LimboActs(0);
            for(int page=1;page<=6;page++){
                assertEquals((page-1)/2,LimboActs.phase(page).ordinal());
                assertEquals(page==3 || page==5,!seat.prompt(page,reverse).isEmpty());
                for(int t=0;t<TELL;t++){
                    assertEquals(page%2==0 && t<12,LimboDuel.attacks(tell(page,t)));
                    assertFalse(LimboDuel.attacks(new Cue(page,Rule.HIDE,true,t,true)));
                }
            }
            assertEquals(HIT,play(seat,2,reverse,0,10,false,false));
            assertEquals(HIT,play(seat,4,reverse,2,0,false,false));assertFalse(seat.unlocked());
            assertEquals(HIT,play(seat,6,reverse,0,10,false,false));
        }
    }
    @Test void mirroredReadingOnlyEnablesFinalDefenseNoFreeProtectionOnFour(){
        for(boolean reverse:new boolean[]{false,true}){
            var seat=new LimboActs(0);
            var peer=new LimboActs(0);
            assertEquals(HIT,play(seat,4,reverse,3,0,false,false));
            assertTrue(seat.unlocked());assertFalse(peer.unlocked());
            assertEquals(SEAL,play(seat,6,reverse,0,6,false,false));
            assertEquals(HIT,play(peer,6,reverse,0,6,false,false));
            assertEquals(HIT,play(new LimboActs(7),6,reverse,0,5,false,false));
        }
    }
    @Test void guardNeverSubstitutesForParryOrDonatesUnpaidCover(){
        var guard=UUID.randomUUID();var target=UUID.randomUUID();
        for(boolean reverse:new boolean[]{false,true}){
            var cover=new LimboCover();
            assertEquals(BLOCK,play(new LimboActs(0),4,reverse,4,0,true,false));
            assertEquals(BLOCK,play(new LimboActs(31),6,reverse,0,6,true,false));
            assertEquals(PARRY,play(new LimboActs(31),6,reverse,0,6,false,true));
            assertTrue(cover.pair(6,Map.of(guard,SEAL,target,HIT)).isEmpty());
            assertEquals(Map.of(target,guard),new LimboCover().pair(6,Map.of(guard,PARRY,target,HIT)));
        }
    }
    @Test void guardNeedsContinuousGroundedCrouchNearLockAndRespectsDodges(){
        for(boolean move:new boolean[]{false,true}){
            var seat=new LimboActs(7);
            var edge=new LimboDuel();
            var last=NONE;
            for(int t=0;t<12;t++){
                var p=t==5?(move?pose(0.3,true):new Pose(0,10,0,0,true,false,false)):pose(t==11?1.3:0,true);
                var cue=tell(6,t);
                last=seat.sample(cue,p,0,false,edge,edge.step(cue,p,0,false,false,65));
            }
            assertFalse(seat.sealed());
            assertEquals(DODGE,last);
        }
    }
    @Test void invalidOrRareOnlyNotesCannotEnableACombatBenefit(){
        for(int n=-1;n<=33;n++){
            var act=new LimboActs(n);
            assertEquals(n>=0 && n<32 && (n&7)==7,act.unlocked());
            assertEquals(n>=24 && n<32,act.stars);
            assertFalse(act.sealed());
        }
    }
}
