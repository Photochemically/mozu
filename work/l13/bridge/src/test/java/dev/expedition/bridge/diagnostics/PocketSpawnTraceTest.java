package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonObject;
import java.util.UUID;
import dev.expedition.bridge.domain.PocketPopulation.Vote;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.*;
import static org.junit.jupiter.api.Assertions.*;

class PocketSpawnTraceTest {
    @Test void distinctBridgeVotesCannotInflateQualifiedRosterDenials() {
        var trace=new PocketSpawnTrace();
        for(var vote:java.util.List.of(Vote.PRIOR_DENIAL,Vote.NATIVE_PREDICATE,Vote.ROSTER,Vote.WEIGHT,Vote.TOTAL_CAP,Vote.TYPE_CAP)) {
            boolean predicate=vote!=Vote.NATIVE_PREDICATE;
            var result=failedTypeCheck(true,predicate,"DENY",vote==Vote.ROSTER?Roster.DENY:Roster.ALLOW,vote);
            trace.begin();
            trace.finish(result,denial(predicate,vote==Vote.PRIOR_DENIAL?"DENY":"DEFAULT"),null);
        }
        var json=trace.snapshot();
        assertEquals(1,json.get("qualifiedRosterDenials").getAsInt());
        for(String key:java.util.List.of("OTHER_PLACEMENT_DENIAL","NATIVE_PREDICATE","ROSTER","WEIGHT","TOTAL_CAP","TYPE_CAP"))
            assertEquals(1,json.getAsJsonObject("outcomes").get(key).getAsInt(),key);
    }

    @Test void resolveActualVoteAndNativePredicateIndependently() {
        assertEquals(Outcome.BEFORE_PLACEMENT, failedTypeCheck(false, false, "UNREACHED", Roster.UNCONFIGURED));
        assertEquals(Outcome.NATIVE_PREDICATE, failedTypeCheck(true, false, "DEFAULT", Roster.ALLOW));
        assertEquals(Outcome.ROSTER, failedTypeCheck(true, false, "DENY", Roster.DENY));
        assertEquals(Outcome.OTHER_PLACEMENT_DENIAL, failedTypeCheck(true, true, "DENY", Roster.ALLOW));
        assertEquals(Outcome.AFTER_PLACEMENT, failedTypeCheck(true, false, "ALLOW", Roster.DENY));
        assertEquals(Outcome.AFTER_PLACEMENT, failedTypeCheck(true, true, "DEFAULT", Roster.UNCONFIGURED));
    }

    @Test void scopeExcludesOtherTypesDimensionsAndTheNeighbouringPocketAtItsBoundary() {
        var dungeon = net.minecraft.resources.ResourceLocation.parse("dimdoors:dungeon_pockets");
        var creeper = net.minecraft.resources.ResourceLocation.parse("minecraft:creeper");
        var portal = UUID.randomUUID();
        var watch = new PocketSpawnWatch.Scope(portal, 42, 2, dungeon, creeper,
                new dev.expedition.bridge.domain.BlockBounds(0, 32, 0, 15, 63, 15));
        var corner = new net.minecraft.core.BlockPos(15, 63, 15);
        assertTrue(watch.includes(dungeon, creeper, corner));
        assertFalse(watch.includes(dungeon, creeper, corner.east()));
        assertFalse(watch.includes(dungeon, creeper, corner.above()));
        assertFalse(watch.includes(dungeon, net.minecraft.resources.ResourceLocation.parse("minecraft:zombie"), corner));
        assertFalse(watch.includes(net.minecraft.resources.ResourceLocation.parse("minecraft:the_end"), creeper, corner));
        assertTrue(watch.requested(portal));
        assertFalse(watch.requested(UUID.randomUUID()));
    }

    private static JsonObject denial(boolean predicate, String prior) {
        var row = new JsonObject();
        row.addProperty("nativePredicate", predicate);
        row.addProperty("voteBeforeRoster", prior);
        return row;
    }

    @Test void cleanDenialSurvivesLaterIneligibleAndOverlappingDenials() {
        var trace = new PocketSpawnTrace();
        trace.begin();
        trace.finish(Outcome.ROSTER, denial(true, "DEFAULT"), null);
        for (int i=0; i<SAMPLE_LIMIT; i++) {
            trace.begin();
            trace.finish(Outcome.ROSTER, denial(i % 2 == 0, "DENY"), null);
        }
        var snap = trace.snapshot();
        assertEquals(1, snap.get("qualifiedRosterDenials").getAsInt());
        assertEquals(SAMPLE_LIMIT+1, snap.getAsJsonObject("outcomes").get("ROSTER").getAsInt());
        assertEquals("DEFAULT", snap.getAsJsonObject("lastQualifiedRosterDenial").get("voteBeforeRoster").getAsString());
    }

    @Test void cleanWindowHasNoAttemptsAndCannotPromoteAPlacementToASpawn() {
        var trace = new PocketSpawnTrace();
        assertEquals(0, trace.snapshot().get("candidateAttempts").getAsLong());
        assertThrows(IllegalArgumentException.class, () -> trace.finish(Outcome.SPAWNED, new JsonObject(), null));
        assertThrows(IllegalArgumentException.class, () -> trace.finish(Outcome.ADD_FAILED, new JsonObject(), UUID.randomUUID()));
        trace.begin();
        trace.finish(Outcome.ADD_UNCONFIRMED, new JsonObject(), null);
        assertEquals(0, trace.snapshot().getAsJsonArray("recentSpawnedUuids").size());
    }

    @Test void independentWindowsAndBoundedUuidEvidence() {
        var first = new PocketSpawnTrace();
        UUID last = null;
        for (int i=0; i<=SAMPLE_LIMIT; i++) {
            last = UUID.randomUUID();
            first.begin();
            first.finish(Outcome.SPAWNED, new JsonObject(), last);
        }
        var snapshot = first.snapshot();
        assertEquals(SAMPLE_LIMIT+1, snapshot.get("candidateAttempts").getAsInt());
        assertEquals(SAMPLE_LIMIT+1, snapshot.getAsJsonObject("outcomes").get("SPAWNED").getAsInt());
        assertEquals(SAMPLE_LIMIT, snapshot.getAsJsonArray("recentAttempts").size());
        assertEquals(last.toString(), snapshot.getAsJsonArray("recentSpawnedUuids").get(SAMPLE_LIMIT-1).getAsString());
        assertEquals(0, new PocketSpawnTrace().snapshot().getAsJsonArray("recentSpawnedUuids").size());
    }
}
