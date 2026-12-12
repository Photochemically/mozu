package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Aggregates one dimension observation window. Pure bookkeeping: every input is a plain
 * string or a small immutable record, so the whole class is unit-testable without a world.
 *
 * <p>Buckets follow {@link PocketSpawnTrace.Outcome}; on top of the per-attempt terminal
 * results this trace keeps the pre-selection surface the pocket watch does not need:
 * category attempts, selection events, empty selections and candidate-list snapshots, so
 * "in the list but never selected" and "selected but failed its own predicate" stay
 * separable without treating static weights as probabilities.</p>
 */
final class DimensionSpawnTrace {
    static final int SAMPLE_LIMIT = 32;
    static final int LIST_SIGNATURE_LIMIT = 32;
    static final int ENTITY_KEY_LIMIT = 96;

    record EntityKey(String dimension, String biome, String entity) {}
    record AttemptKey(String dimension, String biome, String category) {}
    record ListKey(String dimension, String biome, String category, String signature) {}
    record ListEntry(String entity, int weight, int minCount, int maxCount) {}

    final class EntityStats {
        String category;
        long selections;
        long typeChecks;
        long listSnapshotsPresent;
        int lastWeight = -1;
        int lastMinCount = -1;
        int lastMaxCount = -1;
        final EnumMap<PocketSpawnTrace.Outcome, Long> outcomes = new EnumMap<>(PocketSpawnTrace.Outcome.class);
    }

    final class ListRecord {
        final java.util.List<ListEntry> entries;
        long occurrences;

        ListRecord(java.util.List<ListEntry> entries) { this.entries = java.util.List.copyOf(entries); }
    }

    private final Map<EntityKey, EntityStats> entities = new HashMap<>();
    private final Map<AttemptKey, Long> categoryAttempts = new HashMap<>();
    private final Map<AttemptKey, Long> emptySelections = new HashMap<>();
    private final Map<AttemptKey, Long> nonNaturalPositions = new HashMap<>();
    private final Map<ListKey, ListRecord> lists = new HashMap<>();
    private final ArrayDeque<JsonObject> recent = new ArrayDeque<>();
    private final ArrayDeque<String> successes = new ArrayDeque<>();
    private long overflowedEntityKeys;
    private long overflowedListSnapshots;

    private EntityStats stats(EntityKey key, String category) {
        if (entities.size() >= ENTITY_KEY_LIMIT && !entities.containsKey(key)) {
            overflowedEntityKeys++;
            return null;
        }
        var stats = entities.computeIfAbsent(key, ignored -> new EntityStats());
        if (stats.category == null) stats.category = category;
        return stats;
    }

    void categoryAttempt(String dimension, String biome, String category) {
        var key = new AttemptKey(dimension, biome, category);
        categoryAttempts.merge(key, 1L, Long::sum);
    }

    void selected(String dimension, String biome, String entity, String category, int weight, int minCount, int maxCount) {
        var stats = stats(new EntityKey(dimension, biome, entity), category);
        if (stats == null) return;
        stats.selections++;
        stats.lastWeight = weight;
        stats.lastMinCount = minCount;
        stats.lastMaxCount = maxCount;
    }

    void emptySelection(String dimension, String biome, String category) {
        emptySelections.merge(new AttemptKey(dimension, biome, category), 1L, Long::sum);
    }

    void listSnapshot(String dimension, String biome, String category, java.util.List<ListEntry> entries, String signature) {
        var key = new ListKey(dimension, biome, category, signature);
        var record = lists.get(key);
        if (record == null) {
            if (lists.size() >= LIST_SIGNATURE_LIMIT) { overflowedListSnapshots++; return; }
            record = new ListRecord(entries);
            lists.put(key, record);
        }
        record.occurrences++;
        for (var entry : entries) {
            var stats = stats(new EntityKey(dimension, biome, entry.entity()), category);
            if (stats != null) stats.listSnapshotsPresent++;
        }
    }

    void typeCheck(String dimension, String biome, String entity, String category) {
        var stats = stats(new EntityKey(dimension, biome, entity), category);
        if (stats != null) stats.typeChecks++;
    }

    void nonNaturalPosition(String dimension, String entity, String source) {
        var key = new AttemptKey(dimension, "", "source=" + source + ";entity=" + entity);
        nonNaturalPositions.merge(key, 1L, Long::sum);
    }

    void finish(String dimension, String biome, String entity, String category,
                PocketSpawnTrace.Outcome outcome, JsonObject evidence, UUID spawned) {
        if ((outcome == PocketSpawnTrace.Outcome.SPAWNED) != (spawned != null))
            throw new IllegalArgumentException("Missing or unexpected spawn identity");
        var stats = stats(new EntityKey(dimension, biome, entity), category);
        if (stats != null) stats.outcomes.merge(outcome, 1L, Long::sum);
        evidence.addProperty("outcome", outcome.name());
        if (recent.size() == SAMPLE_LIMIT) recent.removeFirst();
        recent.addLast(evidence);
        if (spawned != null) {
            if (successes.size() == SAMPLE_LIMIT) successes.removeFirst();
            successes.addLast(spawned.toString());
        }
    }

