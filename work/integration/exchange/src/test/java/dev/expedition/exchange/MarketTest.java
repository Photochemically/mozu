package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MarketGoods.*;
import static dev.expedition.exchange.MarketGoods.Shop.*;
import static dev.expedition.exchange.MarketPlan.*;
import static dev.expedition.exchange.BrewPlan.*;
import static dev.expedition.exchange.CarePlan.HONEY;
import static dev.expedition.exchange.DepotRules.MC;

class MarketTest {
    static final String ROOT=MC+"carrot",CANE=MC+"sugar_cane",CAP=MC+"brown_mushroom";
    static final String GOLDEN=MC+"golden_carrot",MELON=MC+"glistering_melon_slice";
    static final Routes ALL=new Routes(EnumSet.allOf(Part.class),true,true,3,4);
    static final Stock EMPTY=new Stock(0,0,0,0,0,0);
    static final ListForTrip KIT=new ListForTrip(ListForTrip.starter(),ALL,2,1);
    private static ListForTrip trip(Medicine m,int target,boolean plus,boolean plant){
        return new ListForTrip(plan(m,EMPTY,target,plus,plant),ALL,2,1);
    }
    private static Offer sale(int i,String input,int price,int stock){
        return new Offer(i,input,9,price,"",0,EM,1,stock,12);
    }
    private static Offer buy(int i,int price,String product,int units,int left){
        return new Offer(i,EM,price,price,"",0,product,units,left,12);
    }
    private static Offer road(Swap s,int left){
        return new Offer(7,EM,s.cost,s.cost,s.input,s.units,s.output,s.yield,left,2);
    }
    private static JsonObject market(){return JsonParser.parseString("{\"schema\":1,\"market\":[{\"minutes\":10,\"bottles\":5}]}").getAsJsonObject();}
    private static JsonObject barter(){return JsonParser.parseString("{\"schema\":1,\"wandering\":[{\"emeralds\":2,\"input\":\"minecraft:honeycomb\",\"units\":2,\"output\":\"minecraft:pufferfish\",\"count\":1,\"uses\":2},{\"emeralds\":1,\"input\":\"minecraft:honey_bottle\",\"units\":1,\"output\":\"minecraft:fermented_spider_eye\",\"count\":2,\"uses\":2}]}").getAsJsonObject();}

