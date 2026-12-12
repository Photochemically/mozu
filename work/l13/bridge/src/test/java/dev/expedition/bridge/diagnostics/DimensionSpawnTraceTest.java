package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.Outcome;
import static org.junit.jupiter.api.Assertions.*;

class DimensionSpawnTraceTest {
    private static final String NETHER = "minecraft:the_nether";
    private static final String END = "minecraft:the_end";
    private static final String MIDLANDS = "minecraft:end_midlands";
    private static final String PHANTOM = "born_in_chaos_v1:phantom_creeper";
    private static final String BONE_IMP = "born_in_chaos_v1:bone_imp";

    private static final DimensionSpawnTrace.AttemptKey MID = new DimensionSpawnTrace.AttemptKey(END, MIDLANDS, "monster");
    private static final DimensionSpawnTrace.ListEntry CREEPER = new DimensionSpawnTrace.ListEntry(PHANTOM, 8, 1, 1);

    private void selected(DimensionSpawnTrace trace, String dim, String biome, String id, String category,
                          int weight, int min, int max) {
        trace.reachedSelection();
        trace.selection(new DimensionSpawnTrace.AttemptKey(dim, biome, category),
                new DimensionSpawnTrace.ListEntry(id, weight, min, max), true);
    }

    @Test void aggregatesSelectionsChecksAndOutcomesPerDimensionBiomeEntity() {
        var trace = new DimensionSpawnTrace();
        trace.categoryAttempt(NETHER, "minecraft:warped_forest", "monster");
        selected(trace, NETHER, "minecraft:warped_forest", PHANTOM, "monster", 8, 1, 1);
        trace.typeCheck(NETHER, "minecraft:warped_forest", PHANTOM, "monster");
        trace.typeCheck(NETHER, "minecraft:warped_forest", PHANTOM, "monster");
        var evidence = new JsonObject();
        trace.finish(NETHER, "minecraft:warped_forest", PHANTOM, "monster", Outcome.SPAWNED, evidence, UUID.randomUUID());

        var json = trace.snapshot();
        var entities = json.getAsJsonArray("entities");
        assertEquals(1, entities.size());
        var row = entities.get(0).getAsJsonObject();
        assertEquals(PHANTOM, row.get("entity").getAsString());
        assertEquals(1, row.get("selections").getAsLong());
        assertEquals(2, row.get("typeChecks").getAsLong());
        assertEquals(1, row.getAsJsonObject("outcomes").get("SPAWNED").getAsLong());
        assertEquals(8, row.get("lastObservedWeight").getAsInt());

        var attempts = json.getAsJsonArray("categoryAttempts");
        assertEquals(1, attempts.size());
        assertEquals(0, attempts.get(0).getAsJsonObject().get("searchesWithoutSelectionCall").getAsLong());
    }

    @Test void countSearchesWithoutADrawDirectlyDespiteMultipleRollsOrCrossBiomeDraws() {
        var trace = new DimensionSpawnTrace();
        trace.categoryAttempt(END, MIDLANDS, "monster");
        trace.categoryEnd(); // no selection call
        trace.categoryAttempt(END, MIDLANDS, "monster");
        selected(trace, END, MIDLANDS, PHANTOM, "monster", 8, 1, 1);
        selected(trace, END, MIDLANDS, PHANTOM, "monster", 8, 1, 1);
        selected(trace, END, "minecraft:end_highlands", PHANTOM, "monster", 8, 1, 1);
        trace.categoryEnd();
        trace.categoryAttempt(END, MIDLANDS, "monster");
        trace.reachedSelection();
        trace.selection(MID, null, false);
        trace.categoryEnd();
        var attempts = trace.snapshot().getAsJsonArray("categoryAttempts");
        var row = attempts.get(0).getAsJsonObject();
        assertEquals(3, row.get("attempts").getAsLong());
        assertEquals(3, row.get("selectionCalls").getAsLong());
        assertEquals(1, row.get("emptySelections").getAsLong());
        assertEquals(1, row.get("selectionCallsWithoutTable").getAsLong());
        assertEquals(1, row.get("searchesWithoutSelectionCall").getAsLong());
        assertEquals(0, attempts.get(1).getAsJsonObject().get("attempts").getAsLong());
        assertEquals(1, attempts.get(1).getAsJsonObject().get("selectionCalls").getAsLong());
    }

