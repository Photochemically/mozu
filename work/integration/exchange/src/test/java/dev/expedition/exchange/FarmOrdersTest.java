package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.FarmOrders.*;

class FarmOrdersTest {
    static Map<String,JsonElement> files() throws Exception {
        var files=ArmorWorkshopTest.files();
        for(var row:List.of("master_books manuals","master_materials materials","precision_supply wheels","farm_orders farm")){
            var parts=row.split(" ");
            files.put(parts[1],CatalogTest.read(parts[0],parts[1]));
        }
        return files;
    }
    static Catalog readAll(Map<String,JsonElement> data){
        return Catalog.load(data::get,data::containsKey,(n,e)->fail(n,e)).catalog();
    }
    static List<TradeDesk.Row> rows() throws Exception {
        return TradeDesk.rows(readAll(files()),null).stream().filter(FarmOrders::farm).toList();
    }
    @Test void addsOnlySixOrdersOnExistingResidents() throws Exception {
        var data=files();
        var live=readAll(data);
        assertTrue(enabled(live));
        assertEquals(34,live.orders().size());
        assertEquals(33,live.demand().size());
        assertEquals(6,rows().size());
        for(var offer:SERVICES){
            assertFalse(offer.matches("minecraft:farmer",5));
            assertFalse(offer.matches("immersiveengineering:"+offer.job(),1));
            assertTrue(offer.matches("immersiveengineering:"+offer.job(),2));
            assertTrue(offer.present(offer.input().item(),CURRENCY,offer.result().item()));
        }
        for(var b:BASKETS){
            assertFalse(b.matches("minecraft:farmer",5));
            assertTrue(b.matches("immersiveengineering:"+b.job(),5));
            assertTrue(b.present(b.goods().item(),b.support().item(),CURRENCY));
        }
        var farm=data.remove("farm");
        var prior=readAll(data);
        assertFalse(enabled(prior));
        assertEquals(prior.nodes(),live.nodes());
        assertEquals(prior.orders(),live.orders().subList(0,31));
        assertEquals(prior.demand(),live.demand().subList(0,30));
        assertThrows(IllegalArgumentException.class,()->extend(live,farm));
        assertThrows(IllegalArgumentException.class,()->extend(Catalog.EMPTY,farm));
        assertTrue(enabled(extend(Catalog.read(CatalogTest.trades(),null),farm)));
    }

    @Test void invalidPackNeverPartiallyReplacesExistingTerms() throws Exception {
        for(String change:List.of("lots","cheap","units","wrong","duplicate","swap","extra","missing","invalid")){
            var data=files();
            var root=data.remove("farm").getAsJsonObject();
            var prior=readAll(data);
            var offers=root.getAsJsonArray("orders");
            var crop=offers.get(0).getAsJsonObject();
            var basket=root.getAsJsonArray("demand").get(0).getAsJsonObject();
            switch(change){
                case "lots" -> crop.addProperty("uses",3);
                case "cheap" -> crop.getAsJsonObject("input").addProperty("count",1);
                case "units" -> basket.getAsJsonObject("goods").addProperty("count",8);
                case "wrong" -> crop.getAsJsonObject("result").addProperty("item","minecraft:diamond");
                case "duplicate" -> offers.add(crop.deepCopy());
                case "swap" -> {var a=basket.remove("support");basket.add("support",basket.remove("goods"));basket.add("goods",a);}
                case "extra" -> root.addProperty("extra",true);
                case "missing" -> root.remove("demand");
                case "invalid" -> root.addProperty("schema","1");
            }
            data.put("farm",root);
            var bad=new ArrayList<String>();
            var result=Catalog.load(data::get,data::containsKey,(name,e)->bad.add(name));
            assertEquals(List.of("farm"),bad,change);
            assertEquals(prior,result.catalog());
        }
    }
    @Test void invalidNeighbourPreventsNewListingsAndNextReloadRecovers() throws Exception {
        var data=files();
        var wheels=data.put("wheels",JsonNull.INSTANCE);
        var broken=Catalog.load(data::get,data::containsKey,(name,e)->{});
        assertEquals(List.of("wheels","farm"),broken.invalid());
        assertFalse(enabled(broken.catalog()));
        data.put("wheels",wheels);
        var rebuilt=readAll(data);
        assertTrue(enabled(rebuilt));
        assertEquals(6,TradeDesk.rows(rebuilt,null).stream().filter(FarmOrders::farm).count());
        data.remove("farm");
        assertFalse(enabled(readAll(data)));
    }
    @Test void rejectsBuybackAndCompetingListings() throws Exception {
        var data=files();
        var farm=data.remove("farm");
        var live=readAll(data);
        var item=new Bundle("minecraft:stone",1);
        for(var s:SERVICES){
            for(boolean swapped:List.of(true,false)){
                var demand=new Demand("electrician",2,swapped?item:s.result(),swapped?s.result():item,1,2,4);
                var unsafe=new Catalog(live.orders(),live.nodes(),List.of(demand));
                assertThrows(IllegalArgumentException.class,()->extend(unsafe,farm));
            }
        }
        for(var b:BASKETS){
            var orders=new ArrayList<>(live.orders());
            orders.add(new Order("engineer",3,1,item,b.goods(),3,4));
            assertThrows(IllegalArgumentException.class,()->extend(new Catalog(orders,List.of(),List.of()),farm));
        }
    }
    @Test void noAdvanceOnSalesAndKeepSeedsAndMeals() throws Exception {
        var rows=rows();
        Map<String,Integer> bag=new HashMap<>(Map.of("minecraft:bread",4,"minecraft:baked_potato",20,
            "minecraft:wheat_seeds",19,"minecraft:sweet_berries",11,"minecraft:apple",4));
        var result=plan(rows,b->bag.getOrDefault(b.item(),0));
        assertEquals(1,result.stream().mapToInt(TradeDesk.Plan::emeralds).sum());
        assertEquals(1,result.stream().mapToInt(TradeDesk.Plan::batches).sum());
        bag.put(CURRENCY,2);
        var second=plan(rows,b->bag.getOrDefault(b.item(),0));
        assertEquals(List.of(1,0,0,0,1,0),second.stream().map(TradeDesk.Plan::batches).toList());
        assertEquals(1,second.get(3).right());
        assertEquals(1,second.get(5).right());
        bag.put("minecraft:bread",3);
        assertEquals(0,plan(rows,b->bag.getOrDefault(b.item(),0)).get(0).batches());
    }
    @Test void limitedEmeraldsRotateAndRespectStock() throws Exception {
        var rows=rows();
        for(int n=0;n<9;n++){
            final int funds=n;
            var reads=new HashSet<String>();
            var plan=plan(rows,b->{assertTrue(reads.add(b.item()));return b.item().equals(CURRENCY)?funds:128;});
            assertEquals(Math.min(n,6),plan.stream().filter(p->!p.row().buying()).mapToInt(TradeDesk.Plan::batches).sum());
            for(int i=0;i<3;i++){
                assertEquals(2,plan.get(i).batches());
                assertEquals(Math.min(2,(n+2-i)/3),plan.get(3+i).batches());
            }
        }
    }
}
