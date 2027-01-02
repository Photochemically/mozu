package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.FieldRation.WRAP;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.StationPlan.Job;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.DepotPlanTest.goods;

class WorkshopBatchTest {
    static final String STICK="minecraft:stick",FIBER="test:flax",SHEET="create:iron_sheet",PAPER="minecraft:paper";
    static final FieldRation FOOD=FieldRation.MINE;
    static final Stock ONE=new Stock(0,1,0),ZERO=ReturnOrder.NONE;
    static final StationTrip MINE=new StationTrip(Mode.MINE,false);
    static WorkshopBatch bench(String... pieces){
        return new WorkshopBatch(Set.of(pieces),EnumSet.allOf(MidRecipe.class),(key,id)->switch(key){
            case HEMP -> id.equals(WRAP)||id.equals(FIBER);
            case "#forge:rods/wooden" -> id.equals(STICK);
            case IRON -> id.equals(SHEET);
            case "#forge:stripped_wood" -> id.equals("minecraft:stripped_oak_wood");
            case "#forge:ingots/brass" -> id.equals("create:brass_ingot");
            default -> key.equals(id);
        });
    }
    static Map<String,Integer> shared(int n){
        return Map.of(WRAP,n,STICK,1,FOOD.food,1,FOOD.hand,1);
    }
    static BatchPlan.Bill bill(String words,WorkshopBatch kit,Map<String,Integer> stock,StationSupply pack){
        return BatchPlan.parse(words,4).run(stock,Map.of(),(task,p)->{
            if(task.purpose().workshop())kit.apply(p,task.purpose(),pack);
            else task.trip().apply(p,ONE,ZERO,ProvisionOrderTest.active(Mode.MINE),true,null,pack);
        });
    }
    @Test void explicitTasksRoundTripAndCannotBeDuplicated(){
        var words="drawing casing cloth tube";
        assertEquals(words,BatchPlan.parse(words,4).text());
        assertThrows(IllegalArgumentException.class,()->BatchPlan.parse("cloth cloth",4));
        assertThrows(IllegalArgumentException.class,()->BatchPlan.parse("tube.2",4));
        assertThrows(IllegalArgumentException.class,()->BatchPlan.parse("drawing.red",4));
        assertEquals("mine.long cloth",BatchPlan.parse("cloth mine.long",4).first(1).text());
    }
    @Test void eightFibersPayForClothOrAMealAndSevenHeldNeverBoth(){
        var jobs=bill("cloth mine",bench(),shared(8),null);
        var trip=bill("mine cloth",bench(),shared(8),null);
        assertEquals(CLOTH_ID,jobs.lines().get(0).row().work.get(0).product());
        assertEquals(1,jobs.lines().get(1).row().missing.get(FOOD.item));
        assertEquals(FOOD.item,trip.lines().get(0).row().work.get(0).product());
        assertEquals(Map.of(WRAP,1),trip.lines().get(1).row().alternative);
        assertEquals(8,jobs.held().get(WRAP));
        assertEquals(8,trip.held().get(WRAP));
        assertTrue(bill("mine cloth",bench(),shared(9),null).needs(false).isEmpty());
    }
    @Test void alternativeFiberPreservesTheExactWrap(){
        var stock=new LinkedHashMap<>(shared(1));
        stock.put(FIBER,8);
        var jobs=bill("cloth mine",bench(),stock,null);
        assertEquals(8,jobs.lines().get(0).row().held.get(FIBER));
        assertTrue(jobs.needs(false).isEmpty());
    }
    @Test void personalFirstPieceFreesAllEightFibersAndProductIsNotDrawnTwice(){
        var stock=new HashMap<>(shared(8));
        stock.put(CLOTH_ID,1);
        var before=bill("cloth mine",bench(),stock,null);
        assertEquals(Map.of(CLOTH_ID,1),before.lines().get(0).row().held);
        var after=bill("cloth mine",bench(CLOTH_ID),stock,null);
        assertEquals(Map.of(CLOTH_ID,1),after.lines().get(0).row().personal);
        assertFalse(after.held().containsKey(CLOTH_ID));
        assertEquals(1,after.held().get(WRAP));
        assertTrue(after.needs(false).isEmpty());
    }
    @Test void noRecipeCannotConsumeIngredientsAndNoPrefixShortcut(){
        var stock=Map.of(SHEET,1,POLISHED,1);
        assertTrue(bill("tube",WorkshopBatch.NONE,stock,null).held().isEmpty());
        assertTrue(bill("tube",bench(),stock,null).needs(false).isEmpty());
        assertEquals(Map.of(TUBE_ID,1),bill("tube",bench(),Map.of("test:iron_sheet",1,POLISHED,1),null).needs(false));
        assertTrue(bill("casing",bench(),Map.of("minecraft:stripped_oak_wood",1,"create:brass_ingot",1),null).needs(false).isEmpty());
        assertEquals(3,bill("drawing",bench(),Map.of(PAPER,6),null).held().get(PAPER));
        assertTrue(bill("drawing",bench(PRINT),Map.of(PAPER,6),null).held().isEmpty());
    }
    @Test void sealedShopGoodsOnlyAffectTheProjection(){
        var list=BatchPlan.parse("cloth mine",4);
        var after=list.run(shared(8),Map.of(Job.SHOP,Map.of(CLOTH_ID,1)),(task,p)->{
            if(task.purpose().workshop())bench().apply(p,task.purpose());
            else task.trip().apply(p,ONE,ZERO,ProvisionOrderTest.active(Mode.MINE),true);
        });
        assertEquals(Map.of(CLOTH_ID,1),after.lines().get(0).boxed());
        assertTrue(after.needs(false).isEmpty());
        assertFalse(bill("cloth mine",bench(),shared(8),null).needs(false).isEmpty());
    }
    @Test void personalProductionCannotBePickedOrTransferredAndFinishedStockWins(){
        var pack=new StationSupply(ONE,shared(1),Map.of());
        var job=bill("mine",bench(),Map.of(),pack).lines().get(0).row();
        assertEquals(ZERO,job.picked);
        assertEquals(ONE,job.packing.make());
        assertEquals(NextAdvice.StationStep.PACK,NextAdvice.station(List.of(job),false,0,0).step());
        assertTrue(job.held.isEmpty() && job.missing.isEmpty());
        var actual=bill("mine",bench(),Map.of(FOOD.item,1),pack).lines().get(0).row();
        assertEquals(ONE,actual.picked);
        assertEquals(ZERO,actual.packing.make());
        assertTrue(actual.packing.keep().isEmpty());
    }
    @Test void partialInputsDoNotCraftAcrossInventories(){
        var pack=new StationSupply(ONE,Map.of(WRAP,1),Map.of());
        var row=bill("mine",bench(),Map.of(FOOD.food,1,FOOD.hand,1),pack).lines().get(0).row();
        assertEquals(ZERO,row.packing.make());
        assertEquals(1,row.missing.get(FOOD.item));
        assertEquals(1,row.alternative.get(WRAP));
    }
    @Test void topUpKeepsPersonalInputsEvenIfTripComesLastAndPreservesTheLargerFloor(){
        var pack=new StationSupply(ONE,shared(1),Map.of(WRAP,1));
        var goods=List.of(new DepotRules.Good(WRAP,1));
        var cells=new DepotPlanTest.Bag().put(27,goods(WRAP,5)).slots;
        for(var words:List.of("mine cloth","cloth mine")){
            var jobs=bill(words,bench(),Map.of(),pack);
            assertEquals(Map.of(WRAP,3),jobs.topUp(goods,cells,64,true));
            assertEquals(Map.of(WRAP,1),jobs.topUp(List.of(new DepotRules.Good(WRAP,4)),cells,64,true));
            assertEquals(Map.of(),jobs.topUp(goods,cells,64,false));
        }
    }
    @Test void quickAlreadyDeductedThePersonalBatch(){
        var prepared=new StationSupply.Prepared(ONE,Map.of(WRAP,1),Map.of(WRAP,1));
        var match=new TransitDesk.Match(null,TravelRecord.Focus.ALL,ONE,null,prepared);
        var station=new StationPlan(Map.of());
        MINE.apply(station,new Stock(0,2,0),ZERO,ProvisionOrderTest.active(Mode.MINE),true,match);
        var row=station.rows.get(0);
        assertEquals(1,row.missing.get(FOOD.item));
        assertEquals(ONE,row.packing.make());
    }
    @Test void finishedGoodsComeBeforeBothRawInventories(){
        var pack=new StationSupply(ONE,shared(8),Map.of());
        var jobs=bill("cloth mine",bench(),Map.of(CLOTH_ID,1),pack);
        assertTrue(jobs.lines().get(0).row().inBag.isEmpty());
        assertEquals(ONE,jobs.lines().get(1).row().packing.make());
        var rows=jobs.lines().stream().map(BatchPlan.Line::row).toList();
        assertEquals(NextAdvice.StationStep.TAKE,NextAdvice.station(rows,false,0,0).step());
        assertEquals(NextAdvice.StationStep.UNPACK,NextAdvice.station(rows,true,0,0).step());
    }
    @Test void orderAlsoAppliesToThePlayersEightFibers(){
        var pack=new StationSupply(ONE,shared(8),Map.of());
        var first=bill("cloth mine",bench(),Map.of(),pack);
        assertEquals(8,first.lines().get(0).row().inBag.get(WRAP));
        assertEquals(ZERO,first.lines().get(1).row().packing.make());
        assertEquals(1,first.needs(false).get(FOOD.item));
        var other=bill("mine cloth",bench(),Map.of(),pack);
        assertEquals(ONE,other.lines().get(0).row().packing.make());
        assertEquals(7,other.lines().get(1).row().inBag.get(WRAP));
        assertEquals(Map.of(WRAP,1),other.lines().get(1).row().alternative);
        assertEquals(8,pack.free().get(WRAP));
    }
    @Test void splitBillNamesOnlyWhatMustLeaveTheBarrel(){
        var pack=new StationSupply(ONE,Map.of(WRAP,5,STICK,1),Map.of(WRAP,1)).reserveRepair(Map.of(WRAP,1));
        var job=bill("cloth",bench(),Map.of(WRAP,7),pack);
        var row=job.lines().get(0).row();
        assertEquals(Map.of(WRAP,4),job.held());
        assertEquals(Map.of(WRAP,4,STICK,1),row.inBag);
        assertEquals(6,StationPlan.protection(List.of(row)).get(WRAP));
        assertEquals(3,job.remaining().get(WRAP));
        assertTrue(row.missing.isEmpty());
    }
    @Test void sampleAndRepairFloorsAreSharedNotMultipliedAcrossRows(){
        var pack=new StationSupply(ONE,shared(2),Map.of(WRAP,1)).reserveRepair(Map.of(WRAP,1));
        var jobs=bill("mine cloth tube",bench(),Map.of(),pack);
        var rows=jobs.lines().stream().map(BatchPlan.Line::row).toList();
        assertEquals(3,StationPlan.protection(rows).get(WRAP));
        assertEquals(Map.of(WRAP,8),rows.get(1).alternative);
    }
    @Test void pressureShowsTheEarlierUserAndOnlyTheShortAmount(){
        var shop=bill("cloth mine",bench(),shared(8),null);
        assertEquals(List.of(new BatchPlan.Overlap(0,"麻布",WRAP,1)),shop.earlier(1));
        var pack=new StationSupply(ONE,shared(8),Map.of());
        var trip=bill("mine cloth",bench(),Map.of(),pack);
        assertEquals(List.of(new BatchPlan.Overlap(0,MINE.title(),WRAP,1)),trip.earlier(1));
        assertTrue(trip.earlier(0).isEmpty());
        assertTrue(bill("cloth mine",bench(CLOTH_ID),shared(8),null).earlier(1).isEmpty());
        assertTrue(bill("cloth mine",bench(),shared(9),null).earlier(1).isEmpty());
    }
    @Test void personalBatchOverrunIsNotANewLightDelivery(){
        var gap=new Stock(1,0,0);
        var pack=new StationSupply(gap,Map.of(STICK,1,"minecraft:coal",1),Map.of());
        var job=bill("mine",bench(),Map.of(),pack).lines().get(0).row();
        assertEquals(gap,job.packing.make());
        assertEquals(ZERO,job.picked);
        assertEquals(1,job.packing.ingredients().get(STICK));
        assertTrue(job.work.isEmpty());
    }
    @Test void everyFiberIsEitherSpentOnceOrUnassignedAcrossBothInventories(){
        for(int n=1;n<=10;n++)for(int m=1;m<=10;m++)for(String words:List.of("cloth mine","mine cloth")){
            var pack=new StationSupply(ONE,shared(n),Map.of());
            var jobs=bill(words,bench(),shared(m),pack);
            int carried=0;
            for(var entry:jobs.lines()){
                var row=entry.row();
                carried+=row.inBag.getOrDefault(WRAP,0)+row.packing.ingredients().getOrDefault(WRAP,0);
            }
            int barrel=jobs.held().getOrDefault(WRAP,0);
            assertTrue(carried<=n && barrel<=m);
            assertEquals(Math.min(9,n+m),carried+barrel);
            assertEquals(n+m>=9,jobs.needs(false).isEmpty());
        }
    }
    @Test void draftPreservesChosenDistanceDoesNotGuessAndDropsFinishedGoals(){
        var active=new StationTrip(Mode.MINE,true);
        assertEquals(active,WorkshopFlow.selected(FOOD,active));
        assertNull(WorkshopFlow.selected(null,null));
        assertEquals(new StationTrip(Mode.DIVE,false),WorkshopFlow.selected(FieldRation.DIVE,active));
        var jobs=List.of(new MidPlan.Job(CASING,1,HAND,Map.of()),new MidPlan.Job(FOOD.item,1,HAND,Map.of()));
        var q=new MidPlan.Quote(MidPlan.Way.TRIP,jobs,Map.of(),Map.of(),Set.of(),List.of(),FOOD,1,3,WorkFloor.Level.READY);
        assertEquals("casing mine.long",WorkshopFlow.draft(q,active,4).text());
        assertEquals("casing",WorkshopFlow.draft(q,null,4).text());
        assertEquals(1,WorkshopFlow.shortAfter(2,2));
        assertEquals(0,WorkshopFlow.shortAfter(3,2));
        assertEquals(3,WorkshopFlow.shortAfter(1,3));
    }
}