    @Test void entitiesFromOtherDimensionsAndBiomesStaySeparate() {
        var trace = new DimensionSpawnTrace();
        selected(trace, NETHER, "minecraft:warped_forest", PHANTOM, "monster", 8, 1, 1);
        selected(trace, END, MIDLANDS, PHANTOM, "monster", 8, 1, 1);
        selected(trace, NETHER, "minecraft:basalt_deltas", BONE_IMP, "monster", 25, 1, 2);
        assertEquals(3, trace.snapshot().getAsJsonArray("entities").size());
    }

    @Test void listSnapshotsRecordActualWeightsPresenceAndOccurrences() {
        var trace = new DimensionSpawnTrace();
        var entries = List.of(
                new DimensionSpawnTrace.ListEntry("minecraft:enderman", 10, 4, 4),
                new DimensionSpawnTrace.ListEntry(PHANTOM, 8, 1, 1));
        trace.listSnapshot(MID, entries);
        trace.listSnapshot(MID, entries);

        var json = trace.snapshot();
        var lists = json.getAsJsonArray("candidateLists");
        assertEquals(1, lists.size());
        assertEquals(2, lists.get(0).getAsJsonObject().get("occurrences").getAsLong());
        assertEquals(2, lists.get(0).getAsJsonObject().getAsJsonArray("entries").size());

        var enderman = findEntity(json, "minecraft:enderman");
        assertEquals(2, enderman.get("listSnapshotsPresent").getAsLong());
        assertEquals(0, enderman.get("selections").getAsLong());
        assertEquals(0, enderman.get("typeChecks").getAsLong());
    }

    private static JsonObject findEntity(JsonObject json, String entity) {
        for (var element : json.getAsJsonArray("entities")) {
            var row = element.getAsJsonObject();
            if (entity.equals(row.get("entity").getAsString())) return row;
        }
        throw new AssertionError("missing entity row " + entity);
    }

    @Test void outcomeExclusivityRequiresUuidOnlyForSpawned() {
        var trace = new DimensionSpawnTrace();
        assertThrows(IllegalArgumentException.class,
                () -> trace.finish(NETHER, "minecraft:warped_forest", PHANTOM, "monster", Outcome.SPAWNED, new JsonObject(), null));
        assertThrows(IllegalArgumentException.class,
                () -> trace.finish(NETHER, "minecraft:warped_forest", PHANTOM, "monster", Outcome.ADD_FAILED, new JsonObject(), UUID.randomUUID()));
    }

    @Test void recentSamplesAndSpawnedUuidsAreBounded() {
        var trace = new DimensionSpawnTrace();
        UUID last = null;
        for (int i = 0; i <= DimensionSpawnTrace.SAMPLE_LIMIT; i++) {
            last = UUID.randomUUID();
            trace.finish(END, MIDLANDS, PHANTOM, "monster", Outcome.SPAWNED, new JsonObject(), last);
        }
        var json = trace.snapshot();
        assertEquals(DimensionSpawnTrace.SAMPLE_LIMIT, json.getAsJsonArray("recentAttempts").size());
        assertEquals(DimensionSpawnTrace.SAMPLE_LIMIT, json.getAsJsonArray("recentSpawnedUuids").size());
        assertEquals(last.toString(),
                json.getAsJsonArray("recentSpawnedUuids").get(DimensionSpawnTrace.SAMPLE_LIMIT - 1).getAsString());
    }

    @Test void entityAndListCapsOverflowInsteadOfGrowingUnbounded() {
        var trace = new DimensionSpawnTrace();
        for (int i = 0; i < DimensionSpawnTrace.ENTITY_KEY_LIMIT + 10; i++) {
            trace.typeCheck(END, MIDLANDS, "born_in_chaos_v1:overflow_" + i, "monster");
        }
        for (int i = 0; i < DimensionSpawnTrace.LIST_SIGNATURE_LIMIT + 5; i++) {
            trace.listSnapshot(MID, List.of(new DimensionSpawnTrace.ListEntry(PHANTOM, i+1, 1, 1)));
        }
        var json = trace.snapshot();
        assertTrue(json.getAsJsonArray("entities").size() <= DimensionSpawnTrace.ENTITY_KEY_LIMIT);
        assertTrue(json.getAsJsonArray("candidateLists").size() <= DimensionSpawnTrace.LIST_SIGNATURE_LIMIT);
        assertTrue(json.get("overflowedEntityKeys").getAsLong() >= 10);
        assertTrue(json.get("overflowedListSnapshots").getAsLong() >= 5);
    }

