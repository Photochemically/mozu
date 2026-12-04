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

    // ---- Hostile replacement (2026-11-29 merchant camp tier II example) ----

    private static DungeonSpec replacementSpec(Map<Integer,List<String>> encounters,Map<Integer,List<String>> replacements) {
        return new DungeonSpec("test:camp",DungeonSpec.Provider.WDA,"dungeons_arise:merchant_campsite",
                Set.of(1,2,3,4,5),10,new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.GRASS),2,
                List.of(),encounters,replacements);
    }

    @Test void replaceFlagOnlyFollowsTheConfiguredTier() {
        var replaced=replacementSpec(Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),
                Map.of(2,List.of("minecraft:zombie")));
        assertTrue(EncounterPolicy.replacesDroppedEntities(replaced,2));
        for(int tier:new int[]{1,3,4,5})assertFalse(EncounterPolicy.replacesDroppedEntities(replaced,tier));
        var dropOnly=replacementSpec(Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of());
        assertFalse(EncounterPolicy.replacesDroppedEntities(dropOnly,2));
    }

    @Test void replacementRosterIsEmptyWithoutConfiguration() {
        var dropOnly=replacementSpec(Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of());
        assertTrue(EncounterPolicy.replacementRoster(dropOnly,2).isEmpty());
        var replaced=replacementSpec(Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),
                Map.of(2,List.of("minecraft:zombie","minecraft:skeleton")));
        assertEquals(List.of("minecraft:zombie","minecraft:skeleton"),EncounterPolicy.replacementRoster(replaced,2));
        assertTrue(EncounterPolicy.replacementRoster(replaced,3).isEmpty());
    }

    @Test void replacementIndexIsDeterministicAndInRange() {
        var roster=List.of("minecraft:zombie","minecraft:skeleton","minecraft:spider");
        for(int i=0;i<200;i++) {
            int x=(i*7)-100,y=i%5-2,z=(i*13)%11-5;
            assertEquals(EncounterPolicy.replacementIndex(roster,42,x,y,z),
                    EncounterPolicy.replacementIndex(roster,42,x,y,z),"same position and seed never re-roll");
            int index=EncounterPolicy.replacementIndex(roster,42,x,y,z);
            assertTrue(index>=0 && index<roster.size());
        }
        // Different seeds spread across the roster.
        var seen=new HashSet<Integer>();
        for(int seed=1;seed<=40;seed++)seen.add(EncounterPolicy.replacementIndex(roster,seed,1,2,3));
        assertTrue(seen.size()>1,"seed must influence the pick");
    }

    @Test void singleEntryRosterAndNegativeCoordinatesStayValid() {
        var single=List.of("minecraft:zombie");
        assertEquals(0,EncounterPolicy.replacementIndex(single,42,-30000000,-64,-30000000));
        assertThrows(IllegalArgumentException.class,()->EncounterPolicy.replacementIndex(List.of(),42,0,0,0));
        assertThrows(IllegalArgumentException.class,()->EncounterPolicy.replacementIndex(null,42,0,0,0));
    }

    @Test void configRejectsReplacementWithoutHostileOnlyOrRoster() {
        assertThrows(IllegalArgumentException.class,()->replacementSpec(
                Map.of(2,List.of(EncounterPolicy.HOSTILE_REPLACE)),Map.of(2,List.of("minecraft:zombie"))));
        assertThrows(IllegalArgumentException.class,()->replacementSpec(
                Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),Map.of()));
        assertThrows(IllegalArgumentException.class,()->replacementSpec(
                Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of(2,List.of("minecraft:zombie"))));
        assertThrows(IllegalArgumentException.class,()->replacementSpec(
                Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),
                Map.of(2,List.of())));
        assertThrows(IllegalArgumentException.class,()->replacementSpec(
                Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),
                Map.of(2,List.of("not-an-entity-id"))));
    }

    @Test void replacementTypesAreReviewGatedToTheAuditedRoster() {
        assertTrue(EncounterPolicy.reviewedReplacement("minecraft:zombie"));
        assertTrue(EncounterPolicy.reviewedReplacement("minecraft:skeleton"));
        for(var id:List.of("minecraft:creeper","minecraft:husk","minecraft:zombified_piglin","minecraft:spider",
                "minecraft:villager","minecraft:iron_golem","born_in_chaos_v1:nightmare_stalker"))
            assertFalse(EncounterPolicy.reviewedReplacement(id),id+" has no position audit yet");
    }

    @Test void tierThreeMixedRosterCombinesMeleeAndRangedWithoutTouchingOtherTiers() {
        var mixed=replacementSpec(
                Map.of(3,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),
                Map.of(3,List.of("minecraft:zombie","minecraft:skeleton")));
        assertTrue(EncounterPolicy.replacesDroppedEntities(mixed,3));
        for(int tier:new int[]{1,2,4,5})assertFalse(EncounterPolicy.replacesDroppedEntities(mixed,tier));
        assertEquals(List.of("minecraft:zombie","minecraft:skeleton"),EncounterPolicy.replacementRoster(mixed,3));
        assertTrue(EncounterPolicy.replacementRoster(mixed,2).isEmpty());
        assertFalse(EncounterPolicy.keepsTemplateEntity(mixed,3,"minecraft:villager"));
        assertTrue(EncounterPolicy.keepsTemplateEntity(mixed,3,"minecraft:skeleton"));
    }

    @Test void mixedRosterSpreadsDeterministicallyAcrossPositions() {
        var roster=List.of("minecraft:zombie","minecraft:skeleton");
        var seen=new HashSet<String>();
        for(int i=0;i<200;i++) {
            int x=(i*7)-100,y=i%5-2,z=(i*13)%11-5;
            int index=EncounterPolicy.replacementIndex(roster,20261104L,x,y,z);
            assertEquals(index,EncounterPolicy.replacementIndex(roster,20261104L,x,y,z),
                    "same position and seed never re-roll");
            assertTrue(index>=0 && index<roster.size());
            seen.add(roster.get(index));
        }
        assertEquals(Set.of("minecraft:zombie","minecraft:skeleton"),seen,
                "the mixed roster must produce both melee and ranged over template positions");
    }
}
