package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.PasturePlan.*;
import static dev.expedition.exchange.StationPlan.*;
import static dev.expedition.exchange.RefillPlan.Cell;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;

class StationPlanTest {
    static final Stock NONE=new Stock(0,0,0);
    static final Group PAIR=new Group(2,2,0);
    static final String W=MC+"wheat",H=MC+"hay_block",S=MC+"wheat_seeds",P=MC+"pumpkin",COMB=MC+"honeycomb",
        CAKE=MC+"pumpkin_pie",SUGAR=MC+"sugar",EGG=MC+"egg",BREAD=MC+"bread",COOKIE=MC+"cookie",
        RED=MC+"red_wool",SHARD=MC+"prismarine_shard",TORCH=MC+"torch",DUST=MC+"glowstone_dust";
    static final Craft BENCH=new Craft(){
        public boolean known(RoomPlan.Piece part){return true;}
        public boolean accepts(RoomPlan.Piece part,int i,String id){return part.grid().get(i).equals(id);}
    };
    static int made(Row row,String id){
        return row.work.stream().filter(w->id.equals(w.product())).mapToInt(Work::amount).sum();
    }
    static void conserved(Map<String,Integer> original,StationPlan p){
        var actual=new HashMap<>(p.remaining());
        for(var r:p.rows){
            r.held.forEach((key,n)->actual.merge(key,n,Integer::sum));
            for(var amounts:List.of(r.held,r.missing,r.alternative,r.replaces))
                amounts.values().forEach(n->assertTrue(n>0));
            for(var step:r.work)assertTrue(step.amount()>0 && step.extra()>=0 && step.extra()<step.amount());
        }
        assertEquals(original,actual);
    }

