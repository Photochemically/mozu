package dev.expedition.exchange;

import java.util.*;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RefitTest {
    static JsonObject extra() throws Exception {
        return CatalogTest.read("reclaimed_orders","refit");
    }
    static Catalog base() throws Exception {
        return Catalog.read(CatalogTest.trades(),CatalogTest.choices()).withDemand(CatalogTest.read("workshop_demand","demand"));
    }

    @Test void allFiveRefitsCoexistWithStockAndNeverChangeLegacyRows() throws Exception {
        var base=base();
        var catalog=base.withRefit(extra());
        assertEquals(20,catalog.orders().size());
        assertEquals(base.demand(),catalog.demand());
        assertEquals(base.nodes(),catalog.nodes());
        assertTrue(catalog.orders().containsAll(base.orders()));
        for(String job:Catalog.JOBS){
            var set=catalog.orders().stream().filter(o->o.job().equals(job)).toList();
            assertEquals(4,set.size());
            var add=set.stream().filter(o->!base.orders().contains(o)).findFirst().orElseThrow();
            String full="immersiveengineering:"+job;
            assertFalse(add.matches(full,add.level()-1));
            assertTrue(add.matches(full,add.level()));
            assertTrue(add.present("minecraft:emerald",add.input().item(),add.result().item()));
            assertFalse(add.present("minecraft:emerald",add.result().item(),add.input().item()));
        }
        var copy=extra();
        assertThrows(IllegalArgumentException.class,()->catalog.withRefit(copy));
    }

    @Test void rejectBadRankStockCurrencyOverlapAndBuybackAtomically() throws Exception {
        var base=base();
        for(var key:List.of("level","uses","xp","support","goods","input","block")){
            var data=extra();
            var row=data.getAsJsonArray("orders").get(0).getAsJsonObject();
            switch(key) {
                case "level" -> row.addProperty(key,3);
                case "uses" -> row.addProperty(key,5);
                case "xp" -> row.addProperty(key,11);
                case "input" -> row.getAsJsonObject(key).addProperty("item",base.orders().get(0).input().item());
                case "block" -> row.getAsJsonObject("result").addProperty("item","minecraft:emerald_block");
                default -> row.getAsJsonObject("result").addProperty("item",key.equals("support")?
                        base.demand().get(0).support().item():base.demand().get(0).goods().item());
            }
            assertThrows(IllegalArgumentException.class,()->base.withRefit(data),key);
        }
        assertEquals(15,base.orders().size());
    }

    @Test void malformedExtensionDoesNotTakeDownRegularOffersOrBypassBrokenDependencies() throws Exception {
        var docs=new HashMap<String,JsonElement>();
        docs.put("careers",CatalogTest.trades());
        docs.put("demand",CatalogTest.read("workshop_demand","demand"));
        docs.put("refit",JsonNull.INSTANCE);
        var broken=Catalog.load(docs::get,docs::containsKey,(n,e)->{});
        assertEquals(List.of("refit"),broken.invalid());
        assertEquals(15,broken.catalog().orders().size());
        assertEquals(10,broken.catalog().demand().size());
        docs.put("refit",extra());
        assertEquals(20,Catalog.load(docs::get,docs::containsKey,(n,e)->fail(e)).catalog().orders().size());
        docs.put("demand",JsonNull.INSTANCE);
        assertEquals(List.of("demand","refit"),Catalog.load(docs::get,docs::containsKey,(n,e)->{}).invalid());
        docs.remove("demand");
        docs.remove("careers");
        assertEquals(5,Catalog.load(docs::get,docs::containsKey,(n,e)->fail(e)).catalog().orders().size());
    }
}
