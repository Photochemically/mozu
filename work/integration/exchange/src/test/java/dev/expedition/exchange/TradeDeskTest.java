package dev.expedition.exchange;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.Catalog.*;

class TradeDeskTest {
    private static JsonObject barter() throws Exception {
        return CatalogTest.read("field_barter","barter");
    }
    private static Catalog full() throws Exception {
        return RefitTest.base().withRefit(RefitTest.extra()).withBarter(barter());
    }

    @Test void fiveResidentStocksAndOnePackingListWithUnchangedAdvancedTrades() throws Exception {
        var existing=RefitTest.base().withRefit(RefitTest.extra());
        var current=full();
        assertEquals(existing.nodes(),current.nodes());
        assertEquals(existing.orders(),current.orders());
        assertEquals(existing.demand(),current.demand().subList(0,10));
        assertEquals(15,current.demand().size());
        assertEquals(31,TradeDesk.rows(current,null).size());
        for(var job:JOBS){
            var rows=TradeDesk.rows(current,job);
            assertEquals(7,rows.size());
            var starter=current.demand().stream().filter(r->r.matches("immersiveengineering:"+job,1)).toList();
            assertEquals(1,starter.size());
            var b=starter.get(0);
            assertEquals(new Bundle("minecraft:rotten_flesh",24),b.goods());
            assertEquals(new Bundle("minecraft:bone",8),b.support());
            assertTrue(b.present(b.goods().item(),b.support().item(),CURRENCY));
            assertEquals(3,b.uses()*b.emeralds());
            assertEquals(12,b.uses()*b.xp());
            assertFalse(b.matches("minecraft:"+job,5));
        }
        for(var o:current.orders())assertTrue(o.present(o.input().item(),CURRENCY,o.result().item()));
    }

    @Test void reloadDoesNotLeakBarterAndBadFilesDoNotRemoveExistingStock() throws Exception {
        var data=new HashMap<>(Map.of("barter",barter(),"careers",CatalogTest.trades(),"choices",CatalogTest.choices(),
            "demand",DemandTest.input(),"refit",RefitTest.extra()));
        var errors=new ArrayList<String>();
        java.util.function.Supplier<Catalog> load=()->Catalog.load(data::get,data::containsKey,(n,e)->errors.add(n)).catalog();
        assertEquals(full(),load.get());
        data.remove("barter");
        var old=load.get();
        assertEquals(10,old.demand().size());
        assertTrue(errors.isEmpty());
        for(String key:List.of("uses","xp","emeralds","unexpected")){
            var bad=barter();
            bad.addProperty(key,5);
            data.put("barter",bad);
            assertEquals(old,load.get());
        }
        assertEquals(Collections.nCopies(4,"barter"),errors);
        data.put("barter",barter());
        data.put("demand",new JsonObject());
        assertTrue(load.get().demand().isEmpty());
        assertTrue(errors.contains("demand"));
    }

    @Test void noCheapAlternativeOrDuplicateEvenForSwappedIngredients() throws Exception {
        var current=full();
        assertThrows(IllegalArgumentException.class,()->current.withBarter(barter()));
        for(String key:List.of("support","goods")){
            var bad=barter();
            bad.getAsJsonObject(key).addProperty("count",1);
            assertThrows(IllegalArgumentException.class,()->EMPTY.withBarter(bad));
            var duplicate=DemandTest.input();
            var d=duplicate.getAsJsonArray("demand").get(0).getAsJsonObject();
            d.add("support",barter().get("goods"));
            d.add("goods",barter().get("support"));
            assertThrows(IllegalArgumentException.class,()->EMPTY.withDemand(duplicate).withBarter(barter()));
            var shop=CatalogTest.trades();
            shop.getAsJsonArray("orders").get(0).getAsJsonObject().add("result",barter().get(key));
            assertThrows(IllegalArgumentException.class,()->Catalog.read(shop,null).withBarter(barter()));
        }
    }

    @Test void quoteBothInputsCapByStockAndNeverSumCompetingPlans() throws Exception {
        var stock=TradeDesk.rows(full(),null);
        var starter=stock.stream().filter(r->r.job().equals("all")).findFirst().orElseThrow();
        var shortByOne=TradeDesk.calculate(starter,8,23,3);
        assertEquals(0,shortByOne.batches());
        assertEquals(1,shortByOne.right());
        assertEquals(3,TradeDesk.calculate(starter,64,96,3).batches());
        assertEquals(0,TradeDesk.calculate(starter,64,96,0).batches());
        assertEquals(1,TradeDesk.calculate(starter,15,96,3).batches());
        var inventory=Map.of("minecraft:rotten_flesh",24,"minecraft:bone",8,"minecraft:gold_ingot",2,CURRENCY,3);
        var plans=TradeDesk.select(stock,null,b->inventory.getOrDefault(b.item(),0));
        assertEquals(starter,plans.get(0).row());
        assertEquals(3,plans.stream().filter(p->p.batches()>0).count());
        assertEquals(3,inventory.get(CURRENCY));
    }