    @Test void marketAndTraderPoliciesAreIndependent(){
        var data=new HashMap<String,JsonElement>();
        data.put("wandering",barter());
        var a=Catalog.load(data::get,data::containsKey,(k,e)->fail(e));
        assertTrue(a.wandering());assertEquals(0,a.marketMinutes());
        data.put("market",market());
        var b=Catalog.load(data::get,data::containsKey,(k,e)->{});
        assertTrue(b.wandering());assertEquals(List.of("market"),b.invalid());
        data.put("care",JsonParser.parseString("{\"schema\":1,\"care\":[{\"honey\":1,\"milk\":1}]}"));
        data.put("brewing",JsonParser.parseString("{\"schema\":1,\"brewing\":[{\"batch\":3}]}"));
        var c=Catalog.load(data::get,data::containsKey,(k,e)->fail(e));
        assertTrue(c.wandering());assertEquals(10,c.marketMinutes());
        data.put("wandering",JsonNull.INSTANCE);
        var d=Catalog.load(data::get,data::containsKey,(k,e)->{});
        assertFalse(d.wandering());assertEquals(10,d.marketMinutes());
    }
    @Test void invalidPricesAndUnexpectedOutputsNeverBecomeGoods(){
        for(var k:List.of("emeralds","count","input","units","output","uses","extra")){
            var data=barter();
            data.getAsJsonArray("wandering").get(0).getAsJsonObject().addProperty(k,3);
            assertThrows(RuntimeException.class,()->MarketGoods.read(data));
        }
        var dup=barter();var entries=dup.getAsJsonArray("wandering");entries.set(1,entries.get(0));
        assertThrows(RuntimeException.class,()->MarketGoods.read(dup));
        for(var k:List.of("bottles","minutes","extra")){
            var data=market();data.getAsJsonArray("market").get(0).getAsJsonObject().addProperty(k,21);
            assertThrows(RuntimeException.class,()->MarketPlan.read(data));
        }
    }
    @Test void exactClericOfferHasAFloorEvenAfterMultipleCures(){
        for(int special=-100;special<=10;special++){
            int price=9+adjust(TEMPLE,4,BOTTLE,9,true,EM,1,12,30,0.05f,special);
            assertEquals(Math.max(5,9+special),price);
            for(int emeralds=1;emeralds<=64;emeralds++){
                int glass=emeralds*4;
                assertTrue((glass/3*3)/price<emeralds);
            }
        }
        assertEquals(-8,adjust(FARM,5,BOTTLE,9,true,EM,1,12,30,0.05f,-8));
        assertEquals(-8,adjust(TEMPLE,3,BOTTLE,9,true,EM,1,12,30,0.05f,-8));
        assertEquals(-8,adjust(TEMPLE,5,BOTTLE,9,false,EM,1,12,30,0.05f,-8));
        assertEquals(-8,adjust(TEMPLE,5,BOTTLE,8,true,EM,1,12,30,0.05f,-8));
        assertEquals(-8,adjust(TEMPLE,5,BOTTLE,9,true,EM,1,12,29,0.05f,-8));
        assertEquals(-8,adjust(TEMPLE,5,BOTTLE,9,true,EM,1,12,30,0.2f,-8));
        assertEquals(-8,adjust(TEMPLE,5,WART,9,true,EM,1,12,30,0.05f,-8));
        assertEquals(10,StockQuote.after(9,64,12,12,0,-4,0.05f).nextCost());
    }
    @Test void traderStockIsPerEntityNeverRefilledByOpening(){
        var all=EnumSet.noneOf(Swap.class);
        for(int i=0;i<100;i++){
            var id=new UUID(i,0);
            var kind=Swap.choose(id);
            assertSame(kind,Swap.choose(UUID.fromString(id.toString())));
            assertTrue(Swap.collision(EM,kind.input,kind.output));
            assertTrue(road(kind,2).known(ROAD));
            assertFalse(road(kind,1).known(TEMPLE));
            assertFalse(road(kind,3).known(ROAD));
            all.add(kind);
        }
        assertEquals(2,all.size());
        assertTrue(Swap.issue(false,false,6));
        assertFalse(Swap.issue(true,false,6));
        assertFalse(Swap.issue(false,true,7));
        assertFalse(Swap.issue(false,false,0));
        assertFalse(Swap.issue(false,false,64));
        assertFalse(Swap.collision(EM,"",MC+"pufferfish_bucket"));
    }
    @Test void bottleAndCropReservesSurvivePartialSaleAndTheLastSeed(){
        var q=quote(KIT,Map.of(BOTTLE,16,WART,23,EM,17,HONEY,1),TEMPLE,List.of(sale(2,BOTTLE,5,5),sale(3,WART,22,12)));
        assertEquals(12,q.start().free().get(BOTTLE));
        assertEquals(21,q.start().free().get(WART));
        assertEquals(2,q.income());
        assertEquals(0,q.rows().get(1).suggested());
        assertEquals(Map.of(WART,1),q.rows().get(1).offer().missing(q.start().free()));
        assertEquals(0,quote(KIT,Map.of(MC+"potato",26),FARM,List.of(sale(1,MC+"potato",26,12))).income());
        assertEquals(1,quote(KIT,Map.of(MC+"potato",27),FARM,List.of(sale(1,MC+"potato",26,1))).income());
    }
    @Test void useRealGoldAndCarrotsBeforeBuyingOrSelling(){
        var goal=trip(Medicine.MINE,4,false,false);
        var bag=Map.of(GOLD,2,ROOT,25,EM,4);
        var offers=List.of(sale(1,ROOT,22,12),buy(2,3,GOLDEN,3,12));
        var q=quote(goal,bag,FARM,offers);
        assertEquals(2,q.start().convert().get(GOLD));
        assertEquals(22,q.start().free().get(ROOT));
        assertEquals(1,q.income());assertEquals(0,q.spent());
        assertEquals(0,quote(goal,bag,TEMPLE,List.of(sale(1,GOLD,1,3))).income());
        var poor=quote(goal,Map.of(EM,3,ROOT,1),FARM,offers);
        assertEquals(3,poor.spent());
        assertFalse(poor.after().shortfall().containsKey(NUGGET));
        assertFalse(poor.after().shortfall().containsKey(ROOT));
    }
    @Test void doNotCountTheTwoExtraPurchasedCarrotsAsSavedGold(){
        var goal=trip(Medicine.MINE,3,false,false);
        var q=quote(goal,Map.of(GOLD,1,ROOT,1,EM,3),FARM,List.of(buy(2,3,GOLDEN,3,12)));
        assertEquals(Map.of(GOLD,1),q.released());
        assertEquals(2,q.after().free().get(GOLDEN));
        assertEquals(0,q.after().free().get(EM));
        assertEquals(0,q.after().free().get(ROOT));
    }
    @Test void newlyFreedCarrotsAndBottlesCannotBeOfferedAgain(){
        var goal=trip(Medicine.MINE,3,false,false);
        var q=quote(goal,Map.of(ROOT,23,EM,3),FARM,List.of(buy(2,3,GOLDEN,3,12),sale(3,ROOT,22,12)));
        assertEquals(3,q.spent());
        assertEquals(Map.of(ROOT,1),q.released());
        assertEquals(0,q.income());
        assertEquals(22,q.after().free().get(ROOT));
        var sale=quote(KIT,Map.of(BOTTLE,10),TEMPLE,List.of(sale(2,BOTTLE,5,1)));
        assertEquals(1,sale.income());assertEquals(0,sale.after().free().get(BOTTLE));
    }
    @Test void doNotMakeEmeraldsAvailableBeforeASale(){
        var goal=trip(Medicine.HEAL,3,false,false);
        var q=quote(goal,Map.of(MC+"wheat",64,EM,1),FARM,
            List.of(sale(1,MC+"wheat",20,12),buy(2,4,MELON,3,3)));
        assertEquals(3,q.income());assertEquals(0,q.spent());
    }
    @Test void verifiedSugarConversionDoesNotCreateAnEmptyBottle(){
        var goal=trip(Medicine.SWIFT,6,false,false);
        var r=goal.reserve(Map.of(CANE,2,HONEY,3));
        assertEquals(1,r.convert().get(HONEY));
        assertEquals(0,r.free().get(CANE));assertFalse(r.shortfall().containsKey(CANE));
        assertEquals(6,r.shortfall().get(CarePlan.GLASS));
        assertEquals(0,r.free().get(HONEY));
        var off=new ListForTrip(goal.brew(),new Routes(Set.of(),false,false,0,0),2,1);
        assertEquals(2,off.reserve(Map.of(HONEY,3)).shortfall().get(MC+"sugar"));
    }
    @Test void retainFirstCaneAndMushroomWhenBuyingForBrewing(){
        var single=buy(1,1,CANE,1,3);
        var goal=trip(Medicine.SWIFT,3,false,false);
        assertEquals(2,quote(goal,Map.of(EM,3),ROAD,List.of(single)).spent());
        assertEquals(0,quote(goal,Map.of(EM,1),ROAD,List.of(single)).spent());
        assertEquals(1,quote(goal,Map.of(EM,1,CANE,1),ROAD,List.of(single)).spent());
        assertEquals(2,quote(trip(Medicine.HIDE,3,false,false),Map.of(EM,3),ROAD,List.of(buy(1,1,CAP,1,3))).spent());
    }
    @Test void traderPaymentsRespectHoneyAndNeitherReturnNorSubstituteContainers(){
        var goal=trip(Medicine.HIDE,3,false,false);
        var asks=List.of(road(Swap.FOREST,2));
        assertEquals(0,quote(goal,Map.of(EM,3,HONEY,2),ROAD,asks).spent());
        var ok=quote(goal,Map.of(EM,3,HONEY,3,EYE,0,MC+"sugar",1),ROAD,asks);
        assertEquals(1,ok.spent());
        assertFalse(ok.after().shortfall().containsKey(CAP));
        assertEquals(ok.start().shortfall().get(CarePlan.GLASS),ok.after().shortfall().get(CarePlan.GLASS));
        assertEquals(0,quote(goal,Map.of(EM,2,COMB,10),ROAD,asks).spent());
    }
    @Test void merchantLotsOnlyCountMissingTargetsAndVerifiedTransforms(){
        var goal=trip(Medicine.HEAL,6,true,true);
        var asks=List.of(buy(1,4,GLOW,1,8),buy(2,4,GLOW,1,8));
        assertEquals(4,quote(goal,Map.of(EM,20),TEMPLE,asks).spent());
        assertEquals(0,quote(goal,Map.of(EM,20,GLOW,1),TEMPLE,asks).spent());
        var none=new ListForTrip(goal.brew(),new Routes(Set.of(),false,false,0,0),2,1);
        assertEquals(0,quote(none,Map.of(EM,20),TEMPLE,asks).spent());
        var wheel=new ListForTrip(goal.brew(),new Routes(Set.of(),false,false,3,0),2,1);
        assertEquals(3,wheel.routes().dust());assertEquals(4,goal.routes().dust());
        assertEquals(0,quote(goal,Map.of(EM,3),TEMPLE,asks).spent());
    }
    @Test void preparedPotionsAndMealsReduceTripsButNotEnhancedDemand(){
        var stock=new Stock(2,1,0,1,1,0);
        var ready=new ListForTrip(plan(Medicine.DIVE,stock,3,false,false),ALL,1,1);
        var more=new ListForTrip(plan(Medicine.DIVE,stock,3,true,false),ALL,1,1);
        var bag=Map.of(EM,8,COMB,8);
        assertEquals(0,quote(ready,bag,ROAD,List.of(road(Swap.COAST,2))).spent());
        assertEquals(2,quote(more,bag,ROAD,List.of(road(Swap.COAST,2))).spent());
        assertEquals(0,quote(more,bag,ROAD,List.of(road(Swap.COAST,0))).spent());
        assertEquals(0,quote(more,bag,ROAD,List.of(buy(1,2,MC+"pufferfish_bucket",1,4))).spent());
    }
    @Test void livePricesSoldOutAndDuplicateSlotsNeverDoubleCountGoods(){
        var first=sale(1,BOTTLE,5,2);
        var second=sale(2,BOTTLE,6,1);
        var q=quote(KIT,Map.of(BOTTLE,21),TEMPLE,List.of(first,first,second,sale(3,BOTTLE,5,0)));
        assertEquals(3,q.rows().size());assertEquals(3,q.income());
        assertEquals(0,q.rows().get(2).possible());
        assertFalse(new Offer(2,EM,1,0,"",0,GLOW,1,1,4).known(TEMPLE));
        assertFalse(new Offer(2,EM,1,1,COMB,1,FISH,1,1,2).known(ROAD));
        assertFalse(new Offer(2,GOLD,1,1,COMB,1,EM,1,1,2).known(TEMPLE));
        assertThrows(IllegalArgumentException.class,()->quote(KIT,Map.of(),TEMPLE,Collections.nCopies(101,first)));
    }
    @Test void cashAndHoneycombAreNeverCommittedTwice(){
        var goal=trip(Medicine.DIVE,8,true,false);
        for(int e=0;e<=8;e++)for(int h=0;h<=8;h++)for(int left=0;left<=2;left++){
            var q=quote(goal,Map.of(EM,e,COMB,h),ROAD,List.of(road(Swap.COAST,left),
                new Offer(8,EM,2,2,COMB,2,FISH,1,2,2)));
            int limited=Math.min(3,left+2);
            assertEquals(2*Math.min(limited,Math.min(e/2,h/2)),q.spent());
            assertTrue(q.spent()<=e && q.spent()<=h);
        }
    }
    @Test void bothBrewingMethodsProtectBottlesAcrossTheWholePriceRange(){
        for(int bottles=0;bottles<=40;bottles++)for(int n=0;n<4;n++)for(int price=5;price<=9;price++)
            for(boolean plant:List.of(false,true)){
                var q=quote(trip(Medicine.DIVE,4,false,plant),Map.of(BOTTLE,bottles,HONEY,n),TEMPLE,
                    List.of(sale(1,BOTTLE,price,1),sale(2,BOTTLE,price,12)));
                assertEquals(Math.max(0,bottles-4-Math.max(0,2-n))/price,q.income());
            }
    }
    @Test void menuAndPlayerIdentityAndRestocksStayLocal(){
        var visits=new MarketVisits<String,String,String>();
        var goal=new MarketVisits.Goal(Medicine.DIVE,true,true,true);
        assertEquals("market dive long plus plant",goal.key());
        visits.select("a",goal,Integer.MAX_VALUE-2,1);
        assertEquals(goal,visits.current("a",Integer.MIN_VALUE+5));
        assertNull(visits.current(new String("a"),0));
        assertNull(visits.current("a",Integer.MIN_VALUE+1200));
        visits.start("a","shop","priest",TEMPLE,goal);
        var o=sale(1,BOTTLE,5,1);
        var next=StockQuote.after(9,64,11,12,0,-4,0.05f);
        visits.trade("a","shop","other",TEMPLE,o,next);
        visits.trade("b","shop","priest",TEMPLE,o,next);
        visits.trade("a",new String("shop"),"priest",TEMPLE,o,next);
        visits.trade("a","shop","priest",TEMPLE,o,next);
        assertNull(visits.close("a","wrong"));
        var r=visits.close("a","shop").receipt();
        assertEquals(1,r.trades);assertEquals(1,r.earned);assertEquals(5,r.inputs.get(BOTTLE));assertEquals(next,r.projection);
        assertNull(visits.close("a","shop"));
        visits.start("b","shop","trader",ROAD,goal);
        visits.trade("b","shop","trader",ROAD,road(Swap.COAST,0),next);
        var b=visits.close("b","shop").receipt();
        assertNull(b.projection);assertEquals(2,b.paid);assertEquals(1,b.outputs.get(FISH));
        visits.select("b",goal,2,5);visits.leave("b");
        assertNull(visits.current("b",3));
        visits.select("a",goal,4,5);visits.reset();
        assertNull(visits.current("a",5));
    }
}