    @Test void listIdentityIncludesGroupSizesAndPresenceCountsEachEntityOnlyOncePerDraw() {
        var trace = new DimensionSpawnTrace();
        trace.listSnapshot(MID, List.of(CREEPER, CREEPER));
        trace.listSnapshot(MID, List.of(CREEPER, new DimensionSpawnTrace.ListEntry(PHANTOM, 8, 1, 2)));
        var json = trace.snapshot();
        assertEquals(2, json.getAsJsonArray("candidateLists").size());
        assertEquals(2, findEntity(json, PHANTOM).get("listSnapshotsPresent").getAsInt());
    }

    @Test void multiBiomeWindowsKeepLaterTargetsEvenWithFullModdedTables() {
        var trace = new DimensionSpawnTrace();
        var entries = new java.util.ArrayList<DimensionSpawnTrace.ListEntry>();
        for (int i = 0; i < 50; i++) entries.add(new DimensionSpawnTrace.ListEntry("mod:mob_" + i, 1, 1, 1));
        for (int i = 0; i < 10; i++) trace.listSnapshot(new DimensionSpawnTrace.AttemptKey(END, "biome_" + i,"monster"), entries);
        trace.listSnapshot(MID, List.of(CREEPER));
        trace.selection(MID, CREEPER, true);
        assertFalse(trace.truncated());
        assertEquals(1, findEntity(trace.snapshot(), PHANTOM).get("selections").getAsInt());
    }

    @Test void filteredTableHasFullContextButNoUnrelatedEntityRows() {
        var trace = new DimensionSpawnTrace(PHANTOM);
        var other = new DimensionSpawnTrace.ListEntry("minecraft:enderman", 10, 4, 4);
        trace.listSnapshot(MID, List.of(other, CREEPER));
        trace.selection(MID, other, true);
        trace.selection(MID, null, true);
        trace.typeCheck(END, MIDLANDS, other.entity(), "monster");
        trace.nonNaturalPosition(END, MIDLANDS, other.entity(), "SPAWNER");
        var json = trace.snapshot();
        assertEquals(1, json.getAsJsonArray("entities").size());
        assertEquals(0, findEntity(json, PHANTOM).get("selections").getAsInt());
        assertEquals(0, json.getAsJsonArray("nonNaturalPositionChecks").size());
        var draws = json.getAsJsonArray("categoryAttempts").get(0).getAsJsonObject();
        assertEquals(1, draws.get("emptySelections").getAsInt());
        assertEquals(1, draws.get("otherSelections").getAsInt());
        assertEquals(2, json.getAsJsonArray("candidateLists").get(0).getAsJsonObject().getAsJsonArray("entries").size());
    }

    @Test void nonNaturalPositionsAreCountedByBiomeSourceAndEntity() {
        var trace = new DimensionSpawnTrace();
        trace.nonNaturalPosition(END, MIDLANDS, PHANTOM, "SPAWNER");
        trace.nonNaturalPosition(END, MIDLANDS, PHANTOM, "SPAWNER");
        trace.nonNaturalPosition(END, "minecraft:end_highlands", PHANTOM, "SPAWNER");
        trace.nonNaturalPosition(END, MIDLANDS, "minecraft:enderman", "CHUNK_GENERATION");
        var rows = trace.snapshot().getAsJsonArray("nonNaturalPositionChecks");
        assertEquals(3, rows.size());
        assertEquals(2, rows.get(0).getAsJsonObject().get("checks").getAsInt());
        assertEquals("CHUNK_GENERATION", rows.get(2).getAsJsonObject().get("source").getAsString());
        assertEquals(0, trace.typeChecks());
    }

    @Test void totalsSurviveOverflowAndLastSuccessSurvivesSampleEviction() {
        var trace = new DimensionSpawnTrace();
        var id = UUID.randomUUID();
        trace.finish(END, MIDLANDS, PHANTOM, "monster", Outcome.SPAWNED, new JsonObject(), id);
        for (int i = 0; i <= DimensionSpawnTrace.ENTITY_KEY_LIMIT; i++)
            trace.typeCheck(END, MIDLANDS, "example:mob" + i, "monster");
        for (int i = 0; i < 40; i++)
            trace.finish(END, MIDLANDS, PHANTOM, "monster", Outcome.NATIVE_PREDICATE, new JsonObject(), null);
        trace.finish(END, MIDLANDS, "untracked:late", "monster", Outcome.SPAWNED, new JsonObject(), UUID.randomUUID());
        assertTrue(trace.truncated());
        assertEquals(DimensionSpawnTrace.ENTITY_KEY_LIMIT + 1, trace.typeChecks());
        assertEquals(2, trace.spawned());
        assertEquals(id.toString(), findEntity(trace.snapshot(), PHANTOM).getAsJsonObject("lastSpawn").get("uuid").getAsString());
    }
}
