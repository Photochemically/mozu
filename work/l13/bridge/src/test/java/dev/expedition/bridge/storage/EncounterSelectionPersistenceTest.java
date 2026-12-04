package dev.expedition.bridge.storage;

import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pinned selections with tier weights and encounter rosters must survive save/reload without re-rolling. */
class EncounterSelectionPersistenceTest {
    private static DungeonSpec camp() {
        var roster = new LinkedHashMap<Integer,List<String>>();
        for (int tier=2;tier<=5;tier++) roster.put(tier, List.of(EncounterPolicy.HOSTILE_ONLY));
        roster.put(2, List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE));
        var replacements=new LinkedHashMap<Integer,List<String>>();
        replacements.put(2, List.of("minecraft:zombie"));
        return new DungeonSpec("test:camp", DungeonSpec.Provider.WDA, "dungeons_arise:merchant_campsite",
                Set.of(1,2,3,4,5), 10, new DungeonSpec.Environment(72,8,6,24,IslandPlan.Surface.GRASS), 2,
                List.of(12,10,8,6,4), roster, replacements);
    }
    private static PortalRecord portal() {
        return new PortalRecord(UUID.randomUUID(), PortalKind.EXPLORATION, 2,
                new PortalRecord.Site("minecraft:overworld",0,70,0), 42);
    }

    @Test void newFieldsRoundTripExactlyThroughTheSharedJsonCodec() {
        var spec = camp();
        var json = DungeonSpecJson.write(spec);
        assertEquals(spec, DungeonSpecJson.read(spec.id(), json));
        assertEquals(List.of(12,10,8,6,4), json.getAsJsonArray("tier_weights").asList().stream()
                .map(v->v.getAsInt()).toList());
        assertEquals(List.of("hostile_only","hostile_replace"), json.getAsJsonObject("encounters").getAsJsonArray("2").asList().stream()
                .map(v->v.getAsString()).toList());
        assertEquals(List.of("minecraft:zombie"), json.getAsJsonObject("encounter_replacements").getAsJsonArray("2").asList().stream()
                .map(v->v.getAsString()).toList());
    }

    @Test void legacyJsonWithoutNewFieldsFallsBackToTheSingleWeightAndOriginalRoster() {
        var legacy = JsonParser.parseString("""
                {"schema":1,"provider":"wda","target":"dungeons_arise:merchant_campsite",
                 "tiers":[1,2,3,4,5],"weight":7,"exits":2,
                 "environment":{"first_free_y":72,"padding":8,"rim":6,"foundation_depth":24,"surface":"grass"}}
                """).getAsJsonObject();
        var spec = DungeonSpecJson.read("test:legacy", legacy);
        assertTrue(spec.tierWeights().isEmpty());
        assertTrue(spec.encounters().isEmpty());
        assertTrue(spec.encounterReplacements().isEmpty());
        for (int tier=1;tier<=5;tier++) assertEquals(7, spec.tierWeight(tier));
        assertTrue(EncounterPolicy.keepsTemplateEntity(spec, 2, "minecraft:villager"));
    }

    @Test void pinnedSelectionWithEncounterRosterSurvivesSaveAndReloadWithoutReRolling() {
        var portal = portal();
        portal.selectContent(new DungeonCatalog.Choice(2, camp()));
        var data = new ExpeditionSavedData(); data.add(portal);
        var loaded = ExpeditionSavedData.load(data.save(new CompoundTag())).get(portal.id());
        assertEquals(portal.selection(), loaded.selection());
        assertEquals(2, loaded.effectiveTier());
        assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE),
                loaded.selection().content().encounters().get(2));
        assertEquals(List.of("minecraft:zombie"),loaded.selection().content().encounterReplacements().get(2));
        assertTrue(EncounterPolicy.replacesDroppedEntities(loaded.selection().content(),2));
        assertFalse(EncounterPolicy.replacesDroppedEntities(loaded.selection().content(),3));
        assertFalse(EncounterPolicy.keepsTemplateEntity(loaded.selection().content(), 2, "minecraft:villager"));
    }

    @Test void mixedTierThreeRosterRoundTripsAndKeepsItsPick() {
        var spec = new DungeonSpec("test:camp", DungeonSpec.Provider.WDA, "dungeons_arise:merchant_campsite",
                Set.of(1,2,3,4,5), 10, new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.GRASS), 2,
                List.of(),
                Map.of(3,List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE)),
                Map.of(3,List.of("minecraft:zombie","minecraft:skeleton")));
        var json=DungeonSpecJson.write(spec);
        var read=DungeonSpecJson.read(spec.id(),json);
        assertEquals(spec,read);
        assertEquals(List.of("minecraft:zombie","minecraft:skeleton"),read.encounterReplacements().get(3));
        assertEquals(List.of("hostile_only","hostile_replace"),
                json.getAsJsonObject("encounters").getAsJsonArray("3").asList().stream().map(v->v.getAsString()).toList());
        // A tier-III pinned selection survives save/reload with the mixed roster intact.
        var portal=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,3,
                new PortalRecord.Site("minecraft:overworld",0,70,0),42);
        portal.selectContent(new DungeonCatalog.Choice(3,spec));
        var data=new ExpeditionSavedData();data.add(portal);
        var loaded=ExpeditionSavedData.load(data.save(new CompoundTag())).get(portal.id());
        assertEquals(3,loaded.effectiveTier());
        assertTrue(EncounterPolicy.replacesDroppedEntities(loaded.selection().content(),3));
        assertEquals(List.of("minecraft:zombie","minecraft:skeleton"),
                loaded.selection().content().encounterReplacements().get(3));
        assertFalse(EncounterPolicy.replacesDroppedEntities(loaded.selection().content(),2));
    }

    @Test void encounterBudgetRoundTripsAndStaysPinned() {
        var cfg=new EncounterBudget.Config(10,Map.of(
                "melee",new EncounterBudget.Role("melee",1,3,6,List.of("minecraft:zombie")),
                "ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton"))));
        var spec=new DungeonSpec("test:camp",DungeonSpec.Provider.WDA,"dungeons_arise:merchant_campsite",
                Set.of(1,2,3,4,5),10,new DungeonSpec.Environment(96,8,6,16,IslandPlan.Surface.GRASS),2,
                List.of(),Map.of(3,List.of(EncounterPolicy.HOSTILE_ONLY)),Map.of(),Map.of(3,cfg));
        var json=DungeonSpecJson.write(spec);
        var read=DungeonSpecJson.read(spec.id(),json);
        assertEquals(spec,read);
        assertEquals(cfg,read.encounterBudget().get(3));
        assertEquals(10,json.getAsJsonObject("encounter_budget").getAsJsonObject("3").get("budget").getAsInt());
        // A tier-III pinned selection survives save/reload with the budget intact.
        var portal=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,3,
                new PortalRecord.Site("minecraft:overworld",0,70,0),42);
        portal.selectContent(new DungeonCatalog.Choice(3,spec));
        var data=new ExpeditionSavedData();data.add(portal);
        var loaded=ExpeditionSavedData.load(data.save(new CompoundTag())).get(portal.id());
        assertEquals(spec,loaded.selection().content());
        assertEquals(cfg,EncounterBudget.configFor(loaded.selection().content(),3));
    }

    @Test void unknownEncounterTokensAreRejectedWhenReadingNewConfigurations() {
        var bad = JsonParser.parseString("""
                {"schema":1,"provider":"wda","target":"dungeons_arise:merchant_campsite",
                 "tiers":[1,2,3,4,5],"weight":7,"exits":2,
                 "environment":{"first_free_y":72,"padding":8,"rim":6,"foundation_depth":24,"surface":"grass"},
                 "encounters":{"2":["peaceful_only"]}}
                """).getAsJsonObject();
        assertThrows(IllegalArgumentException.class, ()->DungeonSpecJson.read("test:bad", bad));
    }
}
