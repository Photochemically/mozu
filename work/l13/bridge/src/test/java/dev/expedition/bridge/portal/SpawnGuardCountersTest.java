package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The spawn guard counters are the runtime observation surface for pocket respawn
 * verification: they must expose every decision kind, increase monotonically and land in
 * the state audit snapshot so a batch can tell "no attempt reached the roster" apart from
 * "denied" and "allowed".
 */
class SpawnGuardCountersTest {
    @Test void snapshotExposesAllDecisionKinds() {
        var json=SpawnGuardCounters.snapshot();
        for(var key:new String[]{"overworldNaturalDenied","pocketRosterDenied","pocketRosterAllowed",
                "limboRosterDenied","limboRosterAllowed"})
            assertTrue(json.has(key),key+" must be present");
    }

    @Test void incrementsAreVisibleInTheNextSnapshot() {
        long beforeOverworld=SpawnGuardCounters.OVERWORLD_NATURAL_DENIED.get();
        long beforePocketDenied=SpawnGuardCounters.POCKET_ROSTER_DENIED.get();
        long beforePocketAllowed=SpawnGuardCounters.POCKET_ROSTER_ALLOWED.get();
        long beforeLimboDenied=SpawnGuardCounters.LIMBO_ROSTER_DENIED.get();
        long beforeLimboAllowed=SpawnGuardCounters.LIMBO_ROSTER_ALLOWED.get();

        SpawnGuardCounters.OVERWORLD_NATURAL_DENIED.incrementAndGet();
        SpawnGuardCounters.POCKET_ROSTER_DENIED.incrementAndGet();
        SpawnGuardCounters.POCKET_ROSTER_ALLOWED.incrementAndGet();
        SpawnGuardCounters.LIMBO_ROSTER_DENIED.incrementAndGet();
        SpawnGuardCounters.LIMBO_ROSTER_ALLOWED.incrementAndGet();

        var json=SpawnGuardCounters.snapshot();
        assertEquals(beforeOverworld+1,json.get("overworldNaturalDenied").getAsLong());
        assertEquals(beforePocketDenied+1,json.get("pocketRosterDenied").getAsLong());
        assertEquals(beforePocketAllowed+1,json.get("pocketRosterAllowed").getAsLong());
        assertEquals(beforeLimboDenied+1,json.get("limboRosterDenied").getAsLong());
        assertEquals(beforeLimboAllowed+1,json.get("limboRosterAllowed").getAsLong());
    }
}
