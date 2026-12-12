package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;

/** Pure window bookkeeping. One position search can perform several draws and one
 * draw can lead to multiple checks, including in a different biome. */
final class DimensionSpawnTrace {
    static final int SAMPLE_LIMIT = 32;
    static final int LIST_SIGNATURE_LIMIT = 256;
    static final int ENTITY_KEY_LIMIT = 2048;

    record EntityKey(String dimension, String biome, String entity, String category) {}
    record AttemptKey(String dimension, String biome, String category) {}
    record ListEntry(String entity, int weight, int minCount, int maxCount) {}
    private record ListKey(AttemptKey origin, List<ListEntry> entries) {}
    private record NonNatural(String dimension, String biome, String entity, String source) {}

    private static final class CategoryStats {
        long attempts, withoutDrawCall, selectionCalls, emptySelections, otherSelections, noTable;
    }

    private static final class EntityStats {
        long selections, typeChecks, listSnapshotsPresent;
        ListEntry last;
        JsonObject lastSpawn;
        final EnumMap<PocketSpawnTrace.Outcome, Long> outcomes = new EnumMap<>(PocketSpawnTrace.Outcome.class);
    }

    private final String entityFilter;
    private final Map<EntityKey, EntityStats> entities = new LinkedHashMap<>();
    private final Map<AttemptKey, CategoryStats> categories = new LinkedHashMap<>();
    private final Map<NonNatural, Long> nonNatural = new LinkedHashMap<>();
    private final Map<ListKey, Long> lists = new LinkedHashMap<>();
    private final ArrayDeque<JsonObject> recent = new ArrayDeque<>();
    private final ArrayDeque<String> successes = new ArrayDeque<>();
    private long overflowedEntityKeys, overflowedListSnapshots, overflowedOtherKeys;
    private long typeChecks, spawned;
    private CategoryStats pendingSearch;

    DimensionSpawnTrace() { this(null); }
    DimensionSpawnTrace(String entityFilter) { this.entityFilter = entityFilter; }

    boolean includes(String entity) { return entityFilter == null || entityFilter.equals(entity); }
    long typeChecks() { return typeChecks; }
    long spawned() { return spawned; }
    boolean truncated() { return overflowedEntityKeys + overflowedListSnapshots + overflowedOtherKeys > 0; }

    private EntityStats stats(EntityKey key) {
        if (entities.size() >= ENTITY_KEY_LIMIT && !entities.containsKey(key)) {
            overflowedEntityKeys++;
            return null;
        }
        return entities.computeIfAbsent(key, ignored -> new EntityStats());
    }

    private CategoryStats category(AttemptKey key) {
        if (categories.size() >= ENTITY_KEY_LIMIT && !categories.containsKey(key)) {
            overflowedOtherKeys++;
            return null;
        }
        return categories.computeIfAbsent(key, ignored -> new CategoryStats());
    }

    void categoryAttempt(String dimension, String biome, String category) {
        pendingSearch = category(new AttemptKey(dimension, biome, category));
        if (pendingSearch != null) pendingSearch.attempts++;
    }

    // Mark before applying draw-position or entity filters. The search started
    // at its own origin, independent of where the later roll takes place.
    void reachedSelection() { pendingSearch = null; }

    void categoryEnd() {
        if (pendingSearch != null) pendingSearch.withoutDrawCall++;
        pendingSearch = null;
    }

    void selection(AttemptKey key, ListEntry selected, boolean sawTable) {
        var group = category(key);
        if (group != null) {
            group.selectionCalls++;
            if (!sawTable) group.noTable++;
            if (selected == null) group.emptySelections++;
            else if (!includes(selected.entity())) group.otherSelections++;
        }
        if (selected == null || !includes(selected.entity())) return;
        var row = stats(new EntityKey(key.dimension(), key.biome(), selected.entity(), key.category()));
        if (row == null) return;
        row.selections++;
        row.last = selected;
    }

    // Retain the whole table as context even when only one entity is tracked.
    // List equality includes order, duplicate rows and both group size bounds.
    void listSnapshot(AttemptKey key, List<ListEntry> entries) {
        var table = new ListKey(key, List.copyOf(entries));
        if (lists.size() >= LIST_SIGNATURE_LIMIT && !lists.containsKey(table)) overflowedListSnapshots++;
        else lists.merge(table, 1L, Long::sum);
        Set<String> seen = new HashSet<>();
        for (var item : entries) {
            if (!includes(item.entity()) || !seen.add(item.entity())) continue;
            var row = stats(new EntityKey(key.dimension(), key.biome(), item.entity(), key.category()));
            if (row != null) row.listSnapshotsPresent++;
        }
    }

    void typeCheck(String dimension, String biome, String entity, String category) {
        if (!includes(entity)) return;
        typeChecks++;
        var row = stats(new EntityKey(dimension, biome, entity, category));
        if (row != null) row.typeChecks++;
    }

