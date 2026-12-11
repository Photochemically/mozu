package dev.expedition.bridge.portal;

import com.google.gson.JsonObject;
import java.util.concurrent.atomic.AtomicLong;

/** JVM-wide guard votes for older audit consumers. Per-instance acceptance uses pocketSpawnWindow. */
public final class SpawnGuardCounters {
    private SpawnGuardCounters() {}

    public static final AtomicLong OVERWORLD_NATURAL_DENIED = new AtomicLong();
    public static final AtomicLong POCKET_ROSTER_DENIED = new AtomicLong();
    public static final AtomicLong POCKET_ROSTER_ALLOWED = new AtomicLong();
    public static final AtomicLong LIMBO_ROSTER_DENIED = new AtomicLong();
    public static final AtomicLong LIMBO_ROSTER_ALLOWED = new AtomicLong();

    public static JsonObject snapshot() {
        var json = new JsonObject();
        json.addProperty("overworldNaturalDenied", OVERWORLD_NATURAL_DENIED.get());
        json.addProperty("pocketRosterDenied", POCKET_ROSTER_DENIED.get());
        json.addProperty("pocketRosterAllowed", POCKET_ROSTER_ALLOWED.get());
        json.addProperty("limboRosterDenied", LIMBO_ROSTER_DENIED.get());
        json.addProperty("limboRosterAllowed", LIMBO_ROSTER_ALLOWED.get());
        return json;
    }
}
