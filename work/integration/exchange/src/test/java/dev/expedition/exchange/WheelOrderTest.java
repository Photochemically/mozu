package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.WheelOrder.*;

class WheelOrderTest {
    private static Map<String,JsonElement> files() throws Exception {
        var files=ArmorWorkshopTest.files();
        files.put("manuals",CatalogTest.read("master_books","manuals"));
        files.put("materials",CatalogTest.read("master_materials","materials"));
        files.put("wheels",CatalogTest.read("precision_supply","wheels"));
        return files;
    }
    @Test void identicalOutputQuantitiesAcrossAllStandardWorkshopRecipes() throws Exception {
        var all=files();
        var live=Catalog.load(all::get,all::containsKey,(n,e)->fail(n,e)).catalog();
        var targets=live.orders().stream().map(o->o.result().item()).filter(id->OrderBench.recipe(id)!=null).toList();
        assertEquals(13,targets.size());
        assertEquals(13,new HashSet<>(targets).size());
        assertEquals(3,OrderBench.batches(9,3,3));
        assertEquals(2,OrderBench.batches(4,2,3));
        assertEquals(10,OrderBench.batches(10,1,2));
        assertEquals(0,OrderBench.batches(1,2,3));
        assertEquals(0,OrderBench.batches(9,2,1));
        assertEquals(0,OrderBench.batches(10,1,3));
        assertNull(OrderBench.recipe(ForgePlan.MECHANISM));
    }
    @Test void oneOptionalLotDoesNotReplaceTheMechanicalArm() throws Exception {
        var all=files();
        var live=Catalog.load(all::get,all::containsKey,(n,e)->fail(n,e)).catalog();
        assertEquals(31,live.orders().size());
        assertEquals(30,live.demand().size());
        assertEquals(1,live.orders().stream().filter(LOT::equals).count());
        assertTrue(live.orders().stream().noneMatch(o->o.result().item().equals(ForgePlan.MECHANISM)));
        assertTrue(LOT.present(Catalog.CURRENCY,ALLOY,SMALL));
        assertTrue(LOT.present(ALLOY,Catalog.CURRENCY,SMALL));
        var entry=all.remove("wheels");
        assertThrows(IllegalArgumentException.class,()->extend(live,entry));
        assertEquals(30,Catalog.load(all::get,all::containsKey,(n,e)->fail(n,e)).catalog().orders().size());
        assertThrows(IllegalArgumentException.class,()->extend(Catalog.EMPTY,entry));
    }
    @Test void changedEconomyRejectsOnlyTheOptionalListing() throws Exception {
        for(String kind:List.of("price","extra","volume","direct","reduced","support")){
            var all=files();
            var wheel=all.get("wheels").getAsJsonObject().getAsJsonArray("orders");
            var row=wheel.get(0).getAsJsonObject();
            var buys=all.get("demand").getAsJsonObject().getAsJsonArray("demand");
            var sale=buys.asList().stream().map(JsonElement::getAsJsonObject)
                .filter(r->r.getAsJsonObject("goods").get("item").getAsString().equals(LARGE)).findFirst().orElseThrow();
            switch(kind){
                case "price" -> row.addProperty("emeralds",1);
                case "extra" -> wheel.add(row.deepCopy());
                case "volume" -> row.getAsJsonObject("result").addProperty("count",11);
                case "direct" -> sale.getAsJsonObject("goods").addProperty("item",SMALL);
                case "reduced" -> sale.getAsJsonObject("goods").addProperty("count",5);
                case "support" -> sale.getAsJsonObject("support").addProperty("item",SMALL);
            }
            var load=Catalog.load(all::get,all::containsKey,(n,e)->{});
            assertEquals(List.of("wheels"),load.invalid(),kind);
            assertEquals(30,load.catalog().orders().size());
        }
    }
    @Test void exactIdentityAndWorstDiscountKeepLongRunBuybackNegative() {
        String job="immersiveengineering:machinist";
        for(int n=1;n<=6;n++)
            assertEquals(n>=3 && n<=5,matches(job,n,Catalog.CURRENCY,3,ALLOY,3,SMALL,10,2,5,.05f,true));
        assertFalse(matches(job,3,Catalog.CURRENCY,3,ALLOY,3,SMALL,10,2,5,.05f,false));
        assertFalse(matches(job,3,Catalog.CURRENCY,3,ALLOY,2,SMALL,10,2,5,.05f,true));
        assertFalse(matches(job,3,Catalog.CURRENCY,3,ALLOY,3,LARGE,10,2,5,.05f,true));
        for(int i=-128;i<=32;i++){
            int pay=LOT.emeralds()+discount(i);
            assertEquals(Math.max(FLOOR,3+i),pay);
            for(int lots=1;lots<=120;lots++)assertTrue(lots*10/6<lots*pay);
        }
    }
}
