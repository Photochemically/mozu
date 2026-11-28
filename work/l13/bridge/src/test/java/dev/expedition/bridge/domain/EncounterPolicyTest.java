package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Merchant-camp-style tiered encounter rules for first-generation template entities. */
class EncounterPolicyTest {
    private static DungeonSpec camp() {
        var roster = new LinkedHashMap<Integer,List<String>>();
        for (int tier=2;tier<=5;tier++) roster.put(tier, List.of(EncounterPolicy.HOSTILE_ONLY));
        return new DungeonSpec("test:camp", DungeonSpec.Provider.WDA, "dungeons_arise:merchant_campsite",
                Set.of(1,2,3,4,5), 10, new DungeonSpec.Environment(72,8,6,24,IslandPlan.Surface.GRASS), 2,
                List.of(12,10,8,6,4), roster);
    }

    @Test void tierOneWithoutOverrideKeepsTheOriginalRosterUntouched() {
        var spec = camp();
        assertTrue(EncounterPolicy.keepsTemplateEntity(spec, 1, "minecraft:villager"));
        assertTrue(EncounterPolicy.keepsTemplateEntity(spec, 1, "minecraft:wandering_trader"));
        assertTrue(EncounterPolicy.keepsTemplateEntity(spec, 1, "minecraft:turtle"));
        assertTrue(EncounterPolicy.keepsTemplateEntity(spec, 1, "minecraft:zombie"));
    }

    @Test void hostileOnlyTiersDropFriendlyNeutralAndPassiveButKeepHostile() {
        var spec = camp();
        for (int tier=2;tier<=5;tier++) {
            for (var dropped : List.of("minecraft:villager","minecraft:wandering_trader","minecraft:iron_golem",
                    "minecraft:turtle","minecraft:cat","minecraft:chicken","minecraft:cow","minecraft:fox"))
                assertFalse(EncounterPolicy.keepsTemplateEntity(spec, tier, dropped), dropped+" at tier "+tier);
            for (var kept : List.of("minecraft:zombie","minecraft:skeleton","minecraft:creeper","minecraft:spider",
                    "minecraft:pillager","minecraft:vindicator","minecraft:evoker","minecraft:ravager"))
                assertTrue(EncounterPolicy.keepsTemplateEntity(spec, tier, kept), kept+" at tier "+tier);
        }
    }

    @Test void unknownModdedEntitiesAndNonLivingObjectsAreNeverDeletedOnDoubt() {
        var spec = camp();
        for (int tier=2;tier<=5;tier++) {
            assertTrue(EncounterPolicy.keepsTemplateEntity(spec, tier, "born_in_chaos_v1:nightmare_stalker"),
                    "modded spawns are predominantly hostile; an outdated roster must not delete them");
            assertTrue(EncounterPolicy.keepsTemplateEntity(spec, tier, "mutantmonsters:mutant_skeleton"));
            for (var object : List.of("minecraft:armor_stand","minecraft:item_frame","minecraft:painting",
                    "minecraft:area_effect_cloud","minecraft:boat","minecraft:item"))
                assertTrue(EncounterPolicy.keepsTemplateEntity(spec, tier, object), object);
        }
    }

    @Test void keepForPredicateMatchesTheSameRulesPerTier() {
        var spec = camp();
        var tier1 = EncounterPolicy.keepFor(spec, 1);
        var tier2 = EncounterPolicy.keepFor(spec, 2);
        assertTrue(tier1.test("minecraft:villager"));
        assertFalse(tier2.test("minecraft:villager"));
        assertTrue(tier2.test("minecraft:zombie"));
    }
}
