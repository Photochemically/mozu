package dev.expedition.exchange;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DemandTest {
    static JsonObject input() throws IOException {
        return CatalogTest.read("workshop_demand","demand");
    }
    static Catalog all() throws IOException {
        return Catalog.read(CatalogTest.trades(), CatalogTest.choices()).withDemand(input());
    }

    @Test void missingMalformedAndDisabledSourcesAreDistinctAndReloadIsFresh() throws Exception {
        Map<String,JsonElement> docs=new HashMap<>();
        docs.put("careers",CatalogTest.trades());
        docs.put("choices",CatalogTest.choices());
        var errors=new ArrayList<String>();
        var disabled=Catalog.load(docs::get,docs::containsKey,(name,error)->errors.add(name));
        assertTrue(disabled.invalid().isEmpty());
        assertEquals(15,disabled.catalog().orders().size());
        var unreadable=Catalog.load(docs::get,key->true,(name,error)->errors.add(name));
        assertEquals(List.of("demand","service","refit","barter","routes","tempering","outfits","relics","manuals","suits","weaves","materials","wheels","farm","surveys","roster","loadout","fitting","decisions","receipts","rations","finds","departures","logistics","journey","bestiary","discoveries","haul","goals","coordination","notes","outlook","depot","stations","tasks","batches","atlas","brewing","care","market","wandering","coast","orchard","field_path","first_steps"),unreadable.invalid());
        assertEquals(FirstSteps.Rule.OFF,unreadable.firstSteps());
        assertEquals(0,unreadable.refillSeconds());
        assertTrue(unreadable.bestiary().pages().isEmpty());
        assertTrue(unreadable.discovery().pages().isEmpty());
        assertEquals(0,unreadable.haulPage());
        assertEquals(0,unreadable.notePage());
        assertEquals(0,unreadable.outlookPage());
        assertFalse(unreadable.depot().enabled());
        assertFalse(unreadable.stations().enabled());
        assertEquals(0,unreadable.taskMinutes());
        assertEquals(0,unreadable.batchLimit());
        assertEquals(0,unreadable.goalPage());
        assertEquals(CrewRules.OFF,unreadable.coordination());
        assertFalse(unreadable.logistics().enabled());
        assertEquals(disabled.catalog(),unreadable.catalog());
        docs.put("demand",input());
        docs.put("careers",JsonNull.INSTANCE);
        var invalid=Catalog.load(docs::get,docs::containsKey,(name,error)->errors.add(name));
        assertEquals(List.of("careers","demand"),invalid.invalid());
        assertEquals(4,invalid.catalog().nodes().size());
        assertTrue(invalid.catalog().orders().isEmpty() && invalid.catalog().demand().isEmpty());
        docs.put("careers",CatalogTest.trades());
        docs.put("choices",new JsonObject());
        var partial=Catalog.load(docs::get,docs::containsKey,(name,error)->errors.add(name));
        assertEquals(List.of("choices"),partial.invalid());
        assertEquals(10,partial.catalog().demand().size());
        assertTrue(partial.catalog().nodes().isEmpty());
        docs.put("choices",CatalogTest.choices());
        var fixed=Catalog.load(docs::get,docs::containsKey,(name,error)->errors.add(name));
        assertEquals(all(),fixed.catalog());
        assertTrue(fixed.invalid().isEmpty());
        var expectedErrors=new ArrayList<>(unreadable.invalid());
        expectedErrors.addAll(List.of("careers","demand","choices"));
        assertEquals(expectedErrors,errors);
    }

    @Test void standaloneAndDisabledDataAreIndependent() throws Exception {
        var bare=Catalog.EMPTY.withDemand(input());
        assertEquals(10,bare.demand().size());
        assertEquals(5,bare.professions().size());
        assertTrue(bare.nodes().isEmpty() && bare.orders().isEmpty());
        var data=all();
        assertEquals(data.professions(),bare.professions());
        assertThrows(UnsupportedOperationException.class,()->data.demand().clear());
        var off=data.withDemand(null);
        assertEquals(15,off.orders().size());
        assertEquals(4,off.nodes().size());
        assertTrue(off.demand().isEmpty());
        assertEquals(data,off.withDemand(input()));
    }

    @Test void oneNewRowPerLevelAndNoCrossProfessionLeak() throws Exception {
        var data=all();
        for (String name:Catalog.JOBS) {
            String job="immersiveengineering:"+name;
            for (int level=0;level<=6;level++) {
                final int rank=level;
                assertEquals(rank>5?0:rank/2,data.demand().stream().filter(r->r.matches(job,rank)).count());
                assertEquals(rank>5?0:(rank+1)/2,data.orders().stream().filter(r->r.matches(job,rank)).count());
            }
        }
        for(var d:data.demand()) {
            assertFalse(d.matches("minecraft:"+d.job(),5));
            assertFalse(d.matches("immersiveengineering:unknown",5));
        }
    }

    @Test void identityIgnoresPriceUsesAndSwappedSlotsButKeepsForeignOffers() throws Exception {
        for (var d:all().demand()) {
            var a=d.support().item();
            var b=d.goods().item();
            assertTrue(d.present(a,b,"minecraft:emerald"));
            assertTrue(d.present(b,a,"minecraft:emerald"));
            assertFalse(d.present(a,b,"minecraft:iron_ingot"));
            assertFalse(d.present(a,"minecraft:air","minecraft:emerald"));
            assertFalse(d.present("minecraft:air",b,"minecraft:emerald"));
        }
    }

    @Test void noDirectResaleEvenWhenFirstSlotCostsOne() throws Exception {
        var data=all();
        for (var source:data.orders()) for(var field:List.of("support","goods")) {
            var doc=input();
            doc.getAsJsonArray("demand").get(0).getAsJsonObject().getAsJsonObject(field)
                .addProperty("item",source.result().item());
            assertThrows(IllegalArgumentException.class,()->data.withDemand(doc));
        }
        for(String id:List.of("minecraft:emerald","minecraft:emerald_block","minecraft:air","create:andesite_casing")){
            var doc=input();
            doc.getAsJsonArray("demand").get(0).getAsJsonObject().getAsJsonObject("support").addProperty("item",id);
            assertThrows(IllegalArgumentException.class,()->Catalog.EMPTY.withDemand(doc));
        }
    }

    @Test void badRankStockPriceAndAmbiguousPairsNeverPartiallyReplaceData() throws Exception {
        var base=all();
        for(String field:List.of("xp","level","uses","emeralds","unexpected")) {
            var doc=input();
            doc.getAsJsonArray("demand").get(8).getAsJsonObject().addProperty(field,
                switch(field) { case "level" -> 3; case "uses" -> 5; case "emeralds" -> 2; default -> 11; });
            assertThrows(IllegalArgumentException.class,()->base.withDemand(doc));
        }
        var doc=input();
        var first=doc.getAsJsonArray("demand").get(0).getAsJsonObject();
        var last=doc.getAsJsonArray("demand").get(9).getAsJsonObject();
        last.add("goods",first.get("support"));
        last.add("support",first.get("goods"));
        assertThrows(IllegalArgumentException.class,()->base.withDemand(doc));
        assertEquals(all(),base);
    }
}
