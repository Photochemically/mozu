package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.ReturnPlan.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.HaulPlan.unit;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.FieldKits.Mode;

class ReturnPlanTest {
    static final String TORCH="minecraft:torch",FOOD="minecraft:bread",ORE="minecraft:raw_iron";
    static final Set<Route> ALL=EnumSet.allOf(Route.class);
    static final WorkFloor EMPTY_ROOM=new WorkFloor(Map.of(),Set.of());
    static HaulPlan.Planner planner(Map<String,Integer> main,JourneyBook trip){
        var stock=new HashMap<Catalog.Bundle,Integer>();
        main.forEach((k,n)->stock.put(unit(k),n));
        return new HaulPlan.Planner(trip,Mode.PATH,stock,main);
    }
    static Stock stock(Map<String,Integer> bag){
        return new Stock(planner(bag,null).finish(),false,false,false,false,0,Set.of());
    }
    static WorkFloor room(String... ids){
        var blocks=new HashMap<At,Node>();
        int i=0;
        for(String key:ids)blocks.put(new At(i++,0,0),new Node(key,Power.UNKNOWN,0,""));
        return new WorkFloor(blocks,Set.of());
    }
    static Row row(Result result,String id){
        return result.rows().stream().filter(r->r.id().equals(id)).findFirst().orElseThrow();
    }
    @Test void unloggedFirstVisitHasThreeGroupsAndNoInventedGains(){
        var s=stock(Map.of(PIECES,9,FOOD,2,TORCH,3,FABRIC_ID,1,DARK,1,BRASS,2));
        var r=sort(s,ALL,room(BENCH));
        assertEquals(2,r.group(Group.NOW).size());
        assertEquals(2,r.group(Group.WORK).size());
        assertEquals(2,r.group(Group.KEEP).size());
        assertTrue(s.haul().gains().isEmpty()&&s.haul().returned().isEmpty());
        assertTrue(r.rows().stream().allMatch(k->k.gain()==0));
        assertEquals(Route.PILE,r.first().route());
        assertEquals(1,r.first().batches());
    }
    @Test void oneRecommendationPerInputAndNoAssumedIntermediateProducts(){
        var s=stock(Map.of(PIECES,23));
        var r=sort(s,ALL,room(BENCH,FURNACE));
        assertEquals(Route.PILE,r.first().route());
        assertEquals(2,r.first().batches());
        assertEquals(0,s.batches(Route.BLAST));
        assertEquals(23,s.free(PIECES));
        assertNull(sort(s,Set.of(Route.BLAST),room(BENCH,FURNACE)).first());
        assertNull(sort(stock(Map.of(PIECES,8)),ALL,room(BENCH)).first());
    }
    @Test void closedTripNeverCombinesOldStockAndNewGains(){
        var end=Map.of(PIECES,9);
        var trip=HaulPlanTest.trip(Mode.PATH,Map.of(PIECES,1),end);
        var haul=planner(Map.of(PIECES,14,FOOD,8),trip).finish();
        var last=sort(new Stock(haul,true,false,false,false,0,Set.of()),ALL,room(BENCH));
        assertNull(last.first());
        assertEquals(1,last.rows().size());
        assertEquals(8,row(last,PIECES).free());
        assertEquals(14,row(last,PIECES).held());
        var full=sort(new Stock(haul,false,false,false,false,0,Set.of()),ALL,room(BENCH));
        assertEquals(2,full.rows().size());
        assertEquals(1,full.first().batches());
        assertEquals(14,row(full,PIECES).free());
    }
    @Test void automaticSupplyAndUnloadedLootAreNotCountedAsGainsInHand(){
        var entry=HaulPlanTest.trip(Mode.PATH,Map.of(),Map.of(PIECES,9,TORCH,16));
        var trip=new JourneyBook(entry.owner(),entry.key(),entry.mode(),false,entry.start(),entry.end(),0,0,0,Map.of(TORCH,16));
        var haul=planner(Map.of(TORCH,16),trip).finish();
        var result=sort(new Stock(haul,true,false,false,false,0,Set.of()),ALL,room(BENCH));
        assertNull(result.first());
        assertEquals(1,result.rows().size());
        assertEquals(9,row(result,PIECES).gain());
        assertEquals(0,row(result,PIECES).held());
        assertEquals(Group.KEEP,row(result,PIECES).group());
    }
    @Test void toolsAndSamplesPrecedeBothMainAndSideIngredients(){
        var builder=planner(Map.of(FIBER,8,STICK,1,CLOTH_ID,1,PAPER,3),null);
        builder.sample(FIBER);
        builder.hold(PAPER,1,HaulPlan.Reason.CRAFT);
        var s=new Stock(builder.finish(),false,false,false,false,0,Set.of());
        var plan=sort(s,ALL,room(BENCH));
        assertEquals(Group.KEEP,row(plan,FIBER).group());
        assertEquals(7,s.free(FIBER));
        assertEquals(2,s.free(PAPER));
        assertNull(plan.first());
        assertEquals(1,stock(Map.of(CLOTH_ID,2,PAPER,5)).batches(Route.BOOK));
        assertEquals(2,stock(Map.of(FIBER,19,STICK,2)).batches(Route.FABRIC));
    }
    @Test void tracedCompanionsMustAlsoBeNetNew(){
        var cargo=Map.of(PAPER,3,CLOTH_ID,1);
        var trip=HaulPlanTest.trip(Mode.PATH,Map.of(PAPER,3),cargo);
        var haul=planner(cargo,trip).finish();
        assertEquals(0,new Stock(haul,true,false,false,false,0,Set.of()).batches(Route.BOOK));
        assertEquals(1,new Stock(haul,false,false,false,false,0,Set.of()).batches(Route.BOOK));
    }
    @Test void treasureEquipmentAndUnsupportedStacksCannotTurnIntoOrdinaryStock(){
        var cargo=Map.of("minecraft:enchanted_book",1,PIECES,9,GOGGLES,1,"other:pearl",3);
        var builder=new HaulPlan.Planner(null,Mode.PATH,Map.of(unit(PIECES),8),cargo);
        var plan=sort(new Stock(builder.finish(),false,false,false,false,0,Set.of(GOGGLES)),ALL,room(BENCH));
        assertEquals(Group.NOW,row(plan,GOGGLES).group());
        assertEquals(3,plan.group(Group.KEEP).size());
        assertEquals(8,row(plan,PIECES).free());
        assertNull(plan.first());
    }
    @Test void invalidJournalsStopAllBatchesAndSupplyGoalsProtectSharedMaterials(){
        var base=stock(Map.of(THREAD,16,PIECES,9));
        var bad=new Stock(base.haul(),false,false,true,false,0,Set.of());
        assertNull(sort(bad,ALL,room(LOOM,BENCH)).first());
        var goal=new Stock(base.haul(),false,true,false,false,0,Set.of());
        assertEquals(0,goal.free(THREAD));
        assertEquals(Route.PILE,sort(goal,ALL,room(LOOM,BENCH)).first().route());
        assertEquals(4,base.batches(Route.WEAVE));
    }
    @Test void poweredPressBeatsAbsentStationButDoesNotAlsoUseTheTable(){
        var b=stock(Map.of(PIECES,9));
        for(var power:Power.values()){
            var floor=new WorkFloor(Map.of(new At(2,0,0),new Node(RAM,power,0,""),
                new At(2,-2,0),new Node(BASIN,Power.UNKNOWN,0,"")),Set.of());
            var step=sort(b,ALL,floor).first();
            assertEquals(Route.COMPACT,step.route());
            assertEquals(power==Power.TURNING?Level.READY:Level.ADJUST,step.site().level());
            assertEquals("东2",step.site().pos().directions());
        }
        assertEquals(Route.PILE,sort(b,ALL,room(BENCH,RAM)).first().route());
    }
    @Test void absentCarriedAndUnverifiedStationsAreDistinct(){
        var b=stock(Map.of(ORE,4));
        assertEquals(Level.FIND,sort(b,ALL,EMPTY_ROOM).first().site().level());
        var carried=new WorkFloor(Map.of(),Set.of(FURNACE));
        assertEquals(Level.PLACE,sort(b,ALL,carried).first().site().level());
        var step=sort(b,ALL,room(FURNACE)).first();
        assertEquals(Route.IRON_FAST,step.route());
        assertEquals(Level.VERIFY,step.site().level());
        assertTrue(step.site().reason().contains("燃料"));
        assertEquals(Route.IRON,sort(b,Set.of(Route.IRON),room(FURNACE)).first().route());
    }
    @Test void fabricStacksAndHistoryAreIndependent(){
        var haul=stock(Map.of(FABRIC_ID,5,DARK,1)).haul();
        var split=sort(new Stock(haul,false,false,false,false,3,Set.of()),ALL,EMPTY_ROOM);
        assertTrue(row(split,FABRIC_ID).use().contains("合到同一格"));
        var complete=sort(new Stock(haul,false,false,false,false,4,Set.of()),ALL,EMPTY_ROOM);
        assertTrue(row(complete,FABRIC_ID).use().contains("另留暗金属锭"));
        var registered=sort(new Stock(haul,false,false,false,true,0,Set.of()),ALL,EMPTY_ROOM);
        assertFalse(row(registered,FABRIC_ID).use().contains("四块"));
    }
    @Test void oneShortageUsesOnlyVerifiedRoutesAndNeverCompetesWithAReadyBatch(){
        var b=stock(Map.of(PIECES,8,THREAD,2));
        var plan=sort(b,ALL,EMPTY_ROOM);
        assertEquals(Route.PILE,plan.gap().route());
        assertEquals(1,plan.gap().primary());
        assertEquals(2,sort(b,Set.of(Route.PRESS),EMPTY_ROOM).gap().missing());
        assertNull(sort(b,Set.of(),EMPTY_ROOM).gap());
        assertNull(sort(stock(Map.of(THREAD,3,PIECES,9)),ALL,room(BENCH)).gap());
        assertEquals(2,sort(stock(Map.of(CLOTH_ID,2,PAPER,1)),ALL,EMPTY_ROOM).gap().extra());
    }
    @Test void reservedMealAndLightingInputsStayUnavailable(){
        var b=planner(Map.of(FOOD,3,TORCH,8,FIBER,8,STICK,1),null);
        b.hold(FOOD,3,HaulPlan.Reason.MEAL);
        b.hold(TORCH,8,HaulPlan.Reason.LIGHT);
        b.hold(STICK,1,HaulPlan.Reason.LIGHT);
        var current=new Stock(b.finish(),false,false,false,false,0,Set.of());
        var result=sort(current,ALL,room(BENCH));
        assertTrue(result.group(Group.NOW).isEmpty());
        assertEquals(0,current.free(STICK));
        assertTrue(row(result,TORCH).use().contains("照明"));
        assertTrue(row(result,FOOD).use().contains("口粮"));
        assertEquals(1,result.gap().extra());
        assertNull(result.first());
    }
    @Test void emptyAndUnclassifiedItemsNeverUnlockRecipes(){
        assertTrue(sort(stock(Map.of()),ALL,EMPTY_ROOM).rows().isEmpty());
        var plan=sort(stock(Map.of("other:pieceofdarkmetal",9,"other:raw_iron",5)),ALL,room(BENCH));
        assertNull(plan.first());
        assertEquals(2,plan.group(Group.KEEP).size());
    }
}
