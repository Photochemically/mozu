package dev.expedition.bridge.portal;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.PocketPopulation;
import java.util.EnumMap;

/**
 * Per-instance ledger for the shared summon quota. One entry per admitted managed-child
 * decision: real summon attempts are the recorded decisions, quota rejections are the
 * TOTAL_CAP / TYPE_CAP / SUMMON_CAP votes, and final entries are ALLOW decisions that were
 * not cancelled (the mob actually joined the level). The live loaded count stays with
 * {@link dev.expedition.bridge.domain.PocketPopulation.Count#summons()} in census snapshots:
 * this ledger counts admissions, the census counts currently loaded individuals.
 */
public final class SummonQuotaLedger {
    private final EnumMap<PocketPopulation.Vote,Long> decisions=new EnumMap<>(PocketPopulation.Vote.class);
    private long joined;

    /** Record one managed-child admission decision; {@code cancelled} marks quota rejections. */
    public synchronized void record(PocketPopulation.Vote decision,boolean cancelled) {
        decisions.merge(decision,1L,Long::sum);
        if(decision==PocketPopulation.Vote.ALLOW && !cancelled)joined++;
    }

    public synchronized long attempts() {
        return decisions.values().stream().mapToLong(Long::longValue).sum();
    }

    public synchronized long joined() {
        return joined;
    }

    /** Immutable JSON export for audit snapshots; zeroes for an untouched ledger. */
    public synchronized JsonObject snapshot() {
        var json=new JsonObject();
        json.addProperty("attempts",attempts());
        json.addProperty("joined",joined);
        json.addProperty("allowed",decisions.getOrDefault(PocketPopulation.Vote.ALLOW,0L));
        json.addProperty("rejectedTotalCap",decisions.getOrDefault(PocketPopulation.Vote.TOTAL_CAP,0L));
        json.addProperty("rejectedTypeCap",decisions.getOrDefault(PocketPopulation.Vote.TYPE_CAP,0L));
        json.addProperty("rejectedSummonCap",decisions.getOrDefault(PocketPopulation.Vote.SUMMON_CAP,0L));
        return json;
    }

    /** Zeroed snapshot for instances that never saw a managed-child admission. */
    public static JsonObject empty() {
        return new SummonQuotaLedger().snapshot();
    }
}
