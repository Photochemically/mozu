package dev.expedition.bridge.domain;

import com.google.gson.*;
import dev.expedition.bridge.domain.MonasterySupplies.Reservation;
import dev.expedition.bridge.domain.TechSupplies.*;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MonasterySuppliesTest {
    private static final Path ROOT=Path.of("../loot-budget/monastery");
    private static final String PREFIX="dungeons_arise:chests/monastery/monastery_";
    private static JsonObject read(String name) throws IOException {
        return JsonParser.parseString(Files.readString(ROOT.resolve(name))).getAsJsonObject();
    }
    private static JsonObject config() throws IOException {
        return read("pilot-pack/data/expedition_bridge/expedition_tech/monastery.json");
    }
    private static Site site(int x,String table){return new Site(x,70,6,PREFIX+table);}
    private static List<Site> layout(){
        return List.of(site(0,"barrels"),site(1,"barrels"),site(2,"barrels"),site(3,"barrels"),
                site(4,"barrels"),site(5,"bridges"),site(6,"map"));
    }

    @Test void positionsAndPremiumUseOneBuildingBudgetAcrossSeeds() throws Exception {
        var rules=MonasterySupplies.read(config());
        var selected=new HashSet<String>();
        for(int tier=3;tier<=5;tier++) {
            int hits=0;
            for(int seed=0;seed<2048;seed++) {
                var plan=rules.plan(tier,seed,layout());
                assertEquals(List.of(3,4,6).get(tier-3),plan.size());
                assertEquals(site(5,"bridges"),plan.get(0).award().site());
                assertEquals(plan.size(),plan.stream().map(q->q.award().site()).distinct().count());
                int baseline=layout().stream().mapToInt(MonasterySupplies::nativeReserve).sum();
                int allocated=plan.stream().mapToInt(q->q.allowance()-MonasterySupplies.nativeReserve(q.award().site())).sum();
                assertTrue(baseline+allocated<=MonasterySupplies.cap(tier));
                assertTrue(plan.stream().mapToInt(Reservation::cost).sum()<=List.of(36,56,80).get(tier-3)*36);
                int premium=0;
                for(var q:plan) {
                    assertTrue(q.valid(tier));
                    assertNotEquals(site(6,"map"),q.award().site());
                    if(!TechSupplies.accepts(q.award().item(),1,3))premium++;
                    selected.add(q.award().item());
                }
                assertTrue(premium<=1);
                hits+=premium;
            }
            assertEquals(List.of(0.0,.45,.75).get(tier-3),hits/2048.0,.04);
        }
        assertEquals(6,selected.size());
    }

    @Test void tableOrderDuplicateReportsAndMapGuardsAreStable() throws Exception {
        var rules=MonasterySupplies.read(config());
        var sites=new ArrayList<>(layout());
        var original=rules.plan(4,90,sites);
        Collections.reverse(sites);
        sites.addAll(layout());
        sites.add(site(7,"barrels_fake"));
        sites.add(new Site(8,70,6,"dungeons_arise:chests/merchant_campsite/merchant_campsite_supply"));
        assertEquals(original,rules.plan(4,90,sites));
        sites.add(site(0,"map"));
        assertTrue(rules.plan(4,90,sites).isEmpty());
        assertTrue(rules.plan(4,90,List.of(site(7,"map"))).isEmpty());
        assertTrue(rules.plan(3,90,java.util.stream.IntStream.range(0,24).mapToObj(x->site(x,"barrels")).toList()).isEmpty());
        assertEquals(1,rules.plan(5,90,List.of(site(2,"barrels"))).size());
        assertEquals(1,rules.plan(5,90,List.of(site(3,"bridges"))).size());
        for(int tier:List.of(-1,0,1,2,6))assertTrue(rules.plan(tier,90,layout()).isEmpty());
    }

    @Test void variableLayoutsUseOnlyAvailableWholeQuotesAndNeverExceedSharedBudget() throws Exception {
        var rules=MonasterySupplies.read(config());
        for(int tier=3;tier<=5;tier++)for(int bridges=0;bridges<=5;bridges++)for(int barrels=0;barrels<=12;barrels++) {
            var sites=new ArrayList<Site>();
            sites.add(site(0,"map"));
            for(int i=1;i<=bridges;i++)sites.add(site(-i,"bridges"));
            for(int i=1;i<=barrels;i++)sites.add(site(i,"barrels"));
            int baseline=sites.stream().mapToInt(MonasterySupplies::nativeReserve).sum();
            int budget=MonasterySupplies.cap(tier)-baseline;
            for(int seed=0;seed<16;seed++) {
                var plan=rules.plan(tier,seed,sites);
                if(bridges+barrels>0 && budget>=20*36)assertFalse(plan.isEmpty());
                int held=0;
                for(var q:plan) {
                    int original=MonasterySupplies.nativeReserve(q.award().site());
                    assertTrue(q.valid(tier) && q.affordable(original));
                    held+=q.allowance()-original;
                }
                assertTrue(held<=Math.max(0,budget));
            }
        }
    }

    @Test void rejectUnsafePoolCapsAndPremiumLeakage() throws Exception {
        for(String json:List.of("{'positions':4}","{'positions':1.5}","{'premiumPercent':1}",
                "{'ordinary':{}}","{'ordinary':{'minecraft:diamond':5}}",
                "{'ordinary':{'create:sturdy_sheet':1}}","{'ordinary':{'create:brass_sheet':0}}",
                "{'premium':{'create:brass_sheet':5}}","{'newField':1}")) {
            var config=config();
            var tier=config.getAsJsonObject("tiers").getAsJsonObject("3");
            JsonParser.parseString(json).getAsJsonObject().entrySet().forEach(e->tier.add(e.getKey(),e.getValue()));
            assertThrows(IllegalArgumentException.class,()->MonasterySupplies.read(config),json);
        }
        var config=config();
        config.getAsJsonObject("tiers").remove("5");
        assertThrows(IllegalArgumentException.class,()->MonasterySupplies.read(config));
    }

    @Test void settlementUsesOnlyThisBoxAndPreservesAnyUnknownOrFullInventory() {
        var quote=new Reservation(new Award(site(1,"barrels"),"create:brass_sheet",1),13*36);
        assertTrue(quote.valid(3));
        var exact=MonasterySupplies.settle(quote,3,i->i==2?"minecraft:gold_nugget":"minecraft:bread",
                i->i==0?8:i==1?0:9);
        assertEquals(1,exact.slot());
        assertEquals(216,exact.nativeCost());
        assertEquals("over-share",MonasterySupplies.settle(quote,2,i->"minecraft:gold_nugget",i->i*10).outcome());
        assertEquals("unpriced other:book",MonasterySupplies.settle(quote,2,i->"other:book",i->i).outcome());
        assertEquals("overflow",MonasterySupplies.settle(quote,2,i->"minecraft:iron_ingot",i->i*Integer.MAX_VALUE).outcome());
        assertEquals("full",MonasterySupplies.settle(quote,27,i->"minecraft:potato",i->1).outcome());
        assertEquals(36,MonasterySupplies.nativeUnits("minecraft:enchanted_book"));
    }

    @Test void priceAndSourceContractsMatchBothLockedTagScenarios() throws Exception {
        var fixture=read("sample.json");
        for(var row:fixture.getAsJsonObject("charges").entrySet()) {
            assertEquals(row.getValue().getAsInt(),MonasterySupplies.nativeUnits(row.getKey()),row.getKey());
        }
        for(var row:fixture.getAsJsonObject("bonus").entrySet()) {
            var q=new Reservation(new Award(site(0,"barrels"),row.getKey(),1),720);
            assertEquals(row.getValue().getAsInt(),q.cost());
        }
        for(int i=0;i<3;i++)assertEquals(fixture.getAsJsonArray("caps").get(i).getAsInt(),MonasterySupplies.cap(i+3));
        for(var site:layout()) {
            var values=new ArrayList<Integer>();
            for(var row:fixture.getAsJsonArray("samples"))for(var other:layout()) {
                if(site.table().equals(other.table()))values.add(row.getAsJsonArray().get(other.x()).getAsInt());
            }
            Collections.sort(values);
            assertEquals(values.get(3*values.size()/4),MonasterySupplies.nativeReserve(site));
        }
    }

    @Test void observedLayoutNativeDrawsAndActualPlannerAgainstLegacyPilot() throws Exception {
        var rules=MonasterySupplies.read(config());
        var legacy=TechSupplies.read(TechSuppliesTest.config());
        var fixture=read("sample.json");
        var samples=fixture.getAsJsonArray("samples");
        assertEquals(128,samples.size());
        assertEquals(layout().stream().map(Site::table).toList(),fixture.getAsJsonArray("sites").asList()
                .stream().map(JsonElement::getAsString).toList());
        double previous=0;
        for(int tier=3;tier<=5;tier++) {
            long paid=0,held=0,old=0,original=0;
            int placements=0,excess=0;
            for(int i=0;i<samples.size();i++) {
                var charges=samples.get(i).getAsJsonArray();
                assertEquals(layout().size(),charges.size());
                int raw=charges.asList().stream().mapToInt(JsonElement::getAsInt).sum();
                original+=raw;
                int bonus=0;
                for(var quote:rules.plan(tier,i,layout())) {
                    held+=quote.cost();
                    if(quote.affordable(charges.get(quote.award().site().x()).getAsInt())) {
                        bonus+=quote.cost();
                        placements++;
                    }
                }
                if(raw+bonus>MonasterySupplies.cap(tier))excess++;
                paid+=bonus;
                for(var a:legacy.plan(MonasterySupplies.TARGET,tier,i,layout()))
                    old+=fixture.getAsJsonObject("legacy").get(a.item()).getAsInt()*a.count();
            }
            double scale=36.0*samples.size(),mean=paid/scale;
            System.out.printf(Locale.ROOT,"Monastery %d native=%.4f legacy=%.4f reserved=%.4f paid=%.4f placed=%d excess=%d%n",
                    tier,original/scale,old/scale,held/scale,mean,placements,excess);
            assertTrue(paid>old && paid<=held);
            assertTrue(mean>previous+12);
            previous=mean;
        }
    }

}
