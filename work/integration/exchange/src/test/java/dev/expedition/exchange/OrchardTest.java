package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.OrchardPlan.*;
import static dev.expedition.exchange.MarketGoods.*;
import static dev.expedition.exchange.MarketVisits.Goal;
import static dev.expedition.exchange.DepotRules.MC;

class OrchardTest {
    static final String BOARD=MC+"oak_planks",BOOK=MC+"book",SHELF=MC+"bookshelf",RAW=MC+"oak_log",BARE=MC+"stripped_oak_log";
    static final Cut BOTH=new Cut(true,1600,true);
    static Offer sale(int slot,String product,int price,int count,int left){
        return new Offer(slot,EM,price,price,"",0,product,count,left,8);
    }
    @Test void actualManifestAndPrerequisites() throws Exception {
        var spec=CatalogTest.read("field_orchard","orchard");
        var inputs=Map.of("orchard",spec,"market",CatalogTest.read("field_market","market"),
            "care",CatalogTest.read("field_care","care"),"brewing",CatalogTest.read("field_brewing","brewing"));
        assertTrue(Catalog.load(inputs::get,inputs::containsKey,(k,e)->fail(e)).orchard());
        var noMarket=Catalog.load(k->k.equals("orchard")?spec:null,"orchard"::equals,(k,e)->{});
        assertFalse(noMarket.orchard());
        assertEquals(List.of("orchard"),noMarket.invalid());
        for(String field:List.of("oak","dark","apples","other")){
            var changed=spec.deepCopy();
            changed.getAsJsonArray("orchard").get(0).getAsJsonObject().addProperty(field,2);
            assertThrows(IllegalArgumentException.class,()->OrchardPlan.read(changed));
        }
    }
    @Test void plantingIsExclusiveAndDoesNotPredictFruit(){
        assertEquals("market orchard",Goal.trees(false).key());
        assertEquals("market orchard glass",Goal.trees(true).key());
        for(boolean glass:List.of(false,true)){
            var kitchen=Goal.trees(glass,true);
            assertEquals(Goal.trees(glass).key()+" kitchen",kitchen.key());
            assertTrue(kitchen.orchard() && kitchen.kitchen());
            assertEquals(glass,kitchen.glass());
        }
        var bag=Map.of(OAK,1,DARK,1,SOIL,1,EM,1);
        var yard=order(false,true).reserve(bag);
        assertEquals(Map.of(APPLE,4,DARK,3),yard.shortfall());
        assertEquals(1,yard.free().get(SOIL));
        assertEquals(Map.of(APPLE,4,SOIL,1),order(true,true).reserve(bag).shortfall());
        assertEquals(4,order(false,true).reserve(Map.of(APPLE,8)).free().get(APPLE));
    }
    @Test void doNotSpendProcessingFeeOrAdvanceReceipts(){
        var sale=new Offer(1,MC+"wheat",20,20,"",0,EM,1,7,16);
        var fruit=sale(2,APPLE,1,4,8);
        var order=order(false,true);
        var q=MarketPlan.quote(order,Map.of(EM,1,MC+"wheat",20),Shop.FARM,List.of(sale,fruit));
        assertEquals(1,q.income());assertEquals(0,q.spent());
        assertEquals(4,q.after().shortfall().get(APPLE));
        var bought=MarketPlan.quote(order,Map.of(EM,3),Shop.FARM,List.of(fruit,fruit));
        assertEquals(1,bought.spent());
        assertEquals(1,bought.rows().size());
        assertFalse(bought.after().shortfall().containsKey(APPLE));
        assertEquals(1,MarketPlan.quote(order(false,false),Map.of(EM,1),Shop.FARM,List.of(fruit)).spent());
    }
    @Test void nurseryPurchasesAreLimitedByTheActualMenu(){
        var sales=List.of(sale(1,DARK,5,1,2),sale(2,OAK,5,1,0));
        var q=MarketPlan.quote(order(false,true),Map.of(EM,21),Shop.ROAD,sales);
        assertEquals(10,q.spent());assertEquals(2,q.after().shortfall().get(DARK));
        assertEquals(1,q.after().shortfall().get(OAK));
        assertEquals(5,MarketPlan.quote(order(true,true),Map.of(EM,21),Shop.ROAD,sales).spent());
        assertFalse(sales.get(0).known(Shop.FARM));
        assertFalse(sale(3,MC+"spruce_sapling",5,1,3).known(Shop.ROAD));
    }
    @Test void pricesAndReceiptsUseTheSameFilter(){
        var seed=sale(1,DARK,5,1,2);
        assertTrue(Goal.trees(false).relevant(Shop.ROAD,seed));
        assertFalse(Goal.shore(false).relevant(Shop.ROAD,seed));
        assertFalse(Goal.trees(true).relevant(Shop.ROAD,sale(2,MC+"kelp",3,1,1)));
        assertFalse(Goal.trees(true).relevant(Shop.FARM,seed));
    }
    @Test void partialNurseryKeepsDryStockWithoutCreditingUnmixedFertilizer(){
        var bag=Map.of(OAK,1,DARK,4,FERT,1,DUST,3,FLESH,1);
        var p=new StationPlan(bag);
        nursery(p,true);
        var r=p.rows.get(0);
        assertEquals(Map.of(FERT,1),r.missing);
        assertEquals(Map.of(MEAL,2),r.alternative);
        assertEquals(1,p.left(DUST));
        assertEquals(1,r.held.get(FERT));
        StationPlanTest.conserved(bag,p);
        var without=new StationPlan(bag);
        nursery(without,false);
        assertTrue(without.rows.get(0).alternative.isEmpty());assertEquals(3,without.left(DUST));
    }
    @Test void oneStripAndOneCutPerLogEvenWithMixedSpecies(){
        assertEquals(16,LOGS.size());
        for(var name:TREES){
            var raw=new Log(name,false);var bare=new Log(name,true);
            var stock=Map.of(raw.input(),3,bare.input(),2);
            var routes=Map.of(raw,BOTH,bare,new Cut(true,800,false));
            assertEquals(new Yield(5,30,8,6400,0),yieldFor(stock,routes,true));
            assertEquals(new Yield(5,20,0,0,0),yieldFor(stock,routes,false));
            assertEquals(new Yield(3,18,6,4800,2),yieldFor(stock,Map.of(raw,BOTH),true));
        }
    }
    static final RoomPlan.Piece BOOKCASE=new DepotTask(DepotTask.Purpose.STUDY).pieces("").get(0);
    static StationPlan.Craft craft(Cut route){
        return new StationPlan.Craft(){
            public boolean known(RoomPlan.Piece piece){return true;}
            public boolean accepts(RoomPlan.Piece piece,int i,String id){return piece.grid().get(i).equals(id);}
            public boolean slabs(String species){return species.equals("oak");}
            public Cut cut(Log log){return route;}
            public Set<BookBinding.Route> bindings(){return Set.of(BookBinding.Route.HIDE,BookBinding.Route.WOOD);}
        };
    }
    @Test void cutOnlyEnoughPlanksAndRespectActualSpecies(){
        for(int plank=0;plank<=6;plank++)for(int logs=0;logs<=2;logs++){
            var bag=new HashMap<>(Map.of(BOOK,3,MC+"cherry_log",1));
            if(plank>0)bag.put(BOARD,plank);
            if(logs>0)bag.put(RAW,logs);
            var p=new StationPlan(bag);
            p.build(List.of(BOOKCASE),craft(BOTH));
            var r=p.rows.get(0);
            assertEquals(logs>0 || plank==6, r.missing.isEmpty());
            assertEquals(logs>0 && plank<6?1:0,r.held.getOrDefault(RAW,0));
            assertEquals(1,p.left(MC+"cherry_log"));
            assertEquals(logs>0 && plank<6?(plank>=2?4:6):0,StationPlanTest.made(r,BOARD));
            assertEquals(r.missing.isEmpty()?1:0,StationPlanTest.made(r,SHELF));
            StationPlanTest.conserved(bag,p);
        }
    }
    @Test void changedRecipesDoNotGiveFreeSheetsOrBoards(){
        var bag=Map.of(RAW,2,DUST,2,BOOK,2,MC+"leather",1);
        var p=new StationPlan(bag);
        p.build(List.of(BOOKCASE),craft(Cut.NONE));
        assertEquals(2,p.left(RAW));assertEquals(6,p.rows.get(0).missing.get(BOARD));
        p=new StationPlan(bag);
        p.build(List.of(BOOKCASE),craft(BOTH));
        var r=p.rows.get(0);
        assertEquals(2,p.left(DUST));
        assertEquals(3,r.alternative.get(MC+"paper"));
        assertEquals(0,StationPlanTest.made(r,SHELF));
        StationPlanTest.conserved(bag,p);
    }
    @Test void unavailableSawCanStillUseTwoBenchLogs(){
        var bag=Map.of(BARE,2,BOOK,3);
        var p=new StationPlan(bag);
        p.build(List.of(BOOKCASE),craft(new Cut(true,0,false)));
        var r=p.rows.get(0);
        assertEquals(8,StationPlanTest.made(r,BOARD));
        assertEquals(2,r.work.stream().mapToInt(StationPlan.Work::extra).sum());
        assertEquals(1,StationPlanTest.made(r,SHELF));
        StationPlanTest.conserved(bag,p);
    }
    @Test void sixMatchingSlabsCanShareOneCutWithOrdinaryBoardCells(){
        var shelf=new DepotTask(DepotTask.Purpose.STUDY).pieces("").get(1);
        var bag=Map.of(BOARD,3,BARE,1);
        var p=new StationPlan(bag);
        p.build(List.of(shelf),craft(BOTH));
        var r=p.rows.get(0);
        assertTrue(r.missing.isEmpty());
        assertEquals(6,StationPlanTest.made(r,BOARD));
        assertEquals(6,StationPlanTest.made(r,MC+"oak_slab"));
        assertEquals(3,r.work.get(1).extra());
        assertEquals(1,StationPlanTest.made(r,shelf.product()));
        StationPlanTest.conserved(bag,p);
    }
    @Test void noThreeMixedScrapsOrUnconfirmedRecipesForSlabs(){
        var shelf=new DepotTask(DepotTask.Purpose.STUDY).pieces("").get(1);
        var bag=Map.of(BOARD,8,MC+"birch_planks",1);
        var p=new StationPlan(bag);
        p.build(List.of(shelf),craft(BOTH));
        assertEquals(3,p.rows.get(0).missing.get(MC+"oak_slab"));
        assertEquals(2,p.left(BOARD));
        var hand=new StationPlan(Map.of(BOARD,9));
        hand.build(List.of(shelf),craft(Cut.NONE));
        assertEquals(1,StationPlanTest.made(hand.rows.get(0),shelf.product()));
        var disabled=new StationPlan(Map.of(BOARD,9));
        disabled.build(List.of(shelf),StationPlanTest.BENCH);
        assertEquals(3,disabled.rows.get(0).missing.get(MC+"oak_slab"));
    }
    @Test void priorityDecidesWhoGetsTheOnlyFourChips(){
        var bag=Map.of(DUST,4,BOOK,2,MC+"leather",1,MC+"paper",1,MEAL,4,FLESH,2);
        for(boolean first:List.of(true,false)){
            var bill=BatchPlan.parse(first?"nursery study":"study nursery",4).run(bag,Map.of(),(task,plan)->{
                if(task.purpose()==DepotTask.Purpose.NURSERY)nursery(plan,true);
                else plan.build(task.pieces(""),craft(BOTH));
            });
            assertEquals(4,bill.held().get(DUST));
            assertEquals(4,bill.lines().get(0).row().held.get(DUST));
            assertFalse(bill.lines().get(1).row().held.containsKey(DUST));
            assertEquals(first?2:0,bill.needs(true).getOrDefault(MC+"paper",0));
            assertEquals(first?0:4,bill.needs(true).getOrDefault(DUST,0));
        }
    }
}
