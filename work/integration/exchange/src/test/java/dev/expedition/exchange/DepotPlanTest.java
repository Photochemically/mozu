package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.DepotPlan.*;
import static dev.expedition.exchange.RefillPlan.Cell;
import static dev.expedition.exchange.RefillPlan.Kind;
import static dev.expedition.exchange.RefillPlan.Outcome;
import static dev.expedition.exchange.RefillPlan.Slots;

class DepotPlanTest {
    private static Catalog.Load config(){
        return new Catalog.Load(Catalog.EMPTY,List.of());
    }
    static final String A="minecraft:wheat",B="minecraft:carrot",C="minecraft:potato";
    static final List<Good> GOODS=List.of(new Good(A,8),new Good(B,4),new Good(C,2));
    static Cell goods(String id,int n){
        return n==0?Cell.EMPTY:new Cell(id,Kind.GOODS,n,64);
    }
    static class Bag implements Slots {
        final List<Cell> slots=new ArrayList<>(Collections.nCopies(54,Cell.EMPTY));
        final List<Integer> writes=new ArrayList<>();
        public Cell read(int i){return slots.get(i);}
        public void write(int i,Cell c){writes.add(i);slots.set(i,c);}
        Bag put(int i,Cell c){slots.set(i,c);return this;}
        List<Lot> offer(int cap){return quote(GOODS,slots.subList(27,54),cap);}
        int count(String id,int start,int end){
            return slots.subList(start,end).stream().filter(c->c.id().equals(id)).mapToInt(Cell::count).sum();
        }
    }

