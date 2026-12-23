package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.UUID;
import dev.expedition.bridge.domain.PocketPopulation.Vote;

/** Terminal results are exclusive. Predicate and roster votes remain independent evidence. */
final class PocketSpawnTrace {
    enum Outcome {
        BEFORE_PLACEMENT, NATIVE_PREDICATE, ROSTER, WEIGHT, TOTAL_CAP, TYPE_CAP, ALTAR, OTHER_PLACEMENT_DENIAL,
        AFTER_PLACEMENT, BEFORE_POSITION, POSITION_RULES, OTHER_POSITION_DENIAL,
        FINALIZE_CANCELLED, JOIN_CANCELLED, ADD_FAILED, ADD_UNCONFIRMED, ADDED_OUTSIDE, SPAWNED
    }

    enum Roster { ALLOW, DENY, UNCONFIGURED }
    static final int SAMPLE_LIMIT = 32;
    private final EnumMap<Outcome, Long> totals = new EnumMap<>(Outcome.class);
    private final ArrayDeque<JsonObject> recent = new ArrayDeque<>();
    private final ArrayDeque<String> successes = new ArrayDeque<>();
    private long attempts;
    private long qualifiedRosterDenials;
    private JsonObject lastQualifiedDenial;

    static Outcome failedTypeCheck(boolean reachedPlacement, boolean predicate, String finalVote, Roster roster) {
        if (!reachedPlacement) return Outcome.BEFORE_PLACEMENT;
        if ("DENY".equals(finalVote)) {
            return roster == Roster.DENY ? Outcome.ROSTER : Outcome.OTHER_PLACEMENT_DENIAL;
        }
        if ("DEFAULT".equals(finalVote) && !predicate) return Outcome.NATIVE_PREDICATE;
        return Outcome.AFTER_PLACEMENT;
    }

    static Outcome failedTypeCheck(boolean reached,boolean predicate,String finalVote,Roster roster,Vote decision) {
        if(reached && "DENY".equals(finalVote)) {
            return switch(decision) {
                case PRIOR_DENIAL -> Outcome.OTHER_PLACEMENT_DENIAL;
                case NATIVE_PREDICATE -> Outcome.NATIVE_PREDICATE;
                case WEIGHT -> Outcome.WEIGHT;
                case ALTAR -> Outcome.ALTAR;
                case TOTAL_CAP -> Outcome.TOTAL_CAP;
                case TYPE_CAP -> Outcome.TYPE_CAP;
                default -> failedTypeCheck(true,predicate,finalVote,roster);
            };
        }
        return failedTypeCheck(reached,predicate,finalVote,roster);
    }

    long begin() { return ++attempts; }

    void finish(Outcome outcome, JsonObject evidence, UUID spawned) {
        if ((outcome == Outcome.SPAWNED) != (spawned != null)) throw new IllegalArgumentException("Missing or unexpected spawn identity");
        totals.merge(outcome, 1L, Long::sum);
        evidence.addProperty("outcome", outcome.name());
        if (outcome == Outcome.ROSTER && evidence.get("nativePredicate").getAsBoolean()
                && !"DENY".equals(evidence.get("voteBeforeRoster").getAsString())) {
            qualifiedRosterDenials++;
            lastQualifiedDenial = evidence;
        }
        if (recent.size() == SAMPLE_LIMIT) recent.removeFirst();
        recent.addLast(evidence);
        if (spawned != null) {
            if (successes.size() == SAMPLE_LIMIT) successes.removeFirst();
            successes.addLast(spawned.toString());
        }
    }

    JsonObject snapshot() {
        var result = new JsonObject();
        result.addProperty("candidateAttempts", attempts);
        result.addProperty("qualifiedRosterDenials", qualifiedRosterDenials);
        if (lastQualifiedDenial != null) result.add("lastQualifiedRosterDenial", lastQualifiedDenial.deepCopy());
        var counts = new JsonObject();
        for (Outcome outcome : Outcome.values()) counts.addProperty(outcome.name(), totals.getOrDefault(outcome, 0L));
        result.add("outcomes", counts);
        var samples = new JsonArray();
        recent.forEach(sample -> samples.add(sample.deepCopy()));
        result.add("recentAttempts", samples);
        var ids = new JsonArray();
        successes.forEach(ids::add);
        result.add("recentSpawnedUuids", ids);
        return result;
    }
}
