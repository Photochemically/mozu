package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.PasturePlan.Herd;
import static dev.expedition.exchange.StationPlan.Job;
import static dev.expedition.exchange.StationPlanTest.*;
import static dev.expedition.exchange.TaskStock.*;
import static dev.expedition.exchange.DepotPlanTest.goods;

class BatchPlanTest {
    static BatchPlan list(String s){return BatchPlan.parse(s,4);}
    static void apply(DepotTask task,StationPlan p){
        if(task.purpose().order())task.order(p,r->true);
        else if(task.purpose().job==Job.SHOP)p.build(task.pieces(task.palette(p)),BENCH);
        else if(task.purpose()==DepotTask.Purpose.HERD)p.farm(Map.of(Herd.CHICKEN,PAIR,Herd.COW,PAIR),c->true);
        else fail("unexpected task");
    }
    static BatchPlan.Bill plan(String words,Map<String,Integer> stock){
        return list(words).run(stock,Map.of(),BatchPlanTest::apply);
    }
    @Test void policyAndOptionalConfiguration() throws Exception {
        var original=CatalogTest.read("batch_lists","batches");
        assertEquals(4,BatchPlan.read(original));
        assertEquals(0,new Catalog.Load(Catalog.EMPTY,List.of()).batchLimit());
        for(int n:List.of(-1,0,1,2,3,5)){
            var data=original.deepCopy();
            data.getAsJsonArray("batches").get(0).getAsJsonObject().addProperty("limit",n);
            var load=Catalog.load(k->k.equals("batches")?data:null,k->k.equals("batches"),(k,e)->{});
            assertEquals(n==2 || n==3?n:0,load.batchLimit());
        }
        assertThrows(IllegalArgumentException.class,()->BatchPlan.parse("study berries herd",2));
    }
    @Test void editLinksAreCompleteStableAndUnambiguous(){
        for(var kind:DepotTask.Purpose.values())if(kind!=DepotTask.Purpose.TRIP){
            var task=new DepotTask(kind);
            assertEquals(task,BatchPlan.parseOne(BatchPlan.token(task)));
        }
        for(var mode:FieldKits.Mode.values())for(boolean longer:List.of(false,true)){
            var task=DepotTask.travel(new StationTrip(mode,longer));
            assertEquals(task,BatchPlan.parseOne(BatchPlan.token(task)));
        }
        var a=list("engineer.2 room.light_blue dive.long herd");
        var b=a.first(2).remove(3).set(BatchPlan.parseOne("engineer"));
        assertEquals("dive.long engineer room.light_blue",b.text());
        assertEquals(a,list(a.text()));
        assertTrue(a.accepts(HUB));
        assertFalse(a.accepts(Job.SHOP.address));
        assertTrue(list("bed carpet frame candle").accepts(Job.SHOP.address));
        for(var s:List.of(""," ","herd.2","apple.1","seeds.3","apple.2 apple","room.red bed","room candle",
                "room.red carpet.blue","frame room","dive mine","dive dive.long","study.long","bed.","bed.pink.2",
                "bed.RED","study engineer herd apple seeds","bed /mozu"," ".repeat(97)+"herd"))
            assertThrows(IllegalArgumentException.class,()->list(s),s);
    }
    @Test void prioritySwapsScarceCombAndFinishedCandlesFreeIt(){
        var stock=Map.of(COMB,2,MC+"string",1);
        var a=plan("candle outfitter",stock);
        assertEquals(1,made(a.lines().get(0).row(),MC+"candle"));
        assertEquals(1,a.lines().get(1).row().missing.get(COMB));
        var b=plan("outfitter candle",stock);
        assertEquals(2,b.lines().get(0).loose().get(COMB));
        assertEquals(1,b.lines().get(1).row().missing.get(COMB));
        assertEquals(0,made(b.lines().get(1).row(),MC+"candle"));
        var c=plan("candle outfitter",Map.of(COMB,2,MC+"candle",1));
        assertFalse(c.needs(false).containsKey(COMB));
    }
    @Test void commonSeedFloorIsQuotedOnceEvenWhenEmptyOrPartlyRestocked(){
        for(int n=0;n<33;n++)for(String s:List.of("seeds herd","herd seeds")){
            var bill=plan(s,n==0?Map.of():Map.of(S,n));
            assertEquals(Math.min(n,22),bill.held().getOrDefault(S,0),s+" with "+n);
            assertEquals(Math.max(0,22-n),bill.needs(false).getOrDefault(S,0));
        }
    }
    @Test void onlyFinishedWorkAndUnusedInputsCanSupportTheNextTask(){
        var a=plan("herd engineer",Map.of(H,1));
        assertEquals(9,made(a.lines().get(0).row(),W));
        assertEquals(0,made(a.lines().get(1).row(),BREAD));
        var b=plan("herd engineer",Map.of(W,5));
        assertEquals(2,b.lines().get(0).loose().get(W));
        assertEquals(3,b.lines().get(1).loose().get(W));
        assertEquals(1,made(b.lines().get(1).row(),BREAD));
        assertEquals(3,b.needs(false).get(BREAD));
        assertFalse(b.needs(true).containsKey(BREAD));
        assertFalse(b.needs(false).containsKey(W));
    }
    @Test void sharedStockIsDebitedAfterOnlyTheCorrectStationsParcels(){
        var order=list("outfitter candle");
        var bill=order.run(Map.of(COMB,1),Map.of(Job.KITCHEN,Map.of(COMB,2)),BatchPlanTest::apply);
        assertEquals(Map.of(COMB,2),bill.lines().get(0).boxed());
        assertEquals(Map.of(COMB,1),bill.lines().get(1).loose());
        assertEquals(Map.of(),bill.remaining());
        var extra=order.run(Map.of(),Map.of(Job.KITCHEN,Map.of(COMB,3)),BatchPlanTest::apply);
        assertEquals(1,extra.needs(false).get(COMB));
        var same=list("engineer outfitter").run(Map.of(),Map.of(Job.KITCHEN,Map.of(W,3)),BatchPlanTest::apply);
        assertEquals(3,same.lines().get(0).boxed().get(W));
        assertTrue(same.lines().get(1).boxed().isEmpty());
    }
    @Test void conflictingFragmentsAcrossAddressesCannotBeRescuedByFiltering(){
        var selection=list("candle outfitter");
        var part=new Part(4,1,2);
        var items=Map.of(COMB,1);
        var boxes=List.of(new Parcel(1,Job.KITCHEN.address,part,items),new Parcel(27,Job.SHOP.address,part,items),
            new Parcel(28,Job.SHOP.address,new Part(4,1,3),items),new Parcel(29,HUB,null,items));
        var all=count(selection.jobs(),boxes);
        assertEquals(2,all.conflicts());
        assertEquals(1,all.ignored());
        assertEquals(items,all.sealed());
        assertEquals(Map.of(),count(Job.KITCHEN,boxes).sealed());
        assertEquals(items,count(Job.SHOP,boxes).sealed());
    }
    @Test void paletteResolvedBeforeComparingForecastsAndNoDuplicateReplenishment(){
        var tasks=list("bed carpet");
        var b=tasks.run(Map.of(),Map.of(Job.SHOP,Map.of(RED,5)),BatchPlanTest::apply);
        assertEquals("bed.red carpet.red",b.resolved().text());
        var old=b.resolved().run(Map.of(),Map.of(),BatchPlanTest::apply);
        assertEquals(5,old.needs(false).get(RED));
        assertFalse(b.needs(false).containsKey(RED));
        var open=b.resolved().run(Map.of(RED,5),Map.of(),BatchPlanTest::apply);
        assertEquals(b.needs(false),open.needs(false));
        assertEquals(5,open.held().get(RED));
    }
    @Test void handPackingSharesKeepFloorBatchCapAndOneRemainingSlot(){
        var bill=plan("herd engineer",Map.of());
        var goods=List.of(new Good(W,2),new Good(BREAD,1));
        var bag=new DepotPlanTest.Bag().put(27,goods(W,5)).put(28,goods(BREAD,8));
        var snapshot=List.copyOf(bag.slots);
        assertEquals(Map.of(W,2,BREAD,2),bill.topUp(goods,snapshot,4,false));
        assertEquals(Map.of(W,3),bill.topUp(goods,snapshot,64,true));
        assertEquals(snapshot,bag.slots);
        for(int i=0;i<26;i++)bag.put(i,goods(S,64));
        assertEquals(Map.of(W,2),bill.topUp(goods,bag.slots,64,false));
        assertEquals(Map.of(BREAD,4),plan("engineer herd",Map.of()).topUp(goods,bag.slots,64,false));
        assertTrue(bag.writes.isEmpty());
    }
    @Test void historySeparatesPlayerOrderBarrelIdentityAndTimeout(){
        var history=new History();
        var target=new DepotTickets.Target("a",1,HUB,new Object());
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var list=list("outfitter candle");
        var goods=Map.of(COMB,1);
        assertNull(history.compare(a,target,list,0,1,goods,goods));
        assertNull(history.compare(b,target,list,0,1,Map.of(),Map.of()));
        assertEquals(goods,history.compare(a,target,list,1,1,Map.of(),Map.of()).fewer());
        assertNull(history.compare(a,target,list.first(1),2,1,goods,goods));
        assertNull(history.compare(a,target,list.first(1),60002,1,goods,goods));
        assertNull(history.compare(a,new DepotTickets.Target("a",1,HUB,new Object()),list.first(1),60003,1,goods,goods));
    }
    @Test void activationIsOnePlayerOneBarrelOneClick(){
        var tickets=new DepotTickets();
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var target=new DepotTickets.Target("a",1,HUB,new Object());
        var shop=new DepotTickets.Target("a",2,Job.SHOP.address,new Object());
        var list=list("candle outfitter");
        assertThrows(IllegalArgumentException.class,()->tickets.inspect(a,shop,0,30,StationTrip.AUTO,null,list));
        assertThrows(IllegalArgumentException.class,()->tickets.inspect(a,target,0,30,StationTrip.AUTO,list.tasks().get(0),list));
        tickets.inspect(a,target,0,30,StationTrip.AUTO,null,list);
        tickets.click(a,target,1,2);
        assertNull(tickets.claim(b,"a",2,2));
        assertEquals(list,assertInstanceOf(DepotTickets.Inspection.class,tickets.claim(a,"a",2,2)).batch());
        assertNull(tickets.claim(a,"a",2,2));
    }
    private static final StationPlan.Craft STUDY=new StationPlan.Craft(){
        public boolean known(RoomPlan.Piece part){return true;}
        public boolean accepts(RoomPlan.Piece part,int i,String id){return BENCH.accepts(part,i,id);}
        public Set<BookBinding.Route> bindings(){return EnumSet.allOf(BookBinding.Route.class);}
    };
    private static void tripAndStudy(DepotTask task,StationPlan plan){
        if(task.purpose()==DepotTask.Purpose.TRIP){
            var trip=task.trip();
            trip.apply(plan,new JourneyBook.Stock(0,1,0),NONE,ProvisionOrderTest.active(trip.mode()),true);
        }else if(task.purpose()==DepotTask.Purpose.STUDY)plan.build(task.pieces("white"),STUDY);
        else apply(task,plan);
    }
    @Test void expeditionFoodIsNotAReserveForLaterOrders(){
        for(var pair:List.of("mine engineer","dive berries")){
            var ration=pair.startsWith("mine")?FieldRation.MINE:FieldRation.DIVE;
            String base=ration.base().input();
            var stock=Map.of(base,1,ration.hand,1,FieldRation.WRAP,1);
            var bill=list(pair).run(stock,Map.of(),BatchPlanTest::tripAndStudy);
            assertEquals(1,bill.lines().get(0).loose().get(base));
            assertEquals(ration==FieldRation.MINE?4:12,bill.needs(false).get(base));
        }
    }
    @Test void existingBooksAndDryStockBeforePulpAndOneCoverPerBook(){
        var goods=Map.of(BookBinding.BOOK,1,BookBinding.PAPER,6,CREATE+"cardboard",1,IE+"hemp_fabric",1,
            MC+"leather",1,MC+"oak_planks",16,MC+"oak_slab",3,FieldRation.WRAP,4);
        var bill=list("study").run(goods,Map.of(),BatchPlanTest::tripAndStudy);
        var row=bill.lines().get(0).row();
        assertEquals(2,made(row,BookBinding.BOOK));
        assertEquals(1,made(row,MC+"bookshelf"));
        assertEquals(Map.of(MC+"leather",1,FieldRation.WRAP,4),bill.remaining());
        assertTrue(bill.needs(false).isEmpty());
        var furnished=list("study").run(Map.of(MC+"bookshelf",1,BookBinding.PAPER,9,MC+"leather",3),Map.of(),BatchPlanTest::tripAndStudy);
        assertEquals(9,furnished.remaining().get(BookBinding.PAPER));
        assertEquals(3,furnished.remaining().get(MC+"leather"));
    }
    @Test void conditionalPulpCannotAlsoWrapFieldRations(){
        var food=FieldRation.MINE;
        var stock=Map.of(MC+"book",2,MC+"paper",1,CREATE+"cardboard",1,food.food,1,food.hand,1,FieldRation.WRAP,4);
        var bill=list("study mine").run(stock,Map.of(),BatchPlanTest::tripAndStudy);
        var shelf=bill.lines().get(0).row();
        assertEquals(1,shelf.missing.get(MC+"book"));
        assertEquals(0,made(shelf,MC+"book"));
        assertEquals(4,shelf.held.get(FieldRation.WRAP));
        assertTrue(shelf.notes.stream().anyMatch(n->n.contains("1000 mB")));
        assertFalse(bill.needs(true).containsKey(MC+"paper"));
        assertEquals(1,bill.needs(false).get(food.item));
        var firstTrip=list("mine study").run(stock,Map.of(),BatchPlanTest::tripAndStudy);
        assertEquals(1,made(firstTrip.lines().get(0).row(),food.item));
        assertEquals(2,firstTrip.needs(true).get(MC+"paper"));
        assertEquals(3,firstTrip.remaining().get(FieldRation.WRAP));
    }
    @Test void fibreKindsNeverMixAndAbsentRecipesClaimNothing(){
        var invalid=Map.of(IE+"dust_wood",3,SG+"flax_fiber",3,FieldRation.WRAP,3,MC+"paper",2);
        var bill=list("study").run(invalid,Map.of(),BatchPlanTest::tripAndStudy);
        assertEquals(7,bill.needs(true).get(MC+"paper"));
        assertEquals(3,bill.needs(true).get(CREATE+"cardboard"));
        assertEquals(3,bill.remaining().size());
        assertEquals(invalid,plan("study",invalid).remaining());
        var wet=list("study").run(Map.of(IE+"dust_wood",4,SG+"flax_fiber",8,FieldRation.WRAP,8),Map.of(),BatchPlanTest::tripAndStudy);
        assertTrue(wet.lines().get(0).row().notes.stream().anyMatch(n->n.contains("5000 mB") && n.contains("余 1")));
        assertEquals(Map.of(),wet.remaining());
    }
    @Test void randomizedConservationAcrossStationsAndTwoPhysicalSources(){
        var random=new Random(7200);
        var names=new ArrayList<>(List.of("herd","outfitter","engineer","candle"));
        for(int i=0;i<250;i++){
            Collections.shuffle(names,random);
            var loose=Map.of(W,1+random.nextInt(40),COMB,1+random.nextInt(5),S,1+random.nextInt(16));
            var parcels=Map.of(Job.KITCHEN,Map.of(W,1+random.nextInt(16),COMB,1+random.nextInt(3)));
            var bill=list(String.join(" ",names)).run(loose,parcels,BatchPlanTest::apply);
            var sum=new HashMap<>(bill.remaining());
            bill.held().forEach((id,n)->sum.merge(id,n,Integer::sum));
            assertEquals(loose,sum);
            var used=new HashMap<String,Integer>();
            for(var line:bill.lines()){
                if(line.row().job!=Job.KITCHEN)assertTrue(line.boxed().isEmpty());
                var taken=new HashMap<>(line.loose());
                line.boxed().forEach((id,n)->{used.merge(id,n,Integer::sum);taken.merge(id,n,Integer::sum);});
                assertEquals(line.row().held,taken);
            }
            used.forEach((id,n)->assertTrue(n<=parcels.get(Job.KITCHEN).get(id)));
        }
    }
}
