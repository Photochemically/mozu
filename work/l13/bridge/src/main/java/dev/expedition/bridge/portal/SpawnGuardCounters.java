package dev.expedition.bridge.portal;

import com.google.gson.JsonObject;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Session counters for spawn guard decisions, exposed through the state audit snapshot so
 * isolated runtime batches can distinguish the three outcomes required for pocket respawn
 * verification:
 * <ul>
 *   <li>no natural spawn attempt reached the roster — the relevant counters stay zero;</li>
 *   <li>attempts were denied by the roster — the {@code denied} counter is positive;</li>
 *   <li>attempts were allowed by the roster — the {@code allowed} counter is positive and
 *       entity presence is confirmed on site (allowed does not guarantee the entity
 *       actually spawned: light, ground and its own predicate can still refuse it).</li>
 * </ul>
 *
 * <p>Counters are monotonic session observations, never gameplay state; they are not
 * persisted and reset on restart.</p>
 */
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
