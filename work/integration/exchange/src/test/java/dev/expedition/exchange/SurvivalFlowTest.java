package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.SurvivalFlow.*;
import static dev.expedition.exchange.FirstSteps.*;
import static dev.expedition.exchange.FirstSteps.Good.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.HaulPlanTest.snap;
import static org.junit.jupiter.api.Assertions.*;

class SurvivalFlowTest {
    final Trail.Route done=new Trail.Route("complete",2,List.of());
    final Trail.Route empty=new Trail.Route("missing",0,List.of());
    final Trail.Route unfinished=new Trail.Route("handwork",2,List.of(List.of("fiber"),List.of("alloy")));
    final UUID owner=UUID.randomUUID();
    final JourneyBook trip=JourneyBook.start(owner,Mode.DIVE,true,snap(Map.of("minecraft:torch",4)));
    final JourneyBook.Stock stock=new JourneyBook.Stock(4,2,0);
    final ReturnOrder order=new ReturnOrder(owner,trip.key(),Mode.DIVE,true,Focus.SITES,UUID.randomUUID(),stock,stock);

    @Test void insideBeforeTripBeforeClaimBeforeTutorial(){
        assertEquals(Home.POCKET,home(true,true,unfinished,unfinished,true,true,false));
        assertEquals(Home.TRIP,home(false,true,unfinished,unfinished,true,true,false));
        assertEquals(Home.CLAIM,home(false,false,unfinished,unfinished,true,true,false));
        assertEquals(Home.CAMP,home(false,false,unfinished,unfinished,false,true,false));
        assertEquals(Home.CRAFT,home(false,false,done,unfinished,false,true,false));
        assertEquals(Home.DOOR,home(false,false,done,done,false,true,false));
        assertEquals(Home.FREE,home(false,false,done,done,false,true,true));
        assertEquals(Home.FREE,home(false,false,empty,empty,false,false,false));
    }
    @Test void placeCarriedStationInsteadOfRecraftingIt(){
        var b=new Bag();
        b.plain("minecraft:crafting_table",1);
        b.plain("minecraft:oak_planks",4);
        b.add(ROCK,8);
        assertFalse(b.has(BENCH));
        assertEquals("摆好工作台",lighting(b,true).title());
        b.add(BENCH,1);
        assertEquals("搭个熔炉",lighting(b,true).title());
        b.plain("minecraft:furnace",1);
        assertFalse(b.has(FURNACE));
        assertEquals("摆好熔炉",lighting(b,true).title());
        b.add(FURNACE,1);
        b.add(LOG,1);
        assertEquals("烧一块木炭",lighting(b,true).title());
    }
    @Test void oneActionableMealBeforeShoppingButDoNotSacrificeLastFuelForLight(){
        var b=new Bag();
        b.add(SPACE,3);
        b.add(WHEAT,3);
        b.add(BENCH,1);
        assertEquals("做一份面包",settle(b,false,false,true).title());
        assertEquals("做一份面包",door(b,FirstStepsTest.RULE,false).title());
        b.add(COAL,1);
        b.add(STICK,1);
        assertEquals("合成火把",settle(b,false,false,true).title());
        b=new Bag();
        b.add(RAW,1); b.add(PLANK,1); b.add(FURNACE,1);
        assertEquals("烤一份口粮",settle(b,false,false,true).title());
        b.add(LOG,1);
        assertEquals("烧一块木炭",settle(b,false,false,true).title());
        assertEquals("腾出背包",door(b,FirstStepsTest.RULE,true).title());
    }
    @Test void possessionDoesNotInventProgressOrReportAMissingHeldPart(){
        var b=new Bag();
        b.add(FIBER,1);
        assertTrue(craftStatus(b,unfinished).contains("纤维在手"));
        assertFalse(craftStatus(b,unfinished).contains("待取工业"));
        b.add(ALLOY,1);
        assertFalse(craftStatus(b,unfinished).contains("待取"));
        assertFalse(recorded(unfinished,"alloy"));
        assertFalse(recorded(empty,"fiber"));
        assertTrue(recorded(done,"fiber"));
        assertEquals("工坊起步已记",craftStatus(b,done));
    }
    @Test void singleFuelIsSavedAndAPackedTableUnlocksBreadBeforeGathering(){
        var b=new Bag();
        b.add(COAL,1); b.add(FURNACE,1); b.add(RAW,1);
        assertNotEquals("烤一份口粮",settle(b,false,false,true).title());
        b.add(COAL,1);
        assertEquals("烤一份口粮",settle(b,false,false,true).title());
        b=new Bag(); b.add(CARRIED_BENCH,1); b.add(WHEAT,3);
        assertEquals("摆好工作台",settle(b,false,false,true).title());
    }
    @Test void disabledRewardsDoNotLeadToAnEmptyClaimPage(){
        assertEquals("",readyKit(null,null));
        assertEquals("",readyKit(Claims.Status.CLAIMED,Claims.Status.LOCKED));
        assertEquals("field",readyKit(Claims.Status.READY,Claims.Status.READY));
        assertEquals("craft",readyKit(null,Claims.Status.READY));
        assertFalse(showReward("craft","craft",Claims.Status.INVALID,"","gear"));
    }
    @Test void onlyChosenUseAppearsAfterPickup(){
        for(var id:List.of("field","craft"))for(var pick:List.of("gear","materials")){
            assertTrue(showReward("",id,Claims.Status.READY,"",pick));
            assertEquals(id.equals("craft"),showReward("craft",id,Claims.Status.READY,"",pick));
            assertEquals(pick.equals("gear"),showReward(id,id,Claims.Status.CLAIMED,"gear",pick));
            assertFalse(showReward(id,id,Claims.Status.CLAIMED,"bad",pick));
        }
    }
    @Test void outstandingTransferWinsAndOnlyExactRevisionCanRetireAnOrder(){
        String token=order.revision().toString();
        assertEquals(Gate.OPEN,gate(false,null,null));
        assertEquals(Gate.PENDING,gate(true,null,null));
        assertEquals(Gate.PENDING,gate(true,order,token));
        assertEquals(Gate.REMINDER,gate(false,order,null));
        assertEquals(Gate.OPEN,gate(false,order,token));
        assertEquals(Gate.STALE,gate(false,order,trip.key().toString()));
        assertEquals(Gate.STALE,gate(false,null,token));
        var partial=new ReturnOrder(owner,trip.key(),Mode.DIVE,true,Focus.SITES,UUID.randomUUID(),
            stock,new JourneyBook.Stock(1,0,0));
        assertEquals(Gate.STALE,gate(false,partial,token));
    }
    @Test void previewUsesNetItemKindsWithoutMutatingTheLiveTrip(){
        var live=trip.refill(Map.of("minecraft:torch",2));
        assertThrows(IllegalArgumentException.class,()->review(live));
        var before=live.write();
        var first=review(live.finish(snap(Map.of("minecraft:torch",6))));
        assertEquals(new Return(0,0,false),first);
        assertEquals(After.BAG,first.next(true,true));
        assertEquals(After.LOG,first.next(true,false));
        var actual=review(live.finish(snap(Map.of("minecraft:torch",4,"minecraft:apple",12,"minecraft:oak_log",1))));
        assertEquals(new Return(2,1,false),actual);
        assertEquals(After.GAINS,actual.next(true,true));
        assertEquals(After.SORT,actual.next(true,false));
        assertEquals(After.BAG,actual.next(false,true));
        assertEquals(before,live.write());
    }
    @Test void uncertaintyPreventsAutomaticProcessingAndOldReceiptsNeverReuseTheSameDestination(){
        var clean=snap(Map.of("minecraft:apple",2));
        for(int i=0;i<2;i++){
            var incomplete=new JourneyBook.Snapshot(clean.carried(),-1,0,0,i,1-i,clean.items());
            assertEquals(After.REVIEW,review(trip.finish(incomplete)).next(true,true));
            assertEquals(After.REVIEW,review(JourneyBook.start(owner,Mode.DIVE,true,incomplete).finish(clean)).next(true,false));
        }
        var key=trip.key().toString();
        assertTrue(matches(trip,key));
        assertTrue(matches(trip,null));
        assertFalse(matches(null,key));
        assertFalse(matches(JourneyBook.start(owner,Mode.DIVE,true,clean),key));
    }
    @Test void oldCommandsAndScopedButtonsResolveInTheRealTree(){
        var d=new CommandDispatcher<CommandSourceStack>();
        d.register(DepartureDesk.commands());
        d.register(FirstDesk.commands());
        var key=trip.key().toString();
        var commands=new ArrayList<>(List.of("start","start camp","start kit","start kit field","start kit craft","start door",
            "start craft","start sort","trip routes","trip reuse","trip reuse from "+key,"trip status","trip return","trip return check "+key,"trip return "+key,
            "trip log","trip log 2","trip log last "+key,"trip log last "+key+" 3","trip sort brief","trip sort brief from "+key));
        for(var g:ReturnPlan.Group.values()){
            commands.add("start sort "+g.key);
            commands.add("trip sort brief "+g.key+" 2");
            commands.add("trip sort brief from "+key+" "+g.key+" 2");
        }
        for(var suffix:List.of(""," work"," keep 2"," trade 1"," item minecraft:apple"," hand")){
            commands.add("trip sort"+suffix);
            commands.add("trip sort from "+key+suffix);
        }
        for(var mode:Mode.values())for(boolean longer:List.of(false,true))for(var f:Focus.values()){
            if(!f.available(mode,true,true,true))continue;
            var base=TripCrew.key(mode,longer);
            commands.add(replace(base,f,order));
            commands.add(base+" start"+(f==Focus.ALL?"":" "+f.key()));
        }
        for(var command:commands){
            var parsed=d.parse(command,(CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead(),command);
            assertNotNull(parsed.getContext().getCommand(),command);
            assertTrue(command.length()+6<256);
        }
    }
}
