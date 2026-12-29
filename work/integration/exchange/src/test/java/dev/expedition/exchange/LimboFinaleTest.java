package dev.expedition.exchange;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.LimboEncounter.*;
import static dev.expedition.exchange.LimboInk.Use.*;
import static dev.expedition.exchange.LimboDuel.Response;
import static org.junit.jupiter.api.Assertions.*;

class LimboFinaleTest {
    private static Cue page(int n){return new Cue(n,Rule.WATCH,n>=4,TELL,false);}
    private static Pose pose(Rule rule){
        return new Pose(0,0,0,rule==Rule.WATCH?-60:rule==Rule.HIDE?60:0,rule==Rule.HIDE,true,false);
    }
    @Test void oneShortPreviewCoversBothReadingsAndOnlyOffersEarnedDefences(){
        for(boolean reverse:new boolean[]{false,true})for(boolean unlocked:new boolean[]{false,true}){
            String text=LimboFinale.preview(reverse,unlocked);
            assertTrue(text.length()<=25 && !text.contains("\n"));
            assertTrue(text.contains(reverse?"红眼在左":"红眼在右"));
            assertEquals(unlocked,text.contains("原地潜行两秒守印"));
            assertEquals(!unlocked,text.contains("举盾或闪避"));
            assertTrue(text.contains("末秒反击可截墨"));
        }
    }
    @Test void inkIsPerSeatCancellableAndScopedToOneLiveEnrollment()throws Exception{
        var a=new LimboInk();var b=new LimboInk();
        assertEquals(a.ticket,StringArgumentType.word().parse(new StringReader(a.ticket)));
        assertFalse(a.request(b.ticket,null,true));
        assertTrue(a.request(a.ticket,null,true));
        assertFalse(a.request(b.ticket,page(4),false));
        assertTrue(a.queued());assertFalse(b.queued());
        assertTrue(a.request(a.ticket,page(4),false));
        assertFalse(a.request(a.ticket,page(5),true));
        assertEquals(NONE,a.resolve(page(5),false,()->fail("cancelled note")));
        assertEquals(NONE,b.resolve(page(6),false,()->fail("other player")));
    }
    @Test void freeNotesTakePriorityAndOneChargeOnlyOnFirstMissingPage(){
        for(int mask=0;mask<4;mask++){
            var ink=new LimboInk();
            assertTrue(ink.request(ink.ticket,null,true));
            var debits=new AtomicInteger();
            assertEquals(NONE,ink.resolve(page(4),false,()->fail("outside verdict")));
            for(int n=5;n<=6;n++){
                boolean free=(mask&(1<<(n-5)))!=0;
                int old=debits.get();
                var actual=ink.resolve(page(n),free,()->debits.incrementAndGet()==1);
                assertEquals(free?FREE:old==0?BOUGHT:NONE,actual);
                var again=ink.resolve(page(n),free,()->fail("duplicate"));
                assertEquals(free?FREE:old==0?VISIBLE:NONE,again);
                var hold=new Cue(n,Rule.WATCH,true,4,true);
                assertEquals(again,ink.resolve(hold,free,()->fail("already holding")));
            }
            assertFalse(ink.queued());
            assertEquals(mask==3?0:1,debits.get());
            assertEquals(mask==3?0:mask==1?6:5,ink.page());
        }
    }
    @Test void failedDebitDoesNotRevealTheRuleOrChargeAgain(){
        var ink=new LimboInk();
        ink.request(ink.ticket,page(1),true);
        assertEquals(UNAVAILABLE,ink.resolve(page(5),false,()->false));
        assertEquals(NONE,ink.resolve(page(6),false,()->fail("no retry")));
        assertEquals(0,ink.page());
    }
    @Test void fullSixPagePlaybacksInBothDirectionsKeepTeamNotesAndLedgerSeparate(){
        for(boolean reverse:new boolean[]{false,true})for(boolean team:new boolean[]{false,true}){
            var a=UUID.randomUUID();var b=UUID.randomUUID();
            var f=new LimboEncounter(new Random(123),reverse);
            f.join(a,pose(Rule.STILL));if(team)f.join(b,pose(Rule.STILL));
            f.attune(a,LimboSurvey.ALL);
            var ink=new LimboInk();
            ink.request(ink.ticket,null,true);
            var saved=new net.minecraft.nbt.CompoundTag();
            LimboTide.collect(saved,LimboTide.Kind.KNOCK);
            LimboReserve.gain(saved,LimboTide.Kind.KNOCK,10,LimboReserve.Source.HUNT);
            int pages=0;
            for(int t=0;t<LOBBY+ROUNDS*(TELL+HOLD);t++){
                var cue=f.cue();
                var in=pose(cue==null?Rule.STILL:cue.rule());
                var results=f.step(team?Map.of(a,in,b,in):Map.of(a,in));
                if(cue!=null && f.has(a)){
                    var use=ink.resolve(cue,f.annotated(a,cue),()->LimboReserve.spend(saved,10));
                    if(use==BOUGHT)pages++;
                    if(cue.echo() && team)assertEquals(FREE,use);
                }
                if(!f.has(a))assertEquals(Result.WON,results.get(a));
            }
            assertEquals(team?0:1,pages);
            assertEquals(team?1:0,LimboReserve.read(saved).stock());
            assertEquals(6,f.broken());
        }
    }
    @Test void lateCounterRequiresFreshSwingOnlyChangesFeedback(){
        for(int page:new int[]{2,4,6})for(int onset=1;onset<12;onset++){
            var edge=new LimboDuel();
            var answer=Response.NONE;
            var p=pose(Rule.STILL);
            for(int tick=0;tick<12;tick++){
                if(tick>0)edge.observeSwing(tick==onset || tick==10,0,0,true);
                answer=edge.step(new Cue(page,Rule.STILL,true,TELL-tick,false),p,0,false,false);
            }
            assertEquals(Response.PARRY,answer);
            assertEquals(page==6 && onset>=LimboFinale.LAST,edge.perfect());
        }
    }
    @Test void marksUseRealDodgeRadiusAndRemainReadableAcrossHold(){
        assertEquals(1.25,LimboDuel.DODGE_DISTANCE);
        assertEquals(5,LimboFinale.reach(0),0.00001);
        assertEquals(2.3,LimboFinale.reach(12),0.00001);
        for(int t=1;t<=12;t++){
            assertTrue(LimboFinale.reach(t)<LimboFinale.reach(t-1));
            assertEquals((12-t+3)/4,LimboFinale.remaining(t));
        }
        assertEquals("",LimboFinale.clock(page(4)));
        assertEquals(" ◆◆◆◆",LimboFinale.clock(page(5)));
        assertEquals(" ◆◇◇◇",LimboFinale.clock(new Cue(6,Rule.WATCH,true,1,true)));
    }
}
