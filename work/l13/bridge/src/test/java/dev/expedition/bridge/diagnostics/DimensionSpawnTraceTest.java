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

    @Test void aggregatesSelectionsChecksAndOutcomesPerDimensionBiomeEntity() {
        var trace = new DimensionSpawnTrace();
        trace.categoryAttempt(NETHER, "minecraft:warped_forest", "monster");
        trace.selected(NETHER, "minecraft:warped_forest", PHANTOM, "monster", 8, 1, 1);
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
        assertEquals(0, attempts.get(0).getAsJsonObject().get("selectionGap").getAsLong());
    }

    @Test void selectionGapSeparatesEmptyRollsFromDiedBeforeSelection() {
        var trace = new DimensionSpawnTrace();
        trace.categoryAttempt(END, MIDLANDS, "monster");
        trace.categoryAttempt(END, MIDLANDS, "monster");
        trace.categoryAttempt(END, MIDLANDS, "monster");
        trace.selected(END, MIDLANDS, PHANTOM, "monster", 8, 1, 1);
        trace.emptySelection(END, MIDLANDS, "monster");

        var attempts = trace.snapshot().getAsJsonArray("categoryAttempts");
        var row = attempts.get(0).getAsJsonObject();
        assertEquals(3, row.get("attempts").getAsLong());
        assertEquals(1, row.get("emptySelections").getAsLong());
        assertEquals(1, row.get("selectionGap").getAsLong());
    }

    @Test void entitiesFromOtherDimensionsAndBiomesStaySeparate() {
        var trace = new DimensionSpawnTrace();
        trace.selected(NETHER, "minecraft:warped_forest", PHANTOM, "monster", 8, 1, 1);
        trace.selected(END, MIDLANDS, PHANTOM, "monster", 8, 1, 1);
        trace.selected(NETHER, "minecraft:basalt_deltas", BONE_IMP, "monster", 25, 1, 2);
        assertEquals(3, trace.snapshot().getAsJsonArray("entities").size());
    }

    @Test void listSnapshotsRecordActualWeightsPresenceAndOccurrences() {
        var trace = new DimensionSpawnTrace();
        var entries = List.of(
                new DimensionSpawnTrace.ListEntry("minecraft:enderman", 10, 4, 4),
                new DimensionSpawnTrace.ListEntry(PHANTOM, 8, 1, 1));
        trace.listSnapshot(END, MIDLANDS, "monster", entries, "born_in_chaos_v1:phantom_creeper:8;minecraft:enderman:10");
        trace.listSnapshot(END, MIDLANDS, "monster", entries, "born_in_chaos_v1:phantom_creeper:8;minecraft:enderman:10");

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
            trace.listSnapshot(NETHER, "minecraft:warped_forest", "monster",
                    List.of(new DimensionSpawnTrace.ListEntry(PHANTOM, 8, 1, 1)), "sig-" + i);
        }
        var json = trace.snapshot();
        assertTrue(json.getAsJsonArray("entities").size() <= DimensionSpawnTrace.ENTITY_KEY_LIMIT);
        assertTrue(json.getAsJsonArray("candidateLists").size() <= DimensionSpawnTrace.LIST_SIGNATURE_LIMIT);
        assertTrue(json.get("overflowedEntityKeys").getAsLong() >= 10);
        assertTrue(json.get("overflowedListSnapshots").getAsLong() >= 5);
    }

    @Test void dedupeMarksOncePerTickAndClearsOnTickChange() {
        var dedupe = new DimensionSpawnTrace.ObservationDedupe();
        assertTrue(dedupe.mark(100L, "a"));
        assertFalse(dedupe.mark(100L, "a"));
        assertTrue(dedupe.mark(100L, "b"));
        assertTrue(dedupe.mark(101L, "a"));
        assertTrue(dedupe.mark(102L, "a"));
    }

    @Test void dedupeIsBoundedAndNeverDropsWithinItsOwnTick() {
        var dedupe = new DimensionSpawnTrace.ObservationDedupe();
        int accepted = 0;
        for (int i = 0; i < 10_000; i++) {
            if (dedupe.mark(7L, "k" + i)) accepted++;
        }
        assertEquals(4096, accepted);
        assertFalse(dedupe.mark(7L, "k0"));
    }

    @Test void nonNaturalPositionsAreCountedBySourceAndEntity() {
        var trace = new DimensionSpawnTrace();
        trace.nonNaturalPosition(END, PHANTOM, "SPAWNER");
        trace.nonNaturalPosition(END, PHANTOM, "SPAWNER");
        trace.nonNaturalPosition(END, "minecraft:enderman", "CHUNK_GENERATION");
        var json = trace.snapshot().getAsJsonObject("nonNaturalPositionChecks");
        assertEquals(2, json.get("minecraft:the_end|source=SPAWNER;entity=born_in_chaos_v1:phantom_creeper").getAsLong());
        assertEquals(1, json.get("minecraft:the_end|source=CHUNK_GENERATION;entity=minecraft:enderman").getAsLong());
    }
}
