package dev.expedition.exchange;

import com.mojang.brigadier.CommandDispatcher;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Departure.Breathing;
import static dev.expedition.exchange.FieldSupplies.Gauge;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.CrewPersonal.Kit;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.TravelRecord.Focus;

class DepartureCheckTest {
    final Kit empty=new Kit(false,false,false,false),loaded=new Kit(true,true,true,true);
    final Stock goal=new Stock(12,1,2),none=new Stock(0,0,0);
    PackingPlan plan(Mode m,Focus f){
        return new PackingPlan(m,false,f,0,0,0,false,false,false);
    }
    DepartureCheck check(PackingPlan p,Stock have,Kit kit){
        return DepartureCheck.assess(p,goal,have,kit,true,false,false,null,false);
    }
    @Test void realProductionAndReceiptMustArriveBeforeGapsDisappear(){
        var p=plan(Mode.RUIN,Focus.WILD);
        // One stick and one coal could make four torches. The player still needs eight.
        var have=new Stock(4,1,0);
        var planner=HaulPlanTest.planner(Mode.RUIN,Map.of("minecraft:stick",1,"minecraft:coal",1));
        var bill=ResupplyPlan.reserve(Mode.RUIN,p.target(goal),have,planner,ProvisionOrderTest.active(Mode.RUIN));
        assertEquals(new Stock(4,0,0),bill.gaps(false));
        assertEquals(new Stock(8,0,0),check(p,have,empty).missing());
        assertEquals(new Stock(4,0,0),check(p,new Stock(8,1,0),empty).missing());
        assertTrue(check(p,new Stock(12,1,0),empty).ready());
        assertFalse(check(p,have,empty).ready());
    }
    @Test void surveyNeedsOnlyOneLensAndNoPowderWhenObserving(){
        var p=new PackingPlan(Mode.RUIN,false,Focus.WILD,0,0,3,false,false,false);
        var result=check(p,new Stock(12,1,0),empty);
        assertEquals(List.of("望远镜","普通书或书与笔"),result.tools());
        assertTrue(result.missing().empty());
        assertTrue(check(p,goal,loaded).ready());
        var all=new PackingPlan(Mode.RUIN,false,Focus.ALL,1,0,2,true,false,false);
        assertEquals(List.of("刷子","望远镜","普通书或书与笔"),check(all,none,empty).tools());
        assertEquals(goal,check(all,none,empty).missing());
    }
    @Test void potteryRequirementsClearWithTheRealSpecimen(){
        var field=new PackingPlan(Mode.RUIN,false,Focus.POTTERY,1,0,0,true,false,false);
        var home=new PackingPlan(Mode.RUIN,false,Focus.POTTERY,0,1,0,false,false,false);
        var stocked=new Stock(12,1,0);
        assertEquals(List.of("刷子","望远镜"),check(field,stocked,empty).tools());
        assertTrue(check(home,stocked,empty).ready());
        assertTrue(check(home,stocked,empty).summary(Mode.RUIN).isEmpty());
    }
    @Test void handLightIsNotImpliedByAStackOfLuminousBlocks(){
        var p=new PackingPlan(Mode.MINE,false,Focus.LIMBO,0,0,0,false,true,false);
        var report=DepartureCheck.assess(p,goal,goal,loaded,false,true,true,null,false);
        assertFalse(report.ready());
        assertTrue(report.missing().empty());
        assertTrue(report.summary(p.mode()).contains("手灯"));
        assertTrue(check(p,goal,loaded).ready());
    }
    @Test void markerRequiresAnyWornCombinationAndTheOrdinaryCompassOnlyWhenEnabled(){
        var p=plan(Mode.PATH,Focus.SITES);
        var r=DepartureCheck.assess(p,goal,goal,empty,false,true,false,null,false);
        assertEquals(List.of("望远镜","普通指南针","记回程需穿戴任一观测组合"),r.tools());
        assertTrue(DepartureCheck.assess(p,goal,goal,loaded,false,true,true,null,false).ready());
        assertTrue(check(p,goal,empty).ready());
        var noPowder=DepartureCheck.assess(plan(Mode.MINE,Focus.ALL),new Stock(12,1,0),goal,empty,false,false,false,null,false);
        assertTrue(noPowder.ready());
    }
    @Test void spareAirOceanStoneAndPotionsNeverReplaceTheWornAirCheck(){
        var p=plan(Mode.DIVE,Focus.WILD);
        var good=new Gauge(1,21,100,0);
        for(var b:List.of(new Breathing(false,true,false,good,good,true),
                new Breathing(true,false,true,good,good,true),new Breathing(true,true,false,Gauge.EMPTY,good,true),
                new Breathing(true,true,false,new Gauge(1,0,100,0),good,true),
                new Breathing(true,true,false,new Gauge(1,20,100,0),good,true),
                new Breathing(true,true,false,good.unknown(),good,true))){
            var r=DepartureCheck.assess(p,goal,goal,loaded,false,true,true,b,false);
            assertFalse(r.ready());
            assertFalse(r.air().isEmpty());
            assertTrue(r.missing().empty());
        }
        assertFalse(check(p,goal,loaded).ready());
        assertTrue(DepartureCheck.assess(p,goal,goal,empty,false,true,false,
            new Breathing(true,true,false,good,Gauge.EMPTY,false),false).ready());
    }
    @Test void noAllClearForUnverifiableStackOrPage(){
        var p=new PackingPlan(Mode.MINE,false,Focus.ALL,0,0,0,false,false,true);
        assertFalse(check(p,goal,loaded).ready());
        assertFalse(DepartureCheck.assess(plan(Mode.MINE,Focus.ALL),goal,goal,loaded,true,true,true,null,true).ready());
        assertTrue(check(plan(Mode.DIVE,Focus.ALL),none,loaded).summary(Mode.DIVE).contains("水下照明"));
    }
    @Test void onlyValidRouteAndFocusCombinationsAreExposed(){
        var d=new CommandDispatcher<CommandSourceStack>();
        d.register(DepartureDesk.commands());
        assertNotNull(d.parse("trip check",(CommandSourceStack)null).getContext().getCommand());
        for(var m:Mode.values())for(boolean longer:List.of(false,true)){
            var base=TripCrew.key(m,longer)+" check";
            assertNotNull(d.parse(base,(CommandSourceStack)null).getContext().getCommand());
            for(var f:Focus.values()){
                var parsed=d.parse(base+" "+f.key(),(CommandSourceStack)null);
                assertEquals(f.available(m,true,true,true),!parsed.getReader().canRead());
                if(!parsed.getReader().canRead())assertNotNull(parsed.getContext().getCommand());
            }
        }
        for(String s:List.of("trip check full","trip check wild","trip ruin check pottery refill"))
            assertTrue(d.parse(s,(CommandSourceStack)null).getReader().canRead());
    }
}