    @Test void loadCloseAndRejectBrokenOrOversizedSettings() throws Exception {
        var data=CatalogTest.read("base_depot","depot");
        var pack=Map.of("depot",data);
        var loaded=Catalog.load(pack::get,pack::containsKey,(name,error)->fail(error));
        assertEquals(new DepotRules(30,64),loaded.depot());
        assertFalse(config().depot().enabled());
        for(String field:List.of("seconds","capacity","route")){
            for(int n:List.of(0,-1,field.equals("seconds")?31:65)){
                var bad=data.deepCopy();
                bad.getAsJsonArray("depot").get(0).getAsJsonObject().addProperty(field,n);
                var state=Catalog.load(key->key.equals("depot")?bad:null,pack::containsKey,(key,error)->{});
                assertEquals(List.of("depot"),state.invalid());
                assertFalse(state.depot().enabled());
            }
        }
    }
    @Test void allGoodsAreExclusiveBoundedAndKnownToTheActivePack() throws Exception {
        var files=Map.of("rations",FieldRationTest.data(),
            "finds",FieldFindTest.config(),"departures",CatalogTest.read("field_departure","departures"));
        var loaded=Catalog.load(files::get,files::containsKey,(name,error)->fail(name,error));
        assertTrue(loaded.finds() && loaded.rations() && loaded.departure().enabled());
        var ids=new HashSet<String>();
        var stations=new HashSet<String>();
        for(var lane:Lane.values()){
            stations.add(lane.address);
            assertTrue(lane.accepts(HUB) && lane.accepts(lane.address));
            assertFalse(lane.accepts("*"));
            assertTrue(lane.stock(loaded).size()<=18);
            for(var g:lane.stock(loaded)){
                assertTrue(ids.add(g.id()),g.id());
                assertTrue(g.keep()>=PasturePlan.keep(g.id()));
                assertFalse(g.id().matches(".*(crate|filter|vault|chest|barrel|package|box|bucket|shulker|bundle).*"));
            }
        }
        assertEquals(4,stations.size());
        assertEquals(16,Lane.WOOL.stock(loaded).size());
        assertEquals(10,Lane.TRIP.stock(loaded).size());
        assertEquals(2,Lane.TRIP.stock(config()).size());
        assertEquals(9,Lane.WET.stock(loaded).size());
        for(var mode:FieldKits.Mode.values()){
            var t=loaded.departure().target(mode,true);
            var stock=new HashMap<String,Integer>();
            for(var l:List.of(Lane.TRIP,Lane.WET))for(var g:l.stock(loaded))stock.put(g.id(),g.keep());
            assertTrue(stock.get(FieldRation.valueOf(mode.name()).item)>=t.meals());
            assertTrue(stock.get(FieldFind.valueOf(mode.name()).item)>=t.powders());
            for(var light:DepartureLights.WET)assertTrue(stock.get(MC+light)>=t.lights());
        }
    }
    @Test void reservesCoverTwoOrdersAndLeaveSeedAndMeals(){
        var reserves=new HashMap<String,Integer>();
        for(var lane:Lane.values())for(var g:lane.stock(config()))reserves.put(g.id(),g.keep());
        for(var sale:FarmOrders.BASKETS)for(var charge:List.of(sale.support(),sale.goods()))
            assertTrue(reserves.get(charge.item())>=charge.count()*sale.uses()+FarmOrders.reserve(charge.item()),charge.item());
        for(var service:FarmOrders.SERVICES){
            var cost=service.input();
            assertTrue(reserves.get(cost.item())>=cost.count()*service.uses()+FarmOrders.reserve(cost.item()),cost.item());
        }
        assertEquals(8,reserves.get(MC+"wheat_seeds")-24-8);
        assertEquals(5,reserves.get(MC+"blue_wool"));
    }
    @Test void quoteUsesWholeInventoryAndFairCap(){
        var b=new Bag().put(27,goods(A,40)).put(28,goods(B,5)).put(29,goods(C,3)).put(30,goods(A,16));
        assertEquals(List.of(new Lot(A,56,8,3),new Lot(B,5,4,1),new Lot(C,3,2,1)),b.offer(5));
        assertThrows(IllegalArgumentException.class,()->b.offer(65));
        assertThrows(IllegalArgumentException.class,()->quote(GOODS,b.slots,32));
        assertThrows(IllegalArgumentException.class,()->quote(List.of(GOODS.get(0),GOODS.get(0)),b.slots.subList(27,54),1));
    }
    @Test void liveShortfallCannotBeReassignedOrExpanded(){
        var b=new Bag().put(27,goods(A,40)).put(28,goods(B,8));
        var lots=b.offer(64);
        b.put(27,goods(A,12)).put(28,goods(B,20)).put(34,goods(C,64));
        var plan=deliver(lots,b.slots);
        assertEquals(Map.of(A,4,B,4),plan.moved());
        assertEquals(28,plan.changed());
        assertEquals(Outcome.APPLIED,plan.apply(b));
        assertEquals(List.of(27,28,0,1),b.writes);
        assertEquals(Outcome.STALE,plan.apply(b));
        assertEquals(8,b.read(27).count());
        assertEquals(16,b.read(28).count());
        assertEquals(64,b.read(34).count());
    }
    @Test void fullBarrelMergesExistingStacksAndLeavesTheRest(){
        var b=new Bag().put(27,goods(A,18)).put(28,goods(B,12));
        Collections.fill(b.slots.subList(0,27),Cell.BLOCKED);
        b.put(26,goods(B,61));
        var r=deliver(b.offer(64),b.slots);
        assertEquals(15,r.blocked());
        assertEquals(3,r.delivered());
        assertEquals(Outcome.APPLIED,r.apply(b));
        assertEquals(64,b.read(26).count());
        assertEquals(9,b.read(28).count());
        assertEquals(18,b.read(27).count());
        assertTrue(deliver(b.offer(64),b.slots).edits().isEmpty());
    }
    @Test void secondOpenerUsesRemainingSpaceOnly(){
        var a=new Bag().put(27,goods(A,28));
        Collections.fill(a.slots.subList(0,27),Cell.BLOCKED);
        a.put(0,goods(A,40));
        var b=new Bag().put(27,goods(A,30));
        var q=b.offer(64);
        assertEquals(Outcome.APPLIED,deliver(a.offer(64),a.slots).apply(a));
        Collections.copy(b.slots,a.slots.subList(0,27));
        var r=deliver(q,b.slots);
        assertEquals(4,r.delivered());
        assertEquals(Outcome.APPLIED,r.apply(b));
        assertEquals(26,b.read(27).count());
        assertEquals(8,a.read(27).count());
    }
    @Test void rejectsChangedSlotsAndReversesEveryInterruptedWrite(){
        for(int failAt=1;failAt<=4;failAt++){
            int n=failAt;
            var b=new Bag(){
                public void write(int i,Cell c){
                    super.write(i,c);
                    if(writes.size()==n)throw new IllegalStateException();
                }
            };
            b.put(27,goods(A,12)).put(28,goods(B,9));
            var before=List.copyOf(b.slots);
            var r=deliver(b.offer(64),b.slots);
            assertEquals(Outcome.REVERTED,r.apply(b));
            assertEquals(before,b.slots);
            b.put(0,Cell.BLOCKED);
            assertEquals(Outcome.STALE,r.apply(b));
        }
    }
    @Test void unknownDestinationNeverRestoresSourceOnTopOfAnUnconfirmedDeposit(){
        var b=new Bag(){
            public void write(int i,Cell c){super.write(i,i==0?Cell.BLOCKED:c);}
        };
        b.put(27,goods(A,18));
        assertEquals(Outcome.REVIEW,deliver(b.offer(64),b.slots).apply(b));
        assertEquals(8,b.read(27).count());
    }
    @Test void randomInventoryConservesEveryItemAndProtectsReserves(){
        var random=new Random(69);
        for(int round=0;round<600;round++){
            var b=new Bag();
            for(int i=0;i<54;i++)b.put(i,switch(random.nextInt(6)){
                case 0 -> Cell.EMPTY;
                case 1 -> Cell.BLOCKED;
                case 2 -> new Cell("x",Kind.GOODS,random.nextInt(16)+1,16);
                default -> goods(GOODS.get(random.nextInt(3)).id(),1+random.nextInt(64));
            });
            int cap=1+random.nextInt(64);
            var quote=b.offer(cap);
            var original=List.copyOf(b.slots);
            var r=deliver(quote,b.slots);
            assertTrue(r.delivered()<=cap);
            assertEquals(Outcome.APPLIED,r.apply(b));
            for(int i=0;i<54;i++){
                var cell=original.get(i);
                if(cell==Cell.BLOCKED || cell.id().equals("x"))assertEquals(cell,b.read(i));
            }
            for(var row:quote){
                int diff=row.held()-b.count(row.id(),27,54);
                assertTrue(diff>=0 && diff<=row.send());
                assertEquals(diff,r.moved().getOrDefault(row.id(),0));
                assertEquals(diff,b.count(row.id(),0,27)-original.subList(0,27).stream()
                    .filter(c->c.id().equals(row.id())).mapToInt(Cell::count).sum());
            }
        }
    }
    @Test void intakeDoesNotReadUnrecognisedContentsOrCountWrongStationsAsSpace(){
        var bag=new Bag().put(0,goods("minecraft:egg",3)).put(4,Cell.BLOCKED)
            .put(5,goods("minecraft:string",7)).put(26,goods("minecraft:white_wool",2))
            .put(27,goods(A,60));
        var before=List.copyOf(bag.slots);
        var audit=DepotInventory.inspect(config(),"工坊",64,bag.slots);
        assertEquals(23,audit.empty());
        assertEquals(1,audit.other());
        assertEquals(List.of(new DepotInventory.Row(Lane.KITCHEN,3,List.of(1),0,0),
            new DepotInventory.Row(Lane.SHOP,7,List.of(),0,0),
            new DepotInventory.Row(Lane.WOOL,2,List.of(),0,0)),audit.rows());
        assertEquals(before,bag.slots);
        assertTrue(bag.writes.isEmpty());
        assertThrows(IllegalArgumentException.class,()->DepotInventory.inspect(config(),"*",64,bag.slots));
    }
    @Test void noEmptySlotsCanStillAcceptMergesAndPredictionsMatchActualDispatch(){
        var bag=new Bag().put(0,goods(A,62)).put(27,goods(A,60));
        for(int i=1;i<27;i++)bag.put(i,Cell.BLOCKED);
        var audit=DepotInventory.inspect(config(),"牧场",64,bag.slots);
        assertEquals(0,audit.empty());
        assertEquals(new DepotInventory.Row(Lane.FARM,62,List.of(),28,2),audit.rows().get(0));
        var bill=quote(Lane.FARM.stock(config()),bag.slots.subList(27,54),64);
        var action=deliver(bill,bag.slots);
        assertEquals(audit.rows().get(0).fits(),action.delivered());
        assertEquals(Outcome.APPLIED,action.apply(bag));
        assertEquals(64,bag.read(0).count());
    }
    @Test void sharedHubOffersAreIndependentAndRespectALowerBatchLimit(){
        var bag=new Bag().put(27,goods(A,45)).put(28,goods("minecraft:paper",25));
        for(int i=1;i<27;i++)bag.put(i,Cell.BLOCKED);
        var audit=DepotInventory.inspect(config(),HUB,3,bag.slots);
        assertEquals(1,audit.empty());
        assertEquals(6,audit.rows().size());
        assertEquals(3,audit.rows().get(0).fits());
        assertEquals(3,audit.rows().get(2).fits());
        assertEquals(Cell.EMPTY,bag.read(0));
    }
    @Test void inspectionCanOnlyReplaceNotApproveADispatch(){
        var q=new Bag().put(27,goods(A,18)).offer(64);
        var book=new DepotTickets();
        var a=UUID.randomUUID();
        var barrel=new Object();
        var first=new DepotTickets.Target("world",23,HUB,barrel);
        book.arm(a,Lane.FARM,first,q,0,30);
        book.inspect(a,first,10,30);
        book.click(a,first,11,2);
        assertInstanceOf(DepotTickets.Inspection.class,book.claim(a,"world",12,2));
        assertNull(book.claim(a,"world",13,2));
        assertThrows(IllegalArgumentException.class,()->book.inspect(a,new DepotTickets.Target("world",23,"*",barrel),0,30));
        book.inspect(a,first,10,30);
        book.click(a,new DepotTickets.Target("world",23,HUB,new Object()),11,2);
        assertNull(book.claim(a,"world",12,2));
    }
    @Test void ticketNeedsSameOwnerDimensionNamePositionAndSameTick(){
        var q=new Bag().put(27,goods(A,18)).offer(64);
        var book=new DepotTickets();
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var barrel=new Object();
        var first=new DepotTickets.Target("world",23,HUB,barrel);
        book.arm(a,Lane.FARM,first,q,0,30);
        book.click(b,first,0,1);
        assertNull(book.claim(b,"world",0,1));
        book.click(a,new DepotTickets.Target("world",23,HUB,barrel),1,1);
        assertNotNull(book.claim(a,"world",2,1));
        assertNull(book.claim(a,"world",3,1));
        for(var wrong:List.of(new DepotTickets.Target("world",23,"牧场",barrel),new DepotTickets.Target("world",24,HUB,barrel),
                new DepotTickets.Target("other",23,HUB,barrel),new DepotTickets.Target("world",23,HUB,new Object()))){
            book.arm(a,Lane.FARM,first,q,0,30);
            book.click(a,wrong,1,1);
            book.click(a,first,1,1);
            assertNull(book.claim(a,"world",2,1));
        }
        book.arm(a,Lane.FARM,first,q,0,30);
        book.click(a,first,1,1);
        assertNull(book.claim(a,"world",2,2));
        book.arm(a,Lane.FARM,first,q,0,30);
        book.click(a,first,1,1);
        assertNull(book.claim(a,"other",2,1));
        book.arm(a,Lane.FARM,first,q,0,30);
        book.click(a,first,1,1);
        assertNull(book.claim(a,"world",30000,1));
        book.arm(a,Lane.FARM,first,q,0,30);
        book.reset();
        assertFalse(book.pending(a,1));
        first.instance().clear();
        assertFalse(first.matches(first));
        assertFalse(first.owns(barrel));
        assertThrows(IllegalArgumentException.class,()->book.arm(a,Lane.FARM,new DepotTickets.Target("world",23,"厨房",barrel),q,0,30));
    }
}
