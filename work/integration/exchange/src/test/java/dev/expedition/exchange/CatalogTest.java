package dev.expedition.exchange;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CatalogTest {
    static JsonObject read(String name,String file) throws IOException {
        var path=Path.of(System.getProperty("modulesDir"),name+".json");
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("resources")
            .getAsJsonObject("kubejs/data/expedition/expedition_exchange/"+file+".json");
    }
    static JsonObject trades() throws IOException { return read("career_orders","careers"); }
    static JsonObject choices() throws IOException { return read("milestone_choices","choices"); }
    static JsonObject routes() throws IOException { return read("milestone_choices","routes"); }
    static Catalog.Node node(String name) throws IOException {
        return Catalog.read(null,choices()).withRoutes(routes()).nodes().stream().filter(n->n.id().equals(name)).findFirst().orElseThrow();
    }

    @Test void absentModulesDoNotLeakAcrossWorlds() throws Exception {
        assertEquals(Catalog.EMPTY,Catalog.read(null,null));
        assertTrue(Catalog.read(trades(),null).nodes().isEmpty());
        assertTrue(Catalog.read(null,choices()).orders().isEmpty());
        var all=Catalog.read(trades(),choices());
        assertEquals(15,all.orders().size());
        assertEquals(4,all.nodes().size());
        assertThrows(UnsupportedOperationException.class,()->all.orders().clear());
    }

    @Test void onlyTaggedAdultPocketResidentsCanAcquireNewStock() {
        String pocket="dimdoors:dungeon_pockets";
        assertTrue(CareerOrders.eligible(pocket,true,true,true));
        assertFalse(CareerOrders.eligible("minecraft:overworld",true,true,true));
        assertFalse(CareerOrders.eligible("dimdoors:limbo",true,true,true));
        assertFalse(CareerOrders.eligible(pocket,false,true,true));
        assertFalse(CareerOrders.eligible(pocket,true,false,true));
        assertFalse(CareerOrders.eligible(pocket,true,true,false));
    }

    @Test void tiersAreCumulativeAndProfessionSpecific() throws Exception {
        var orders=Catalog.read(trades(),null).orders();
        for (String job: Catalog.JOBS) {
            String id="immersiveengineering:"+job;
            for (int level=0;level<7;level++) {
                int rank=level;
                assertEquals(rank>5?0:(rank+1)/2,orders.stream().filter(o->o.matches(id,rank)).count());
            }
        }
        assertFalse(orders.stream().anyMatch(o->o.matches("minecraft:farmer",5) || o.matches("other:engineer",1)));
    }

    @Test void aDiscountOrEmptyStockCannotRollFreshOffers() throws Exception {
        for (var order : Catalog.read(trades(),null).orders()) {
            var item=order.input().item();
            var product=order.result().item();
            assertTrue(order.present("minecraft:emerald",item,product));
            assertFalse(order.present("minecraft:emerald","minecraft:air",product));
            assertFalse(order.present("minecraft:emerald",item,"minecraft:potato"));
            assertFalse(order.present("minecraft:diamond",item,product));
        }
    }

    @Test void malformedAndConflictingOrdersAreRejected() throws Exception {
        for (String invalid: List.of("0","-1","1.2","99","1e1","\"2\"")) {
            var obj=trades();
            obj.getAsJsonArray("orders").get(0).getAsJsonObject().add("uses",JsonParser.parseString(invalid));
            assertThrows(IllegalArgumentException.class,()->Catalog.read(obj,null));
        }
        var data=trades();
        var rows=data.getAsJsonArray("orders");
        rows.add(rows.get(0).deepCopy());
        assertThrows(IllegalArgumentException.class,()->Catalog.read(data,null));
        rows.get(rows.size()-1).getAsJsonObject().addProperty("level",2);
        assertThrows(IllegalArgumentException.class,()->Catalog.read(data,null));
    }

    @Test void costCannotBeDiscountedToEmeraldAlone() throws Exception {
        for (String input: List.of("minecraft:emerald","minecraft:air","create:gearbox","bad:id/name")) {
            var data=trades();
            data.getAsJsonArray("orders").get(0).getAsJsonObject().getAsJsonObject("input").addProperty("item",input);
            assertThrows(IllegalArgumentException.class,()->Catalog.read(data,null));
        }
    }

    @Test void emptyCriteriaAndUnstableClaimIdsRejected() throws Exception {
        var data=choices();
        var first=data.getAsJsonArray("nodes").get(0).getAsJsonObject();
        first.addProperty("id","craft_v2");
        assertThrows(IllegalArgumentException.class,()->Catalog.read(null,data));
        first.addProperty("id","craft");
        first.add("requirements",JsonParser.parseString("[[]]"));
        assertThrows(IllegalArgumentException.class,()->Catalog.read(null,data));
        first.add("requirements",JsonParser.parseString("[]"));
        assertThrows(IllegalArgumentException.class,()->Catalog.read(null,data));
    }

    @Test void stageUsesAchievementsEvenWithoutEarlierClaims() {
        assertEquals(Catalog.Stage.START,Catalog.stage(id->false));
        assertEquals(Catalog.Stage.START,Catalog.stage(id->id.endsWith("arcana")));
        assertEquals(Catalog.Stage.START,Catalog.stage(id->id.endsWith("assembly")));
        assertEquals(Catalog.Stage.EARLY,Catalog.stage(id->id.endsWith("early_expedition")));
        assertEquals(Catalog.Stage.EARLY,Catalog.stage(id->id.endsWith("early_crafting")));
        assertEquals(Catalog.Stage.MID,Catalog.stage(id->id.endsWith("mid_processing")));
        assertEquals(Catalog.Stage.LATE,Catalog.stage(id->id.endsWith("resonance")));
        assertEquals(Catalog.Stage.LATE,Catalog.stage(id->id.endsWith("mysticism")));
        assertEquals(Catalog.Stage.LATE,Catalog.stage(id->id.endsWith("late_tech")));
        assertEquals(Catalog.Stage.LATE,Catalog.stage(id->true));
    }

    @Test void routeExtensionIsAtomicAndRetainsLegacyConditionsAndPayouts() throws Exception {
        var docs=new HashMap<String,JsonElement>();
        docs.put("choices",choices());
        var old=Catalog.load(docs::get,docs::containsKey,(n,e)->fail(e)).catalog();
        assertFalse(old.nodes().get(3).unlocked(id->id.endsWith("/mysticism")));
        docs.put("routes",routes());
        var expanded=Catalog.load(docs::get,docs::containsKey,(n,e)->fail(e)).catalog();
        assertTrue(expanded.nodes().get(3).unlocked(id->id.endsWith("/mysticism")));
        for(var previous:old.nodes()) {
            var next=expanded.nodes().stream().filter(n->n.id().equals(previous.id())).findFirst().orElseThrow();
            assertEquals(previous.gear(),next.gear());
            assertEquals(previous.materials(),next.materials());
            assertEquals(previous.requirements().size(),next.requirements().size());
        }
        for(String invalid:List.of("root","early_crafting","arcana","resonance","unknown")) {
            var bad=routes();
            bad.addProperty("master","expedition:progression/"+invalid);
            docs.put("routes",bad);
            var result=Catalog.load(docs::get,docs::containsKey,(n,e)->{});
            assertEquals(List.of("routes"),result.invalid());
            assertEquals(old,result.catalog());
        }
        assertThrows(IllegalArgumentException.class,()->Catalog.EMPTY.withRoutes(routes()));
        assertThrows(IllegalArgumentException.class,()->expanded.withRoutes(routes()));
    }
    @Test void routeExtensionUsesNamedGroupsEvenWhenPlayersReorderTheirData() throws Exception {
        var original=choices();
        var groups=original.getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonArray("requirements");
        groups.add(groups.remove(0));
        var updated=Catalog.read(null,original).withRoutes(routes()).nodes().get(2);
        assertFalse(updated.unlocked(id->id.endsWith("/assembly") || id.endsWith("/arcana")));
        assertTrue(updated.unlocked(id->id.endsWith("/mid_processing") || id.endsWith("/arcana")));
        groups.add(groups.get(0).deepCopy());
        assertThrows(IllegalArgumentException.class,()->Catalog.read(null,original).withRoutes(routes()));
    }

    @Test void everyCombinationMatchesTheIndependentNodeSpecification() throws Exception {
        var keys=List.of("early_crafting","early_expedition","mid_processing","assembly","late_tech","resonance","arcana","mysticism");
        var all=Catalog.read(null,choices()).withRoutes(routes()).nodes();
        for (int mask=0;mask<(1<<keys.size());mask++) {
            var completed=new HashSet<String>();
            for (int i=0;i<keys.size();i++) if ((mask&(1<<i))!=0) completed.add("expedition:progression/"+keys.get(i));
            var result=new HashSet<String>();
            for(var node:all)if(node.unlocked(completed::contains))result.add(node.id());
            assertEquals((mask&1)!=0,result.contains("craft"));
            assertEquals((mask&2)!=0,result.contains("field"));
            assertEquals((mask&4)!=0 && (mask&72)!=0,result.contains("works"));
            assertEquals((mask&176)!=0,result.contains("master"));
        }
    }
}
