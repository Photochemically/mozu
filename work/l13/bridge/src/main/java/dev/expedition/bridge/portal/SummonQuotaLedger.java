package dev.expedition.bridge.portal;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.PocketPopulation.Vote;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Server-thread only. Decisions and final addEntity outcomes are independent counters. */
public final class SummonQuotaLedger {
    private final EnumMap<Vote,Long> decisions=new EnumMap<>(Vote.class);
    private long joined,externalCancelled,addFailed,quotaDenied,overridden;

    /** Keep the exact object, not just its UUID (duplicate UUIDs can fail independently).
     * A pending event lives at most until the end of this dungeon tick. */
    static final class Tracker<E> {
        private record Attempt(SummonQuotaLedger ledger,Vote vote,BooleanSupplier cancelled) {}
        private final Map<UUID,SummonQuotaLedger> instances=new HashMap<>();
        private final Map<E,Attempt> pending=new IdentityHashMap<>();

        void begin(UUID portal,E entity,Vote vote,BooleanSupplier cancelled) {
            var ledger=instances.computeIfAbsent(portal,id->new SummonQuotaLedger());
            ledger.decisions.merge(vote,1L,Long::sum);
            pending.put(entity,new Attempt(ledger,vote,cancelled));
        }

        void finish(E entity,boolean added) {
            var attempt=pending.remove(entity);
            if(attempt==null)return;
            var ledger=attempt.ledger();
            var vote=attempt.vote();
            if(added) {
                ledger.joined++;
                if(vote!=Vote.ALLOW)ledger.overridden++;
            } else if(!attempt.cancelled().getAsBoolean())ledger.addFailed++;
            else if(vote==Vote.ALLOW || vote==Vote.PRIOR_DENIAL)ledger.externalCancelled++;
            else ledger.quotaDenied++;
        }

        JsonObject snapshot(UUID portal) {
            var ledger=instances.get(portal);
            return ledger==null ? empty() : ledger.snapshot();
        }

        void endTick(){pending.clear();}
        void reset(){endTick();instances.clear();}
    }

    private JsonObject snapshot() {
        var json=new JsonObject();
        long attempts=decisions.values().stream().mapToLong(Long::longValue).sum();
        json.addProperty("attempts",attempts);
        json.addProperty("allowed",decisions.getOrDefault(Vote.ALLOW,0L));
        json.addProperty("priorDenial",decisions.getOrDefault(Vote.PRIOR_DENIAL,0L));
        json.addProperty("rejectedTotalCap",decisions.getOrDefault(Vote.TOTAL_CAP,0L));
        json.addProperty("rejectedTypeCap",decisions.getOrDefault(Vote.TYPE_CAP,0L));
        json.addProperty("rejectedSummonCap",decisions.getOrDefault(Vote.SUMMON_CAP,0L));
        json.addProperty("joined",joined);
        json.addProperty("quotaDenied",quotaDenied);
        json.addProperty("externalCancelled",externalCancelled);
        json.addProperty("addFailed",addFailed);
        json.addProperty("unconfirmed",attempts-joined-quotaDenied-externalCancelled-addFailed);
        json.addProperty("joinedAfterDenial",overridden);
        return json;
    }

    public static JsonObject empty() {
        return new SummonQuotaLedger().snapshot();
    }
}