    @Test void policyIsOptionalAndCapped() throws Exception {
        assertFalse(new Catalog.Load(Catalog.EMPTY,List.of()).stations().enabled());
        var file=CatalogTest.read("station_demand","stations");
        assertEquals(new StationRules(8,1),StationRules.read(file));
        for(var key:List.of("radius","baskets","delivery"))for(int n:List.of(-1,0,key.equals("radius")?9:3)){
            var copy=file.deepCopy();
            copy.getAsJsonArray("stations").get(0).getAsJsonObject().addProperty(key,n);
            var load=Catalog.load(k->k.equals("stations")?copy:null,k->k.equals("stations"),(k,e)->{});
            assertEquals(List.of("stations"),load.invalid());
            assertFalse(load.stations().enabled());
        }
        assertTrue(Arrays.stream(Job.values()).allMatch(j->j.covers(HUB)));
        for(var station:Job.values())assertEquals(1,Arrays.stream(Job.values()).filter(j->j.covers(station.address)).count());
        assertFalse(Job.TRIP.covers("*"));
    }
    @Test void hayFillsOnlyMissingPairsAndLeftoverIsNotKitchenStock(){
        var bag=Map.of(W,3,H,1);
        var p=new StationPlan(bag);
        p.farm(Map.of(Herd.COW,PAIR,Herd.SHEEP,PAIR),c->true);
        var r=p.rows.get(0);
        assertEquals(bag,r.held);
        assertEquals(9,made(r,W));
        assertEquals(8,r.work.get(0).extra());
        assertTrue(r.missing.isEmpty());
        p.kitchen(1,x->true);
        assertEquals(0,made(p.rows.get(1),BREAD));
        conserved(bag,p);
    }
    @Test void changedRecipeAndCooldownNeverYieldVirtualFeed(){
        var p=new StationPlan(Map.of(H,2,W,1));
        p.farm(Map.of(Herd.COW,PAIR,Herd.SHEEP,new Group(6,1,3)),c->false);
        assertEquals(2,p.left(H));
        assertEquals(Map.of(W,1),p.rows.get(0).missing);
        assertThrows(IllegalStateException.class,()->p.farm(Map.of(),c->true));
    }
    @Test void seedAndPumpkinCostsReachTheKitchenOnce(){
        var bag=Map.of(P,2,S,8,EGG,2,SUGAR,2);
        var p=new StationPlan(bag);
        p.farm(Map.of(Herd.CHICKEN,PAIR),c->true);
        var r=p.rows.get(0);
        assertEquals(4,made(r,MC+"pumpkin_seeds"));
        assertTrue(r.missing.isEmpty());
        assertEquals(8,r.held.get(S));
        p.kitchen(1,x->true);
        var k=p.rows.get(1);
        assertEquals(1,made(k,CAKE));
        assertEquals(1,k.missing.get(CAKE));
        assertEquals(Map.of(P,1),k.alternative);
        assertEquals(Map.of(CAKE,1),k.replaces);
        conserved(bag,p);
    }
    @Test void scarceSeedsMustCoverPlantingBeforeFeeding(){
        for(int n=0;n<=11;n++){
            var p=new StationPlan(n==0?Map.of():Map.of(S,n));
            p.farm(Map.of(Herd.CHICKEN,PAIR),c->true);
            assertEquals(Math.max(0,10-n),p.rows.get(0).missing.getOrDefault(S,0));
            assertEquals(Math.max(0,n-10),p.left(S));
        }
    }
    @Test void kitchenAlternatesBasesAndPaysReserveOnce(){
        var bag=Map.of(W,16,CREATE+"dough",4,MC+"cocoa_beans",5,MC+"potato",24,
            MC+"dried_kelp_block",3,MC+"kelp",8,COMB,2);
        var p=new StationPlan(bag);
        p.farm(Map.of(),c->true);
        p.kitchen(1,c->true);
        var r=p.rows.get(1);
        assertEquals(4,made(r,BREAD));
        assertEquals(20,made(r,MC+"baked_potato"));
        assertEquals(32,made(r,COOKIE));
        assertEquals(27,made(r,MC+"dried_kelp"));
        assertEquals(7,p.left(MC+"kelp"));
        assertEquals(Map.of(CAKE,2),r.missing);
        assertEquals(0,p.left(W));
        conserved(bag,p);
    }
    @Test void inactiveRecipesDoNotClaimStockOrAdvertiseManufacture(){
        var p=new StationPlan(Map.of(W,20,CREATE+"dough",8,MC+"cocoa_beans",6));
        p.kitchen(2,c->false);
        var r=p.rows.get(0);
        assertTrue(r.work.isEmpty() && r.alternative.isEmpty());
        assertEquals(20,p.left(W));
        assertEquals(64,r.missing.get(COOKIE));
        assertEquals(6,r.missing.get(BREAD));
    }
    @Test void existingFurnitureOutranksUnrelatedWoolAndCanReuseFinishedPieces(){
        var p=new StationPlan(Map.of(MC+"blue_bed",1,MC+"blue_carpet",3,RED,14,
            MC+"candle",1,MC+"item_frame",1));
        var colour=p.palette(List.of("red","blue"));
        assertEquals("blue",colour);
        p.room(colour,BENCH);
        assertTrue(p.rows.get(0).work.isEmpty() && p.rows.get(0).missing.isEmpty());
        assertEquals(14,p.left(RED));
    }
    @Test void roomChargesOnlyMatchingStacksAndFallbackHides(){
        var bag=Map.of(RED,5,MC+"red_carpet",2,MC+"oak_planks",3,MC+"string",1,
            COMB,2,MC+"stick",8,MC+"rabbit_hide",4);
        var p=new StationPlan(bag);
        p.kitchen(1,x->true);
        p.room("red",BENCH);
        var r=p.rows.get(1);
        assertEquals(Map.of(COMB,1),r.missing);
        assertEquals(1,made(r,MC+"leather"));
        assertEquals(1,made(r,MC+"item_frame"));
        assertEquals(2,r.work.stream().filter(w->w.product().endsWith("_carpet")).findFirst().orElseThrow().extra());
        assertEquals(0,p.left(MC+"rabbit_hide"));
        conserved(bag,p);
    }
    @Test void changedRoomDoesNotChargeOldGrid(){
        var p=new StationPlan(Map.of(RED,5,MC+"oak_planks",3,COMB,2));
        p.room("red",new Craft(){
            public boolean known(RoomPlan.Piece part){return false;}
            public boolean accepts(RoomPlan.Piece part,int index,String item){throw new AssertionError();}
        });
        assertTrue(p.rows.get(0).held.isEmpty());
        assertEquals(3,p.rows.get(0).missing.get(MC+"red_carpet"));
    }
    @Test void diveCannotSpendShardsOnBothLampsAndPowder(){
        var mode=Mode.DIVE;
        var bag=Map.of(SHARD,5,MC+"prismarine_crystals",5,TORCH,16);
        var p=new StationPlan(bag);
        new StationTrip(mode,true).apply(p,new Stock(1,0,2),NONE,ProvisionOrderTest.active(mode),true);
        var r=p.rows.get(0);
        assertEquals(1,made(r,MC+"sea_lantern"));
        assertEquals(1,r.missing.get(FieldFind.DIVE.item));
        assertEquals(16,p.left(TORCH));
        assertEquals(5,r.held.get(SHARD));
        conserved(bag,p);
    }
    @Test void lampAndRoomNeverShareTheLastStick(){
        var bag=Map.of(MC+"stick",8,MC+"coal",1,MC+"iron_nugget",8,MC+"leather",1);
        var p=new StationPlan(bag);
        new StationTrip(Mode.DIVE,false).apply(p,new Stock(1,0,0),NONE,ProvisionOrderTest.active(Mode.DIVE),true);
        var r=p.rows.get(0);
        assertEquals(1,made(r,MC+"lantern"));
        assertEquals(4,made(r,TORCH));
        p.room("red",BENCH);
        assertEquals(1,p.rows.get(1).missing.get(MC+"stick"));
        assertEquals(0,made(p.rows.get(1),MC+"item_frame"));
        conserved(bag,p);
    }
    @Test void onlyAnActualFluidDeliveryMayCompleteAConditionalMeal(){
        var meal=FieldRation.MINE;
        var bag=Map.of(BREAD,5,meal.hand,1,FieldRation.WRAP,1);
        var p=new StationPlan(bag);
        p.kitchen(1,x->true);
        new StationTrip(Mode.MINE,false).apply(p,new Stock(0,1,0),NONE,ProvisionOrderTest.active(Mode.MINE),true);
        var r=p.rows.get(1);
        assertEquals(1,r.held.get(BREAD));
        assertEquals(1,r.missing.get(meal.item));
        assertEquals(0,made(r,meal.item));
        assertTrue(r.notes.stream().anyMatch(n->n.contains("250 mB")));
        conserved(bag,p);
    }
    @Test void liveOrExplicitTripChoiceBelongsToOneInspection(){
        var snapshot=new JourneyBook.Snapshot(NONE,-1,0,0,0,0,Map.of());
        var live=JourneyBook.start(UUID.randomUUID(),Mode.DIVE,true,snapshot);
        assertEquals("dive long",StationSurvey.choose(StationTrip.AUTO,live).key());
        var explicit=new StationTrip(Mode.PATH,false);
        assertEquals("path",StationSurvey.choose(explicit,live).key());
        assertEquals(StationTrip.AUTO,StationSurvey.choose(StationTrip.AUTO,null));
        var tickets=new DepotTickets();
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var barrel=new Object();
        var target=new DepotTickets.Target("world",12,HUB,barrel);
        tickets.inspect(a,target,0,30,explicit);
        tickets.inspect(b,target,0,30);
        for(var owner:List.of(b,a)){
            tickets.click(owner,target,1,5);
            var order=assertInstanceOf(DepotTickets.Inspection.class,tickets.claim(owner,"world",2,5));
            assertEquals(owner==a?explicit:StationTrip.AUTO,order.trip());
            assertNull(tickets.claim(owner,"world",2,5));
        }
    }
    @Test void carriedGoodsReduceDemandOnceAndNeverBecomeNewStock(){
        var mode=Mode.RUIN;
        var p=new StationPlan(Map.of(TORCH,16,FieldRation.RUIN.item,3,FieldFind.RUIN.item,4));
        new StationTrip(mode,true).apply(p,new Stock(12,2,6),new Stock(10,1,1),ProvisionOrderTest.active(mode),true);
        assertEquals(Map.of(TORCH,2,FieldRation.RUIN.item,1,FieldFind.RUIN.item,4),p.rows.get(0).held);
        assertEquals(Map.of(FieldFind.RUIN.item,1),p.rows.get(0).missing);
        var bag=new DepotPlanTest.Bag().put(27,DepotPlanTest.goods(FieldFind.RUIN.item,50));
        assertEquals(0,p.topUp(List.of(new Good(FieldFind.RUIN.item,2)),bag.slots,64).delivered());
    }
    @Test void handoffHintUsesOneCapacityAndCannotTouchTheBag(){
        var p=new StationPlan(Map.of());
        p.kitchen(1,x->true);
        var cfg=new Catalog.Load(Catalog.EMPTY,List.of());
        var bag=new DepotPlanTest.Bag().put(27,DepotPlanTest.goods(BREAD,11))
            .put(28,DepotPlanTest.goods(COOKIE,64)).put(29,DepotPlanTest.goods(COOKIE,2));
        var before=List.copyOf(bag.slots);
        assertEquals(Map.of(BREAD,3,COOKIE,2),p.topUp(Lane.KITCHEN.stock(cfg),bag.slots,64).moved());
        assertEquals(2,p.topUp(Lane.KITCHEN.stock(cfg),bag.slots,2).delivered());
        assertEquals(before,bag.slots);
        for(int i=0;i<26;i++)bag.put(i,Cell.BLOCKED);
        assertEquals(Map.of(BREAD,3),p.topUp(Lane.KITCHEN.stock(cfg),bag.slots,64).moved());
        bag.put(26,Cell.BLOCKED);
        assertEquals(0,p.topUp(Lane.KITCHEN.stock(cfg),bag.slots,64).delivered());
    }
    @Test void quotedCookieInputsStillWorkAfterKeepingOneCocoaBeanOnArrival(){
        for(int beans=0;beans<=4;beans++){
            var stock=new HashMap<>(Map.of(W,15,BREAD,1));
            var cocoa=MC+"cocoa_beans";
            if(beans>0)stock.put(cocoa,beans);
            var first=new StationPlan(stock);
            first.kitchen(1,c->true);
            var list=first.rows.get(0);
            assertEquals(5-beans,list.alternative.get(cocoa));
            assertEquals(2,list.alternative.get(W));
            list.alternative.forEach((id,n)->stock.merge(id,n,Integer::sum));
            var after=new StationPlan(stock);
            after.kitchen(1,c->true);
            assertEquals(32,made(after.rows.get(0),COOKIE));
            assertFalse(after.rows.get(0).missing.containsKey(COOKIE));
            conserved(stock,after);
        }
    }
    @Test void defaultSortDestinationCannotReleaseLocalIngredientsAcrossTwoStacks(){
        var p=new StationPlan(Map.of(W,15,BREAD,1));
        p.kitchen(1,x->true);
        var cfg=new Catalog.Load(Catalog.EMPTY,List.of());
        var bag=new DepotPlanTest.Bag().put(0,DepotPlanTest.goods(W,6)).put(13,DepotPlanTest.goods(W,9))
            .put(23,DepotPlanTest.goods(BREAD,1));
        var line=DepotInventory.inspect(cfg,"厨房",64,bag.slots).rows().get(0);
        assertEquals(Lane.FARM,line.lane());
        // Nine wheat consumed by bread and six retained for an incomplete cookie batch.
        assertEquals(List.of(new Shared(1,6,0),new Shared(14,9,0)),p.shared(line,bag.slots));
        var partial=new StationPlan(Map.of(W,15,BREAD,1));
        partial.kitchen(1,route->route==KitchenPrep.Route.BREAD);
        assertEquals(List.of(new Shared(1,6,0),new Shared(14,3,6)),partial.shared(line,bag.slots));
    }
    @Test void travelHoldsPartialFuelAndMealInputsButNeverCountsProjectedStock(){
        var ration=FieldRation.MINE;
        var bag=Map.of(MC+"stick",8,ration.food,1,FieldRation.WRAP,1,MC+"leather",1);
        var p=new StationPlan(bag);
        new StationTrip(Mode.MINE,false).apply(p,new Stock(3,1,0),NONE,ProvisionOrderTest.active(Mode.MINE),true);
        var row=p.rows.get(0);
        assertEquals(Map.of(ration.item,1,TORCH,3),row.missing);
        assertEquals(Map.of(ration.hand,1,MC+"coal",1),row.alternative);
        assertEquals(row.missing,row.replaces);
        assertTrue(row.work.isEmpty());
        p.room("red",BENCH);
        assertEquals(1,p.rows.get(1).missing.get(MC+"stick"));
        conserved(bag,p);
    }
    @Test void noUnverifiedDeviceCanClaimFuelOrOfferProduction(){
        var bag=Map.of(MC+"stick",8,MC+"coal",10,SHARD,5,MC+"iron_nugget",8,FieldRation.WRAP,1);
        var p=new StationPlan(bag);
        var routes=new ProvisionOrder.Routes(Set.of(),Set.of(),false,false,0,false,List.of());
        new StationTrip(Mode.DIVE,true).apply(p,new Stock(3,1,2),NONE,routes,false);
        var row=p.rows.get(0);
        assertEquals(Map.of(MC+"lantern",3,FieldFind.DIVE.item,2),row.missing);
        assertTrue(row.held.isEmpty() && row.alternative.isEmpty() && row.work.isEmpty());
        assertTrue(row.notes.stream().anyMatch(s->s.contains("饮用药水")));
        conserved(bag,p);
    }
    @Test void emergencyLightAndGlowingDustPlanCountsOnlyTheRemainingNeed(){
        var p=new StationPlan(Map.of(DUST,7,MC+"soul_torch",4,MC+"sea_lantern",1));
        new StationTrip(Mode.DIVE,true).apply(p,new Stock(4,0,0),NONE,ProvisionOrderTest.active(Mode.DIVE),true);
        var r=p.rows.get(0);
        assertEquals(1,made(r,MC+"glowstone"));
        assertEquals(Map.of(DUST,5),r.alternative);
        assertEquals(Map.of(MC+"lantern",2),r.missing);
        assertEquals(4,p.left(MC+"soul_torch"));
        assertEquals(0,p.left(DUST));
    }
    @Test void randomizedMixedHubAccountsForEveryRealUnitOnce(){
        var rng=new Random(70);
        var ids=List.of(W,H,S,P,COMB,CAKE,SUGAR,EGG,BREAD,COOKIE,RED,SHARD,TORCH,DUST,MC+"stick",MC+"potato",
            MC+"carrot",MC+"coal",MC+"string",MC+"cocoa_beans",MC+"leather",MC+"dandelion",FieldRation.WRAP,
            MC+"iron_nugget",MC+"prismarine_crystals",MC+"oak_planks",MC+"rabbit_hide");
        for(int run=0;run<800;run++){
            var stock=new HashMap<String,Integer>();
            for(String id:ids)if(rng.nextBoolean())stock.put(id,rng.nextInt(1,32));
            var herds=new EnumMap<Herd,Group>(Herd.class);
            for(var h:Herd.values())herds.put(h,new Group(18,rng.nextInt(19),0));
            var p=new StationPlan(stock);
            p.farm(herds,c->true);
            p.kitchen(1+rng.nextInt(2),c->true);
            var mode=Mode.values()[run%4];
            new StationTrip(mode,true).apply(p,new Stock(16,3,4),NONE,ProvisionOrderTest.active(mode),true);
            p.room("red",BENCH);
            conserved(stock,p);
        }
    }
}
