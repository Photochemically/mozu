package dev.expedition.exchange;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.LimboLights.Slot.*;
import static dev.expedition.exchange.LimboEffect.*;
import static org.junit.jupiter.api.Assertions.*;

class LimboEffectTest {
    @Test void markersRoundTripWithoutCollidingWithExistingProjectionKeys(){
        var seen=new HashSet<Integer>();
        for(var effect:LimboEffect.values())for(int cue=0;cue<4;cue++){
            int key=effect.key(cue);
            assertTrue(key>=LimboRole.COUNT*4);
            assertTrue(seen.add(key));
            var tag=LimboImages.metadata(key);
            var wire=new FriendlyByteBuf(Unpooled.buffer());
            try{
                wire.writeComponent(Component.Serializer.fromJson(tag.getString("text")));
                var text=wire.readComponent();
                assertSame(effect,identify(text));
                assertEquals(cue,text.getString().charAt(0)&3);
                assertNull(LimboRole.identify(text));
                assertNull(identify(effect.source().projection(cue)));
                assertNull(identify(text.copy().append(" ")));
                assertNull(identify(Component.literal("A").setStyle(text.getStyle())));
                assertNull(identify(Component.literal(text.getString()).withStyle(s->s.withInsertion(text.getStyle().getInsertion()))));
            }finally{wire.release();}
        }
    }
    @Test void onlyAnActAdvanceRestartsTheBodyWhileAttacksReuseTheActor(){
        for(var role:List.of(LimboRole.READER,LimboRole.SEAL,LimboRole.ECHO)){
            int a=4*role.ordinal(),eye=4*LimboImages.STRIKE;
            assertTrue(LimboRole.newAct(a,a+1));
            assertTrue(LimboRole.newAct(a+1,a+2));
            assertFalse(LimboRole.newAct(a+1,a+1));
            assertFalse(LimboRole.newAct(eye,a+2));
            assertFalse(LimboRole.newAct(a,eye+3));
            assertFalse(LimboRole.newAct(a+2,a+1));
        }
        assertFalse(LimboRole.newAct(-1,LimboImages.READER*4));
    }
    @Test void expiryAndCancellationArePerViewerEvenWithTwoDeparturesAndAReceipt(){
        var removed=new ArrayList<String>();
        var lights=new LimboLights<String>(removed::add);
        var a=new UUID(1,2);var b=new UUID(1,3);
        lights.light(a,FIRST,"moth",MOTH_OUT,2);
        lights.light(a,SECOND,"guest",GUEST_OUT,2);
        lights.light(a,REPLY,"receipt",CRYSTAL,1);
        lights.light(b,FIRST,"hart",HART_OUT,0);
        lights.light(b,REPLY,"miss",HIT,0);
        lights.light(b,REPLY,"new",COVER,0);
        assertEquals(List.of("miss"),removed);
        lights.hide(b);lights.hide(b);
        assertEquals(3,removed.size());
        assertTrue(removed.containsAll(List.of("hart","new")));
        for(int i=0;i<3;i++)lights.sample();
        assertEquals(3,removed.size());
        lights.sample();lights.clear();
        assertEquals(6,removed.size());
        assertTrue(removed.containsAll(List.of("moth","guest","receipt")));
    }
    @Test void waterLeaseCannotCrossViewersOrChangePhaseInPlace(){
        var removed=new ArrayList<Integer>();
        var lights=new LimboLights<Integer>(removed::add);
        var a=new UUID(2,7);var b=new UUID(3,1);
        lights.light(a,WATER,1,TIDE,0);
        for(int i=0;i<500;i++){
            lights.sample();
            assertNull(lights.renew(b,WATER,TIDE,0));
            assertEquals(1,lights.renew(a,WATER,TIDE,0));
        }
        assertNull(lights.renew(a,WATER,TIDE,1));
        lights.light(a,WATER,2,TIDE,1);
        assertEquals(List.of(1),removed);
        lights.sample();lights.sample();
        assertNull(lights.renew(a,WATER,TIDE,1));
        lights.light(b,WATER,3,TIDE,0);
        lights.clear();lights.clear();
        assertEquals(List.of(1,2,3),removed);
    }
    @Test void tideFollowsTheActualCellAndClockAtNegativeCoordinates(){
        long seed=9543;
        var region=LimboTide.zone(seed,-420,-220,0).region();
        for(int t=0;t<LimboTide.PERIOD;t+=5){
            var e=LimboDrift.eye(seed,region,t);
            int expected=t<LimboTide.HIGH-LimboDrift.WARN?0:t<LimboTide.HIGH?1:
                t<LimboDrift.SETTLE?2:t<LimboDrift.FADE?3:-1;
            assertEquals(expected,water(e,e.x(),e.z()));
            assertEquals(-1,water(e,e.x()+32,e.z()));
            assertEquals(expected==2,LimboDrift.at(seed,e.x(),e.z(),t).eye());
        }
    }
    @Test void aRescueIsNotAHitAndOnlyRealCombatOutcomesPlay(){
        for(boolean late:List.of(false,true))for(boolean aid:List.of(false,true)){
            assertNull(impact(LimboDuel.Response.NONE,late,aid));
            assertNull(impact(LimboDuel.Response.WARN,late,aid));
            assertEquals(aid?COVER:HIT,impact(LimboDuel.Response.HIT,late,aid));
            assertEquals(late?CUT:PARRY,impact(LimboDuel.Response.PARRY,late,aid));
            assertEquals(BLOCK,impact(LimboDuel.Response.BLOCK,late,aid));
            assertEquals(EVADE,impact(LimboDuel.Response.DODGE,late,aid));
            assertEquals(STAMP,impact(LimboDuel.Response.SEAL,late,aid));
        }
        assertEquals(0,closing(LimboEncounter.Result.WON,false));
        assertEquals(1,closing(LimboEncounter.Result.WON,true));
        assertEquals(2,closing(LimboEncounter.Result.ASSISTED,false));
        assertEquals(3,closing(LimboEncounter.Result.LOST,false));
        assertEquals(-1,closing(LimboEncounter.Result.DISMISSED,false));
        assertEquals(-1,closing(LimboEncounter.Result.OUT,false));
    }
}