    @Test void handSearchWorksForProductsInputsAndSupportsWithoutConflatingMods() throws Exception {
        var rows=TradeDesk.rows(full(),null);
        for(String id:List.of("minecraft:bone","minecraft:rotten_flesh","create:electron_tube","create:gearbox")){
            var found=TradeDesk.select(rows,id,b->0);
            assertEquals(1,found.size(),id);
            assertEquals(0,found.get(0).batches());
        }
        for(String id:List.of(CURRENCY,"immersiveengineering:electron_tube","minecraft:air"))
            assertTrue(TradeDesk.select(rows,id,b->64).isEmpty());
        assertTrue(TradeDesk.select(rows,"create:iron_sheet",b->10).stream().noneMatch(p->p.row().buying()));
        assertEquals(1,TradeDesk.select(rows,"immersiveengineering:plate_iron",b->10).size());
    }

    @Test void alternativesAndSimultaneousStagesKeepTheirActualGrouping() throws Exception {
        var current=full().withRoutes(CatalogTest.routes());
        var node=current.nodes().stream().filter(n->n.id().equals("master")).findFirst().orElseThrow();
        assertTrue(Trail.missing(node.requirements(),id->id.endsWith("/resonance")).isEmpty());
        var work=current.nodes().stream().filter(n->n.id().equals("works")).findFirst().orElseThrow();
        assertEquals(List.of(List.of("expedition:progression/assembly","expedition:progression/arcana")),
                Trail.missing(work.requirements(),id->id.endsWith("/mid_processing")));
        var required=new String[][]{{"a","b"},{"c"}};
        assertEquals(List.of(List.of("c")),Trail.remaining(required,Set.of("b")));
        assertTrue(Trail.remaining(required,Set.of("c","a")).isEmpty());
    }

    private static Trail.Route path(String id,int total,int hits) {
        return new Trail.Route(id,total,java.util.Collections.nCopies(total-hits,List.of("pending")));
    }
    @Test void suggestionsPreferPartialRoutesAndNeverAskForAnAlreadySatisfiedBranch() {
        var base=path("base",1,0);
        var industry=path("industry",5,3);
        var mystic=path("mystic",3,2);
        var missing=path("unavailable",0,0);
        assertFalse(missing.finished());
        assertEquals(mystic,Trail.preferred(List.of(List.of(missing,industry,mystic))));
        assertEquals(base,Trail.preferred(List.of(List.of(base),List.of(mystic,path("other",1,1)))));
        assertNull(Trail.preferred(List.of(List.of(missing,path("done",3,3)))));
        assertEquals(base,Trail.preferred(List.of(List.of(missing,base))));
        assertEquals(base,Trail.preferred(List.of(List.of(base,path("long",5,0)))));
        assertEquals(mystic,Trail.preferred(List.of(List.of(path("long",6,4),mystic))));
        assertEquals(missing,Trail.preferred(List.of(List.of(missing))));
    }
    @Test void liveCriteriaUseActualCountsAndItemAlternatives() throws Exception {
        var resources=JsonParser.parseString(Files.readString(Path.of(System.getProperty("modulesDir"),"progression.json")))
                .getAsJsonObject().getAsJsonObject("resources");
        var trigger=resources.getAsJsonObject("kubejs/data/expedition/advancements/progression/mid_processing.json")
                .getAsJsonObject("criteria").getAsJsonObject("materials");
        assertEquals(List.of(List.of(new Bundle("dimdoors:stable_fabric",4)),
                List.of(new Bundle("born_in_chaos_v1:dark_metal_ingot",1))),Trail.items(trigger));
        var first=resources.getAsJsonObject("kubejs/data/expedition/advancements/progression/early_crafting.json")
                .getAsJsonObject("criteria").getAsJsonObject("crafted_any");
        assertEquals(4,Trail.items(first).get(0).size());
    }

    @Test void filteredOrCustomConditionsFallBackToTheAdvancement() {
        var example=JsonParser.parseString("""
            {"trigger":"minecraft:inventory_changed","conditions":{"player":null,
             "items":[{"items":["example:item"],"durability":null,"nbt":null,"count":{"min":2}}]}}
            """).getAsJsonObject();
        assertEquals(2,Trail.items(example).get(0).get(0).count());
        for(String field:List.of("nbt","durability","tag","enchantments","potion")){
            var test=example.deepCopy();
            test.getAsJsonObject("conditions").getAsJsonArray("items").get(0).getAsJsonObject().addProperty(field,"extra");
            assertTrue(Trail.items(test).isEmpty());
        }
        example.addProperty("trigger","example:custom");
        assertTrue(Trail.items(example).isEmpty());
        assertTrue(Trail.items(new JsonObject()).isEmpty());
    }
}