    /** Attempts that died before the candidate-list roll: player absent, distance/spawn-point
     *  rules, natural spawning disabled at that position, or the position search itself. */
    long selectionGap(AttemptKey key) {
        long attempts = categoryAttempts.getOrDefault(key, 0L);
        long selections = entities.entrySet().stream()
                .filter(e -> key.dimension().equals(e.getKey().dimension())
                        && key.biome().equals(e.getKey().biome())
                        && key.category().equals(e.getValue().category))
                .mapToLong(e -> e.getValue().selections).sum();
        long empty = emptySelections.getOrDefault(key, 0L);
        return Math.max(0L, attempts - selections - empty);
    }

    JsonObject snapshot() {
        var result = new JsonObject();
        var attempts = new JsonArray();
        var sortedAttempts = new java.util.TreeSet<>(java.util.Comparator
                .comparing(AttemptKey::dimension).thenComparing(AttemptKey::biome).thenComparing(AttemptKey::category));
        sortedAttempts.addAll(categoryAttempts.keySet());
        for (var key : sortedAttempts) {
            var row = new JsonObject();
            row.addProperty("dimension", key.dimension());
            row.addProperty("biome", key.biome());
            row.addProperty("category", key.category());
            row.addProperty("attempts", categoryAttempts.get(key));
            row.addProperty("emptySelections", emptySelections.getOrDefault(key, 0L));
            row.addProperty("selectionGap", selectionGap(key));
            attempts.add(row);
        }
        result.add("categoryAttempts", attempts);

        var byEntity = new JsonArray();
        var sortedEntities = new java.util.TreeSet<>(java.util.Comparator
                .comparing(EntityKey::dimension).thenComparing(EntityKey::biome).thenComparing(EntityKey::entity));
        sortedEntities.addAll(entities.keySet());
        for (var key : sortedEntities) {
            var stats = entities.get(key);
            var row = new JsonObject();
            row.addProperty("dimension", key.dimension());
            row.addProperty("biome", key.biome());
            row.addProperty("entity", key.entity());
            row.addProperty("category", stats.category);
            row.addProperty("selections", stats.selections);
            row.addProperty("typeChecks", stats.typeChecks);
            row.addProperty("listSnapshotsPresent", stats.listSnapshotsPresent);
            if (stats.lastWeight >= 0) {
                row.addProperty("lastObservedWeight", stats.lastWeight);
                row.addProperty("lastObservedMinCount", stats.lastMinCount);
                row.addProperty("lastObservedMaxCount", stats.lastMaxCount);
            }
            var outcomes = new JsonObject();
            for (PocketSpawnTrace.Outcome outcome : PocketSpawnTrace.Outcome.values())
                outcomes.addProperty(outcome.name(), stats.outcomes.getOrDefault(outcome, 0L));
            row.add("outcomes", outcomes);
            byEntity.add(row);
        }
        result.add("entities", byEntity);

        var listRows = new JsonArray();
        var sortedLists = new java.util.TreeSet<>(java.util.Comparator
                .comparing(ListKey::dimension).thenComparing(ListKey::biome)
                .thenComparing(ListKey::category).thenComparing(ListKey::signature));
        sortedLists.addAll(lists.keySet());
        for (var key : sortedLists) {
            var record = lists.get(key);
            var row = new JsonObject();
            row.addProperty("dimension", key.dimension());
            row.addProperty("biome", key.biome());
            row.addProperty("category", key.category());
            row.addProperty("signature", key.signature());
            row.addProperty("occurrences", record.occurrences);
            var entries = new JsonArray();
            for (var entry : record.entries) {
                var e = new JsonObject();
                e.addProperty("entity", entry.entity());
                e.addProperty("weight", entry.weight());
                e.addProperty("minCount", entry.minCount());
                e.addProperty("maxCount", entry.maxCount());
                entries.add(e);
            }
            row.add("entries", entries);
            listRows.add(row);
        }
        result.add("candidateLists", listRows);
        result.addProperty("overflowedEntityKeys", overflowedEntityKeys);
        result.addProperty("overflowedListSnapshots", overflowedListSnapshots);

        var nonNatural = new JsonObject();
        var sortedNonNatural = new java.util.TreeSet<>(java.util.Comparator
                .comparing(AttemptKey::dimension).thenComparing(AttemptKey::biome).thenComparing(AttemptKey::category));
        sortedNonNatural.addAll(nonNaturalPositions.keySet());
        for (var key : sortedNonNatural) nonNatural.addProperty(
                key.dimension() + "|" + key.category(), nonNaturalPositions.get(key));
        result.add("nonNaturalPositionChecks", nonNatural);

        var samples = new JsonArray();
        recent.forEach(sample -> samples.add(sample.deepCopy()));
        result.add("recentAttempts", samples);
        var ids = new JsonArray();
        successes.forEach(ids::add);
        result.add("recentSpawnedUuids", ids);
        return result;
    }

    /** Per-(tick, key) mark with automatic clearing when the tick advances. Bounded. */
    static final class ObservationDedupe {
        private static final int CAP = 4096;
        private final java.util.HashSet<String> seen = new java.util.HashSet<>();
        private long tick = Long.MIN_VALUE;

        boolean mark(long nowTick, String key) {
            if (nowTick != tick) { seen.clear(); tick = nowTick; }
            if (seen.size() >= CAP) return false;
            return seen.add(key);
        }
    }
}
