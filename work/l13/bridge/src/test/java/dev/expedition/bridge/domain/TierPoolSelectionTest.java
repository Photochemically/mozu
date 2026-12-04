package dev.expedition.bridge.domain;

import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Loads the B3 test-configuration fixture catalog and pins tier coverage, weighting direction and NPC differences. */
class TierPoolSelectionTest {
    private static final Path DIR = Path.of("src/test/resources/expedition_dungeons_test");

    static DungeonCatalog fixtureCatalog() throws Exception {
        var entries = new ArrayList<DungeonSpec>();
        try (var files = Files.list(DIR)) {
            for (var file : files.sorted().toList()) {
                var name = file.getFileName().toString();
                if (name.equals("settings.json") || !name.endsWith(".json")) continue;
                var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                entries.add(DungeonSpecJson.read("expedition_test:" + name.substring(0, name.length() - 5), json));
            }
        }
        var settings = JsonParser.parseString(Files.readString(DIR.resolve("settings.json"))).getAsJsonObject();
        var unstable = new ArrayList<Integer>();
        for (var value : settings.getAsJsonArray("unstable_tier_weights")) unstable.add(value.getAsBigDecimal().intValueExact());
        return new DungeonCatalog(true, entries, unstable);
    }

    private static DungeonSpec camp() throws Exception {
        return fixtureCatalog().entries().stream()
                .filter(e -> e.target().equals("dungeons_arise:merchant_campsite")).findFirst().orElseThrow();
    }

    @Test void everyFixtureMapHasPositiveWeightsInAllFiveTiers() throws Exception {
        var catalog = fixtureCatalog();
        for (var entry : catalog.entries()) {
            assertTrue(entry.tiers().containsAll(List.of(1,2,3,4,5)), entry.id()+" must cover all five tiers");
            for (int tier=1;tier<=5;tier++) assertTrue(entry.tierWeight(tier)>0, entry.id()+" tier "+tier);
        }
    }

    @Test void everyMapIsSelectableAtEveryTier() throws Exception {
        var catalog = fixtureCatalog();
        var allIds = catalog.entries().stream().map(DungeonSpec::id).collect(java.util.stream.Collectors.toSet());
        for (int tier=1;tier<=5;tier++) {
            var seen = new HashSet<String>();
            for (int seed=0;seed<3000;seed++) seen.add(catalog.select(PortalKind.EXPLORATION, tier, seed).content().id());
            assertEquals(allIds, seen, "tier "+tier+" must be able to select every map");
        }
    }

    @Test void higherTiersRaiseTheRelativeWeightOfLargeMapsWhileSmallMapsStayDrawable() throws Exception {
        var catalog = fixtureCatalog();
        int small1=0,large1=0,small5=0,large5=0;
        for (int seed=0;seed<8000;seed++) {
            var target1=catalog.select(PortalKind.EXPLORATION, 1, seed).content().target();
            if (target1.equals("dungeons_arise:fishing_hut")) small1++;
            else if (target1.equals("dungeons_arise:shiraz_palace")) large1++;
            var target5=catalog.select(PortalKind.EXPLORATION, 5, seed).content().target();
            if (target5.equals("dungeons_arise:fishing_hut")) small5++;
            else if (target5.equals("dungeons_arise:shiraz_palace")) large5++;
        }
        assertTrue(small1 > large1, "small maps lead at tier I: "+small1+" vs "+large1);
        assertTrue(large5 > small5, "large maps lead at tier V: "+large5+" vs "+small5);
        assertTrue(small5 > 0 && large1 > 0, "both maps stay drawable at both ends");
    }

    @Test void merchantCampKeepsNpcsAtTierOneAndDropsThemFromTierTwoUp() throws Exception {
        var camp = camp();
        assertTrue(camp.encounters().getOrDefault(1, List.of()).isEmpty(), "tier I keeps the original roster");
        for (int tier=2;tier<=5;tier++) {
            assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY), camp.encounters().get(tier));
            assertFalse(EncounterPolicy.keepsTemplateEntity(camp, tier, "minecraft:villager"));
            assertTrue(EncounterPolicy.keepsTemplateEntity(camp, tier, "minecraft:zombie"));
        }
    }

    @Test void merchantCampTierThreeCarriesTheBudgetSample() throws Exception {
        var camp = camp();
        var cfg=EncounterBudget.configFor(camp,3);
        assertNotNull(cfg,"the fixture demonstrates the B3 point-budget pool at tier III");
        assertEquals(10,cfg.budget());
        assertEquals(Set.of("melee","ranged"),cfg.roles().keySet());
        assertEquals(1,cfg.role("melee").cost());assertEquals(6,cfg.role("melee").cap());
        assertEquals(List.of("minecraft:zombie"),cfg.role("melee").entities());
        assertEquals(2,cfg.role("ranged").cost());assertEquals(2,cfg.role("ranged").cap());
        assertEquals(List.of("minecraft:skeleton"),cfg.role("ranged").entities());
        assertNull(EncounterBudget.configFor(camp,1));assertNull(EncounterBudget.configFor(camp,2));
        assertNull(EncounterBudget.configFor(camp,4));assertNull(EncounterBudget.configFor(camp,5));
        var plan=EncounterBudget.select(cfg,20261104L,0,10);
        assertEquals(plan,EncounterBudget.select(cfg,20261104L,0,10),"same seed selects the same squad");
        assertTrue(plan.squad().size()<=8);
        assertTrue(plan.byRole().getOrDefault("melee",0)<=6);
        assertTrue(plan.byRole().getOrDefault("ranged",0)<=2);
    }

    @Test void selectionIsDeterministicAcrossResourceOrderAndSeeds() throws Exception {
        var catalog = fixtureCatalog();
        var one = catalog.select(PortalKind.EXPLORATION, 3, 4242);
        assertEquals(one, catalog.select(PortalKind.EXPLORATION, 3, 4242));
        assertEquals(one.tier(), 3);
        var reversed = new DungeonCatalog(true,
                catalog.entries().stream().sorted(Comparator.comparing(DungeonSpec::id).reversed()).toList(),
                List.of(10,25,35,20,10));
        assertEquals(one, reversed.select(PortalKind.EXPLORATION, 3, 4242));
    }
}
