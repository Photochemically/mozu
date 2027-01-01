package dev.expedition.exchange;

import java.util.*;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.CoastPlan.*;
import static dev.expedition.exchange.FieldRation.DIVE;
import static dev.expedition.exchange.FieldRation.WRAP;
import static dev.expedition.exchange.MarketGoods.*;
import static dev.expedition.exchange.MarketGoods.Shop.*;

class CoastTest {
    private static final Routes ALL=new Routes(true,true,true,true,true,true,true,true);
    private static final String TROPICAL="minecraft:tropical_fish";
    static MarketPlan.ListForTrip shore(int target){
        return new MarketPlan.ListForTrip(new BrewPlan.Bill(0,0,0,0,0,List.of(),Map.of()),
            new MarketPlan.Routes(Set.of(),false,false,0,0),0,0,new Request(target,0,ALL));
    }
    @Test void manifestAndSelectionFailClosed(){
        String rule="{\"schema\":1,\"coast\":[{\"cod\":3,\"bucket\":2,\"kelp\":2}]}";
        assertTrue(CoastPlan.read(JsonParser.parseString(rule)));
        for(String key:List.of("cod","bucket","kelp")){
            var data=JsonParser.parseString(rule);
            data.getAsJsonObject().getAsJsonArray("coast").get(0).getAsJsonObject().addProperty(key,1);
            assertThrows(IllegalArgumentException.class,()->CoastPlan.read(data));
        }
        var load=Catalog.load(k->k.equals("coast")?JsonParser.parseString(rule):null,"coast"::equals,(k,e)->{});
        assertFalse(load.coast());assertEquals(List.of("coast"),load.invalid());
        assertEquals("market coast long",MarketVisits.Goal.shore(true).key());
        assertNotEquals("market kit",MarketVisits.Goal.shore(false).key());
    }
    @Test void realModuleFilesActivateOnlyTogether()throws Exception{
        var data=new HashMap<String,com.google.gson.JsonElement>();
        data.put("rations",FieldRationTest.data());
        data.put("departures",DepartureTest.file());
        for(String id:List.of("brewing","care","market","coast")){
            var file=java.nio.file.Path.of(System.getProperty("modulesDir"),"field_"+id+".json");
            var json=JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
            data.put(id,json.getAsJsonObject("resources").get("kubejs/data/expedition/expedition_exchange/"+id+".json"));
        }
        var on=Catalog.load(data::get,data::containsKey,(key,error)->fail(error));
        assertTrue(on.coast());assertTrue(on.invalid().isEmpty());assertFalse(on.wandering());
        for(String key:data.keySet()){
            var copy=new HashMap<>(data);
            copy.remove(key);
            var result=Catalog.load(copy::get,copy::containsKey,(name,error)->{});
            assertFalse(result.coast(),key);
        }
    }
    @Test void mixedSupplyNeverOverdrawsOrCreditsProjectedKelp(){
        var rand=new Random(77);
        for(int i=0;i<1024;i++){
            int target=1+rand.nextInt(8);
            var stock=new HashMap<String,Integer>();
            for(var key:List.of(DIVE.food,DIVE.basin,WRAP,KELP,BLOCK,DRY,FISH,BERRY,COD,SALMON,COOKED_COD,COOKED_SALMON))
                stock.put(key,rand.nextInt(6));
            var r=new Routes(true,rand.nextBoolean(),rand.nextBoolean(),rand.nextBoolean(),
                rand.nextBoolean(),rand.nextBoolean(),rand.nextBoolean(),rand.nextBoolean());
            var full=new Request(target,0,r).plan(stock);
            assertTrue(full.held.entrySet().stream().allMatch(e->e.getValue()<=stock.get(e.getKey())));
            assertEquals(2*full.pairs+full.hand,full.used(DIVE.food));
            assertEquals(Math.max(0,target-full.used(DIVE.food)),full.local());
            assertEquals(full.hand+full.local(),full.used(FISH)+full.missing.getOrDefault(FISH,0));
            assertEquals(full.pairs+full.hand+full.local(),full.used(WRAP)+full.missing.getOrDefault(WRAP,0));
            assertEquals(2*full.local()+full.spare,full.used(DRY)+9*full.used(BLOCK)
                +full.convert.getOrDefault(KELP,0)+full.missing.getOrDefault(DRY,0));
            var now=ready(r,stock,target);
            assertTrue(now.missing.isEmpty());
            if(now.local()<target)assertFalse(new Request(now.local()+1,0,r.local()).plan(stock).missing.isEmpty());
        }
    }
    @Test void splitFishAndLeavesAndKeepTheSeed(){
        var stock=Map.of(COD,5,COOKED_SALMON,1,DRY,1,KELP,4,BERRY,2,FISH,3,WRAP,2);
        var p=new Request(4,2,ALL).plan(stock);
        assertEquals(1,p.cod);assertEquals(1,p.salmon);
        assertEquals(Map.of(COD,1,KELP,3),p.convert);
        assertEquals(1,p.seed);assertEquals(4,p.used(KELP));assertTrue(p.missing.isEmpty());
        var quote=shore(2).reserve(stock);
        assertEquals(4,quote.free().get(COD));assertEquals(1,quote.free().get(FISH));
        assertEquals(5,stock.get(COD));
        assertTrue(new Request(4,6,ALL).plan(stock).held.isEmpty());
    }
    @Test void packedBlocksDoNotMaterializeLooseLeftovers(){
        var stock=Map.of(DRY,1,BLOCK,2,KELP,11,COD,2,BERRY,2,FISH,2,WRAP,2);
        var p=ready(ALL,stock,4);
        assertEquals(2,p.local());assertEquals(1,p.used(BLOCK));
        assertEquals(6,p.spare);assertEquals(0,p.used(KELP));
        assertEquals(0,ready(null,stock,1).local());
        assertEquals(0,ready(ALL,Map.of(COD,2,KELP,2,BERRY,2,FISH,2,WRAP,2),1).local());
    }
    @Test void namedOrPlainLiveFishAreNeverProvisions(){
        var buckets=new HashMap<String,Integer>();
        for(String id:LIVE)buckets.put(id,1);
        buckets.put(BERRY,3);buckets.put(DRY,6);buckets.put(WRAP,3);
        var p=new Request(1,0,ALL).plan(buckets);
        assertEquals(Map.of(COOKED_COD,1,FISH,1),p.missing);
        for(String id:LIVE)assertEquals(0,p.used(id));
        var basket=new MarketPlan.ListForTrip(shore(1).brew(),shore(1).routes(),0,1,shore(1).coast()).reserve(buckets);
        assertEquals(1,basket.shortfall().get(CarePlan.BUCKET));
        assertFalse(basket.shortfall().containsKey(FISH+"_bucket"));
    }
    @Test void cancelledRecipesCannotOpenUpSubstitutes(){
        var r=new Routes(false,true,true,false,false,false,false,false);
        var p=new Request(1,0,r).plan(Map.of(COOKED_COD,1,COD,1,SALMON,1,KELP,7,BLOCK,1));
        assertEquals(0,p.cod);assertEquals(1,p.salmon);assertTrue(p.held.isEmpty());
        assertEquals(1,p.missing.get(COOKED_SALMON));assertEquals(2,p.missing.get(DRY));
        var off=new Routes(false,false,true,true,true,true,true,true);
        assertThrows(IllegalArgumentException.class,()->new Request(1,0,off).plan(Map.of()));
        assertEquals(0,ready(off,Map.of(),1).local());
    }
    @Test void existingRecipesTakeOnlyTheirOwnShare(){
        var stock=Map.of(DIVE.food,3,DIVE.basin,1,WRAP,3,FISH,2,COD,1,BERRY,1,DRY,2);
        var p=new Request(4,0,ALL).plan(stock);
        assertEquals(1,p.pairs);assertEquals(1,p.hand);assertEquals(1,p.local());
        assertEquals(3,p.used(WRAP));assertEquals(2,p.used(FISH));assertEquals(3,p.used(DIVE.food));
        assertTrue(p.missing.isEmpty());
        var odd=new Request(1,0,ALL).plan(Map.of(WRAP,1,DIVE.basin,1,DIVE.food,2));
        assertEquals(1,odd.pairs);assertEquals(0,odd.local());assertTrue(odd.missing.isEmpty());
    }
    @Test void exactCodTradesRetainBaseDemandAndStricterExistingLimits(){
        for(int special=-64;special<=8;special++){
            int sale=adjust(PIER,2,COD,15,true,EM,1,16,10,.05f,special);
            int buy=adjust(PIER,1,EM,3,true,COD+"_bucket",1,16,1,.05f,special);
            assertEquals(Math.max(-12,special),sale);assertEquals(Math.max(-1,special),buy);
            // 18 iron nuggets per emerald at the ordinary buyback floor. Even credit both outputs.
            assertTrue((3+buy)*18*(15+sale)>27*(15+sale)+18);
        }
        assertEquals(-22,adjust(PIER,1,COD,15,true,EM,1,16,10,.05f,-22));
        assertEquals(-22,adjust(PIER,4,COD,15,true,EM,1,16,9,.05f,-22));
        assertEquals(-22,adjust(PIER,4,SALMON,13,true,EM,1,16,20,.05f,-22));
        assertEquals(-22,adjust(FARM,4,COD,15,true,EM,1,16,10,.05f,-22));
        assertEquals(-22,adjust(PIER,4,EM,3,false,COD+"_bucket",1,16,1,.05f,-22));
    }
    private static Offer sell(int slot,String id,int base,int price,int max){
        return new Offer(slot,id,base,price,"",0,EM,1,max,max);
    }
    @Test void cookingIsAnAlternativeNotASecondUseOfSoldFish(){
        var cook=new Offer(1,EM,1,2,COD,6,COOKED_COD,6,15,16);
        var sell=sell(2,COD,15,3,16);
        var buy=new Offer(3,EM,3,2,"",0,COD+"_bucket",1,15,16);
        var q=MarketPlan.quote(shore(2),Map.of(EM,2,COD,8,FISH,5),PIER,List.of(cook,sell,buy,sell(4,FISH,4,4,12)));
        assertEquals(1,q.rows().get(0).possible());
        assertEquals(0,q.rows().get(0).suggested());assertEquals(2,q.income());assertEquals(0,q.spent());
        assertEquals(0,q.after().free().get(COD));assertEquals(3,q.after().free().get(FISH));
        assertEquals(q.start().shortfall(),q.after().shortfall());
        assertFalse(cook.known(ROAD));
        assertFalse(new Offer(1,EM,1,1,COD,6,COOKED_SALMON,6,8,16).known(PIER));
        assertFalse(new Offer(1,EM,1,1,COD,5,COOKED_COD,6,8,16).known(PIER));
        assertTrue(sell(1,SALMON,13,10,16).known(PIER));assertTrue(sell(2,TROPICAL,6,4,12).known(PIER));
        var receipt=new MarketVisits.Receipt();
        receipt.record(cook,null);receipt.record(buy,null);
        assertEquals(4,receipt.paid);assertEquals(Map.of(COD,6),receipt.inputs);
        assertEquals(Map.of(COOKED_COD,6,COD+"_bucket",1),receipt.outputs);
    }
    @Test void roadSwapsSupplyRealGapsWithoutBuyingBucketsOrConsumingSeed(){
        var live=new Offer(1,EM,5,5,"",0,FISH+"_bucket",1,4,4);
        var swap=new Offer(2,EM,2,2,COMB,2,FISH,1,2,2);
        var seed=new Offer(3,EM,3,3,"",0,KELP,1,12,12);
        var q=MarketPlan.quote(shore(2),Map.of(EM,32,COMB,4,FISH,1),ROAD,List.of(live,swap,seed));
        assertEquals(2,q.spent());assertEquals(3,q.rows().size());
        assertEquals(0,q.rows().get(0).suggested());assertEquals(1,q.rows().get(1).suggested());
        assertEquals(0,q.rows().get(2).suggested());assertEquals(2,q.after().free().get(COMB));
        assertFalse(q.after().shortfall().containsKey(FISH));
    }
    @Test void pondCountsDistinctSpeciesNotVariantsAndChecksActualWallet(){
        var cod=COD+"_bucket";
        var tropical=TROPICAL+"_bucket";
        var puffer=FISH+"_bucket";
        var pond=new CoastPond(Map.of(cod,2,tropical,2),1,0,10);
        assertEquals(Map.of(puffer,1,SALMON+"_bucket",1),pond.absent());
        assertEquals(0,pond.toFill());assertEquals(1,pond.toMake());
        var fish=new Offer(1,EM,5,5,puffer,0,puffer,1,4,4);
        var a=new Offer(2,EM,5,5,"",0,tropical,1,4,4);
        var b=new Offer(3,EM,5,5,"",0,puffer,1,4,4);
        var c=new Offer(4,EM,5,5,"",0,puffer,1,4,4);
        var q=pond.quote(ROAD,List.of(fish,a,b,c));
        assertEquals(3,q.rows().size());assertEquals(5,q.spent());
        assertEquals(1,q.after().score());assertEquals(2,q.start().score());
        assertEquals(Map.of(EM,5),q.after().free());
        assertEquals(0,pond.quote(PIER,List.of(sell(1,COD,15,5,16))).rows().size());
        var low=new CoastPond(Map.of(),0,3,5);
        assertEquals(3,low.toFill());assertEquals(1,low.toMake());
        assertEquals(3,low.quote(ROAD,List.of(a,b)).after().score());
        var sold=new Offer(5,EM,3,2,"",0,cod,1,0,16);
        assertEquals(0,low.quote(PIER,List.of(sold)).spent());
        assertEquals("market pond",MarketVisits.Goal.stocking().key());
        assertThrows(IllegalArgumentException.class,()->new CoastPond(Map.of("minecraft:axolotl_bucket",1),0,0,0));
    }
    @Test void pondReceiptsIgnoreUnrelatedSales(){
        var visits=new MarketVisits<Object,Object,Object>();
        Object player=new Object(),menu=new Object(),merchant=new Object();
        visits.start(player,menu,merchant,PIER,MarketVisits.Goal.stocking());
        visits.trade(player,menu,merchant,PIER,new Offer(1,COD,15,12,"",0,EM,1,12,16),null);
        visits.trade(player,menu,merchant,PIER,new Offer(2,EM,3,2,"",0,COD+"_bucket",1,15,16),null);
        var receipt=visits.close(player,menu).receipt();
        assertEquals(1,receipt.trades);assertEquals(2,receipt.paid);assertEquals(0,receipt.earned);
    }
    static ProvisionOrder.Routes line(){
        return new ProvisionOrder.Routes(Set.of(),Set.of(),true,true,250,false,List.of(),ALL);
    }
    private static ProvisionOrder.Pack pack(Map<String,Integer> items){
        return new ProvisionOrder.Pack(0,0,0,items);
    }
    @Test void useOnlyAllocatedSharedInputsBeforeConsideringChocolate(){
        var team=List.of(pack(Map.of(WRAP,2,COD,1,FISH,2)),pack(Map.of(BERRY,2,KELP,3)));
        var order=new ProvisionOrder(FieldKits.Mode.DIVE,new Departure.Target(0,1,0),team,line());
        assertEquals(1,order.prepared());assertEquals(1,order.missingMeals);assertEquals(1,order.basesToProcess);
        assertEquals(1,order.conditional.total());assertEquals(1,order.used(BERRY));
        assertEquals(1,order.afterFluid.get(1).get(BERRY));
        assertEquals(1,order.assigned.get(0).get(COD));assertEquals(3,order.assigned.get(1).get(KELP));
        assertEquals(0,new ProvisionOrder(FieldKits.Mode.MINE,new Departure.Target(0,1,0),team,line()).shore.local());
    }
    @Test void fullySuppliedCrewAndThirtyTwoMealsStayBounded(){
        var team=Collections.nCopies(4,pack(Map.of(WRAP,8,FISH,8,SALMON,8,BLOCK,2,BERRY,8)));
        var order=new ProvisionOrder(FieldKits.Mode.DIVE,new Departure.Target(0,8,0),team,line());
        assertEquals(32,order.prepared());assertEquals(32,order.used(SALMON));assertEquals(8,order.used(BLOCK));
        assertEquals(0,order.missingMeals);assertEquals(0,order.basesToProcess);
        for(var bill:order.assigned)assertEquals(8,bill.get(WRAP));
    }
    @Test void separateBarrelsAndBatchPrioritiesProtectTheSameCatch(){
        var kits=Map.of(DIVE.item,1,COOKED_COD,1,BLOCK,1,WRAP,1,BERRY,1,FISH,1);
        var batch=BatchPlan.parse("coast brew",4);
        assertTrue(batch.accepts(DepotRules.HUB));assertFalse(batch.accepts("厨房"));
        var bill=batch.run(kits,Map.of(),(task,station)->{
            if(task.purpose()==DepotTask.Purpose.COAST)kitchen(station,ALL,2);
            else station.row(StationPlan.Job.SHOP).gap(DRY,station.draw(station.rows.get(0),DRY,4));
        });
        assertEquals(kits,bill.held());assertEquals(Map.of(DRY,4),bill.needs(false));
        assertEquals(7,bill.lines().get(0).row().work.get(0).extra());
        assertThrows(IllegalArgumentException.class,()->BatchPlan.parse("coast dive.long",4));
        assertThrows(IllegalArgumentException.class,()->BatchPlan.parse("dive coast",4));
    }
}