    void nonNaturalPosition(String dimension, String biome, String entity, String source) {
        if (!includes(entity)) return;
        var key = new NonNatural(dimension, biome, entity, source);
        if (nonNatural.size() >= ENTITY_KEY_LIMIT && !nonNatural.containsKey(key)) {
            overflowedOtherKeys++;
            return;
        }
        nonNatural.merge(key, 1L, Long::sum);
    }

    void finish(String dimension, String biome, String entity, String category,
                PocketSpawnTrace.Outcome outcome, JsonObject evidence, UUID identity) {
        if ((outcome == PocketSpawnTrace.Outcome.SPAWNED) != (identity != null))
            throw new IllegalArgumentException("Missing or unexpected spawn identity");
        if (!includes(entity)) return;
        var row = stats(new EntityKey(dimension, biome, entity, category));
        if (row != null) row.outcomes.merge(outcome, 1L, Long::sum);
        evidence.addProperty("outcome", outcome.name());
        if (recent.size() == SAMPLE_LIMIT) recent.removeFirst();
        recent.addLast(evidence);
        if (identity != null) {
            spawned++;
            evidence.addProperty("uuid", identity.toString());
            if (row != null) row.lastSpawn = evidence;
            if (successes.size() == SAMPLE_LIMIT) successes.removeFirst();
            successes.addLast(identity.toString());
        }
    }

    private static JsonObject group(AttemptKey key) {
        var row = new JsonObject();
        row.addProperty("dimension", key.dimension());
        row.addProperty("biome", key.biome());
        row.addProperty("category", key.category());
        return row;
    }

    JsonObject snapshot() {
        var result = new JsonObject();
        var attempts = new JsonArray();
        categories.forEach((key, stats) -> {
            var row = group(key);
            row.addProperty("attempts", stats.attempts);
            row.addProperty("searchesWithoutSelectionCall", stats.withoutDrawCall);
            row.addProperty("selectionCalls", stats.selectionCalls);
            row.addProperty("emptySelections", stats.emptySelections);
            row.addProperty("otherSelections", stats.otherSelections);
            row.addProperty("selectionCallsWithoutTable", stats.noTable);
            attempts.add(row);
        });
        result.add("categoryAttempts", attempts);

        var byEntity = new JsonArray();
        entities.forEach((key, stats) -> {
            var row = group(new AttemptKey(key.dimension(), key.biome(), key.category()));
            row.addProperty("entity", key.entity());
            row.addProperty("selections", stats.selections);
            row.addProperty("typeChecks", stats.typeChecks);
            row.addProperty("listSnapshotsPresent", stats.listSnapshotsPresent);
            if (stats.last != null) {
                row.addProperty("lastObservedWeight", stats.last.weight());
                row.addProperty("lastObservedMinCount", stats.last.minCount());
                row.addProperty("lastObservedMaxCount", stats.last.maxCount());
            }
            if (stats.lastSpawn != null) row.add("lastSpawn", stats.lastSpawn.deepCopy());
            var outcomes = new JsonObject();
            for (var outcome : PocketSpawnTrace.Outcome.values())
                outcomes.addProperty(outcome.name(), stats.outcomes.getOrDefault(outcome, 0L));
            row.add("outcomes", outcomes);
            byEntity.add(row);
        });
        result.add("entities", byEntity);
        var listRows = new JsonArray();
        lists.forEach((key, occurrences) -> {
            var row = group(key.origin());
            row.addProperty("occurrences", occurrences);
            var entries = new JsonArray();
            for (var entry : key.entries()) {
                var e = new JsonObject();
                e.addProperty("entity", entry.entity());
                e.addProperty("weight", entry.weight());
                e.addProperty("minCount", entry.minCount());
                e.addProperty("maxCount", entry.maxCount());
                entries.add(e);
            }
            row.add("entries", entries);
            listRows.add(row);
        });
        result.add("candidateLists", listRows);
        result.addProperty("totalTypeChecks", typeChecks);
        result.addProperty("totalSpawned", spawned);
        result.addProperty("truncated", truncated());
        result.addProperty("overflowedEntityKeys", overflowedEntityKeys);
        result.addProperty("overflowedListSnapshots", overflowedListSnapshots);
        result.addProperty("overflowedOtherKeys", overflowedOtherKeys);
        var other = new JsonArray();
        nonNatural.forEach((key, n) -> {
            var row = new JsonObject();
            row.addProperty("dimension", key.dimension());
            row.addProperty("biome", key.biome());
            row.addProperty("entity", key.entity());
            row.addProperty("source", key.source());
            row.addProperty("checks", n);
            other.add(row);
        });
        result.add("nonNaturalPositionChecks", other);
        var samples = new JsonArray();
        recent.forEach(sample -> samples.add(sample.deepCopy()));
        result.add("recentAttempts", samples);
        var ids = new JsonArray();
        successes.forEach(ids::add);
        result.add("recentSpawnedUuids", ids);
        return result;
    }
}
