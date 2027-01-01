package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.SpendPlan.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.RepairRoster.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.ReturnPlanTest.planner;

class SpendPlanTest {
    static final String BAR="minecraft:iron_ingot",WOOD="minecraft:stripped_oak_log",BRASS=ReturnPlan.BRASS;
    static final Site BUILT=new Site("bench",Level.READY,new At(2,0,0),"");
    static Ledger ledger(Map<String,Integer> counts,Base base){
        return prepare(ReturnPlanTest.stock(counts),base);
    }
    static Choice choice(Lane lane,int priority,Map<String,Integer> cost){
        return new Choice(lane,lane.label,"",cost,BUILT,priority,"");
    }
    static Job damaged(String place,int damage){
        return new Job(place,100,damage,List.of(new Route(vanilla(Supply.plain(BAR),100,damage,0,64))));
    }
    @Test void advancementIsTemporaryAndNeedsOneStack(){
        var items=Map.of(DARK,1,FABRIC_ID,4,THREAD,3);
        var s=new ReturnPlan.Stock(planner(items,null).finish(),false,false,false,false,2,Set.of());
        var b=prepare(s,Base.PENDING);
        assertTrue(b.hasPair()&&b.split());
        assertEquals(0,b.left(DARK));
        assertEquals(0,b.left(FABRIC_ID));
        assertEquals(3,b.left(THREAD));
        var joined=new ReturnPlan.Stock(s.haul(),false,false,false,false,4,Set.of());
        assertFalse(prepare(joined,Base.PENDING).split());
        assertFalse(prepare(joined,Base.DONE).hasPair());
        assertEquals(items,prepare(joined,Base.DONE).free());
        assertEquals(items,prepare(s,Base.UNAVAILABLE).free());
    }
    @Test void reserveOnlyTheShortfallInWorldThread(){
        for(int f=0;f<=8;f++)for(int threads=1;threads<=20;threads++){
            var items=new HashMap<String,Integer>();
            if(f>0)items.put(FABRIC_ID,f);
            items.put(THREAD,threads);
            var b=ledger(items,Base.PENDING);
            assertEquals(Math.max(0,f-4),b.left(FABRIC_ID));
            assertEquals(Math.max(0,threads-4*Math.max(0,4-f)),b.left(THREAD));
        }
    }
    @Test void sampleCanAlsoCountForPossessionButCannotBeSpent(){
        var p=planner(Map.of(FABRIC_ID,5,DARK,2),null);
        p.sample(FABRIC_ID);
        p.sample(DARK);
        var s=new ReturnPlan.Stock(p.finish(),false,false,false,false,4,Set.of());
        var b=prepare(s,Base.PENDING);
        assertEquals(1,b.left(FABRIC_ID));
        assertEquals(3,b.held(FABRIC_ID,Hold.STUDY));
        assertEquals(1,b.held(FABRIC_ID,Hold.PACK));
        assertEquals(1,b.left(DARK));
        assertEquals(0,b.held(DARK,Hold.STUDY));
        assertEquals(4,prepare(s,Base.DONE).left(FABRIC_ID));
    }
    @Test void pinnedGoalAndTripCostsAreNeverDoubleCounted(){
        var p=planner(Map.of(FABRIC_ID,6,THREAD,12,BAR,2),null);
        p.hold(THREAD,3,HaulPlan.Reason.CRAFT);
        var b=prepare(new ReturnPlan.Stock(p.finish(),false,true,false,false,6,Set.of()),Base.PENDING);
        assertEquals(3,b.held(THREAD,Hold.PACK));
        assertEquals(9,b.held(THREAD,Hold.GOAL));
        assertEquals(0,b.held(THREAD,Hold.STUDY));
        assertEquals(0,b.left(FABRIC_ID));
        assertEquals(2,b.left(BAR));
    }
    @Test void noReceiptOrIncompleteInventoryMaySubstituteForCurrentStock(){
        var h=planner(Map.of(BAR,4),null).finish();
        for(boolean receipt:new boolean[]{true,false})
            assertThrows(IllegalArgumentException.class,()->prepare(
                new ReturnPlan.Stock(h,receipt,false,!receipt,false,0,Set.of()),Base.PENDING));
    }
    @Test void unpricedItemsAndGradesAreNotOrdinarySupplies(){
        var grade=new Catalog.Bundle(BAR,1,Weaves.Quality.S);
        var book=HaulPlan.unit("minecraft:enchanted_book");
        var h=new HaulPlan.Planner(null,FieldKits.Mode.PATH,
            Map.of(grade,6,book,1,HaulPlan.unit(BAR),2),Map.of(BAR,12,book.item(),1)).finish();
        var b=prepare(new ReturnPlan.Stock(h,false,false,false,false,0,Set.of()),Base.DONE);
        assertEquals(Map.of(BAR,2),b.free());
        assertEquals(0,b.left(book.item()));
    }
    @Test void onlyCriticalWearIsProtectedAndTheBoundaryIsInclusive(){
        var b=ledger(Map.of(BAR,9),Base.DONE);
        var plan=solve(List.of(damaged("a",79),damaged("b",80)),Map.of(Supply.plain(BAR),9));
        assertEquals(2,plan.ready());
        var net=b.care(plan);
        assertEquals(4,net.held(BAR,Hold.CARE));
        assertEquals(5,net.left(BAR));
        assertEquals(9,b.left(BAR));
    }
    @Test void partialNativeRepairsStayReservedWithoutPromisingFullDurability(){
        var b=ledger(Map.of(BAR,6),Base.DONE);
        var plan=solve(List.of(damaged("a",80),damaged("b",95)),Map.of(Supply.plain(BAR),6));
        assertEquals(1,plan.ready());
        assertEquals(2,plan.needs().get(Supply.plain(BAR)).missing());
        assertEquals(0,b.care(plan).left(BAR));
        assertEquals(6,b.care(plan).held(BAR,Hold.CARE));
        assertEquals(20,plan.rows().get(1).advised());
    }
    @Test void repairPlannerCannotTakeAlreadyReservedMaterial(){
        var p=planner(Map.of(BAR,5),null);
        p.hold(BAR,3,HaulPlan.Reason.TOOL);
        var b=prepare(new ReturnPlan.Stock(p.finish(),false,false,false,false,0,Set.of()),Base.DONE);
        assertThrows(IllegalArgumentException.class,()->b.care(solve(List.of(damaged("a",80)),Map.of(Supply.plain(BAR),5))));
        var plan=solve(List.of(damaged("a",80)),Map.of(Supply.plain(BAR),b.left(BAR)));
        assertEquals(2,b.care(plan).held(BAR,Hold.CARE));
        assertEquals(3,b.care(plan).held(BAR,Hold.PACK));
    }
    @Test void alternativeBillsShowOnlyNewlyUnaffordableChoices(){
        var cap=choice(Lane.GEAR,1,Map.of(BAR,5));
        var chest=choice(Lane.GEAR,1,Map.of(BAR,8));
        var bucket=choice(Lane.WORK,3,Map.of(BAR,3));
        var repair=choice(Lane.CARE,8,Map.of(BAR,1));
        var items=List.of(cap,chest,bucket,repair);
        assertEquals(List.of(bucket,repair),conflicts(ledger(Map.of(BAR,5),Base.DONE),items,cap));
        assertEquals(List.of(bucket),conflicts(ledger(Map.of(BAR,6),Base.DONE),items,cap));
        assertEquals(List.of(chest),conflicts(ledger(Map.of(BAR,8),Base.DONE),items,cap));
        assertTrue(conflicts(ledger(Map.of(BAR,4),Base.DONE),items,cap).isEmpty());
    }
    @Test void merchantCostIncludesSecondInputAndIsNeverPresentedAsCraftable(){
        var casing=choice(Lane.WORK,3,Map.of(BRASS,1,WOOD,1));
        var trade=choice(Lane.TRADE,1,Map.of(BRASS,2,MasterGoods.EM,5));
        var b=ledger(Map.of(BRASS,2,WOOD,3,MasterGoods.EM,5),Base.PENDING);
        assertEquals(1,trade.batches(b));
        assertTrue(casing.displaces(b,trade));
        assertFalse(trade.actionable(b));
        assertEquals(1,trade.shortage(ledger(Map.of(BRASS,2,MasterGoods.EM,4),Base.PENDING)));
        assertEquals(casing,rank(b,List.of(trade,casing)).get(0));
    }
    @Test void registrationAndTradingCompeteBeforeButNotAfterTheMilestone(){
        var b=Map.of(DARK,1,FABRIC_ID,5,MasterGoods.EM,16);
        var trade=choice(Lane.TRADE,4,Map.of(FABRIC_ID,3,MasterGoods.EM,16));
        assertEquals(2,trade.shortage(ledger(b,Base.PENDING)));
        assertTrue(trade.supplied(ledger(b,Base.DONE)));
    }
    @Test void studyCanCompeteForTheSameFabricAsEquipmentAndOrders(){
        var b=ledger(Map.of(FABRIC_ID,3,MasterGoods.ENDER,1,MasterGoods.STAR,1,MasterGoods.EM,16),Base.DONE);
        var pearl=choice(Lane.STUDY,2,Map.of(FABRIC_ID,1,MasterGoods.ENDER,1));
        var fiber=choice(Lane.STUDY,4,Map.of(FABRIC_ID,2,MasterGoods.STAR,1));
        var trade=choice(Lane.TRADE,3,Map.of(FABRIC_ID,3,MasterGoods.EM,16));
        assertEquals(List.of(trade),conflicts(b,List.of(pearl,fiber,trade),fiber));
        assertEquals(1,fiber.roomAfter(b,FABRIC_ID));
    }
    @Test void usableStationBeatsMissingOrStoppedFirstChoice(){
        var b=ledger(Map.of(BAR,8),Base.DONE);
        var ready=choice(Lane.WORK,5,Map.of(BAR,3));
        for(var level:Level.values())if(level!=Level.READY){
            var delayed=new Choice(Lane.GEAR,"","",Map.of(BAR,4),new Site("",level,null,""),1,"");
            assertEquals(ready,rank(b,List.of(delayed,ready)).get(0));
            assertFalse(delayed.actionable(b));
        }
    }
    @Test void avoidRecommendingABillAgainstProtectedMaterials(){
        var b=ledger(Map.of(DARK,1,"skin",4,BRASS,2),Base.PENDING);
        var plate=choice(Lane.GEAR,2,Map.of(DARK,5,"skin",4));
        var trade=choice(Lane.TRADE,3,Map.of(MasterGoods.EM,5,BRASS,2));
        assertTrue(recommend(b,rank(b,List.of(plate,trade))).isEmpty());
        var casing=choice(Lane.WORK,3,Map.of(BRASS,1,WOOD,1));
        assertEquals(casing,recommend(b,rank(b,List.of(plate,trade,casing))).orElseThrow());
    }
    @Test void aRealPossessionCheckCanReleaseSuppliesBeforeAnySpending(){
        var bag=Map.of(DARK,1,FABRIC_ID,4,BRASS,1,WOOD,1);
        var casing=choice(Lane.WORK,3,Map.of(BRASS,1,WOOD,1));
        assertTrue(recommend(ledger(bag,Base.PENDING),List.of(casing)).isEmpty());
        assertEquals(casing,recommend(ledger(bag,Base.DONE),List.of(casing)).orElseThrow());
    }
    @Test void steelUpgradeUsesTheActualNextRankAndSharesTheIngots(){
        var rule=new Tempering.Rule(DARK,"minecraft:protection",3,1,4);
        var q=rule.quote(1,3,0);
        assertEquals(2,q.units());
        assertEquals(11,q.cost());
        assertEquals(7,q.newPrior());
        var gear=choice(Lane.GEAR,3,Map.of(DARK,q.units()));
        var plate=choice(Lane.GEAR,9,Map.of(DARK,5,"skin",4));
        var b=ledger(Map.of(DARK,6,"skin",4),Base.DONE);
        assertTrue(gear.displaces(b,plate));
        assertNull(rule.quote(3,0,0));
        assertNull(rule.quote(2,28,0));
    }
    @Test void noZeroPriceOrMutableBill(){
        var cost=new HashMap<>(Map.of(BAR,1));
        var option=choice(Lane.GEAR,1,cost);
        cost.clear();
        assertEquals(Map.of(BAR,1),option.cost());
        assertThrows(IllegalArgumentException.class,()->choice(Lane.WORK,3,Map.of()));
        assertThrows(IllegalArgumentException.class,()->choice(Lane.WORK,3,Map.of(BAR,0)));
    }
}
