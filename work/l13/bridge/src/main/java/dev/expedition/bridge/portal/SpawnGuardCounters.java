package dev.expedition.bridge.portal;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.PocketPopulation.Vote;
import java.util.EnumMap;
import java.util.concurrent.atomic.AtomicLong;

/** JVM-wide guard votes for older audit consumers. Per-instance acceptance uses pocketSpawnWindow. */
public final class SpawnGuardCounters {
    private SpawnGuardCounters() {}

    public static final AtomicLong OVERWORLD_NATURAL_DENIED = new AtomicLong();
    public static final AtomicLong POCKET_ROSTER_DENIED = new AtomicLong();
    public static final AtomicLong POCKET_ROSTER_ALLOWED = new AtomicLong();
    public static final AtomicLong LIMBO_ROSTER_DENIED = new AtomicLong();
    public static final AtomicLong LIMBO_ROSTER_ALLOWED = new AtomicLong();

    private static final EnumMap<Vote,AtomicLong> throttled=new EnumMap<>(Vote.class);
    private static final EnumMap<Vote,AtomicLong> summons=new EnumMap<>(Vote.class);
    static {
        for(var vote:Vote.values()) {
            throttled.put(vote,new AtomicLong());
            summons.put(vote,new AtomicLong());
        }
    }
    public static void throttle(Vote reason){throttled.get(reason).incrementAndGet();}
    public static void summon(Vote decision){summons.get(decision).incrementAndGet();}

    public static JsonObject snapshot() {
        var json = new JsonObject();
        json.addProperty("overworldNaturalDenied", OVERWORLD_NATURAL_DENIED.get());
        json.addProperty("pocketRosterDenied", POCKET_ROSTER_DENIED.get());
        json.addProperty("pocketRosterAllowed", POCKET_ROSTER_ALLOWED.get());
        json.addProperty("limboRosterDenied", LIMBO_ROSTER_DENIED.get());
        json.addProperty("limboRosterAllowed", LIMBO_ROSTER_ALLOWED.get());
        var limits=new JsonObject();
        for(var vote:new Vote[]{Vote.WEIGHT,Vote.TYPE_CAP,Vote.TOTAL_CAP})
            limits.addProperty(vote.name(),throttled.get(vote).get());
        json.add("pocketThrottled",limits);
        var children=new JsonObject();
        for(var vote:new Vote[]{Vote.ALLOW,Vote.PRIOR_DENIAL,Vote.TYPE_CAP,Vote.TOTAL_CAP,Vote.SUMMON_CAP})
            children.addProperty(vote.name(),summons.get(vote).get());
        json.add("pocketSummonVotes",children);
        return json;
    }
}
