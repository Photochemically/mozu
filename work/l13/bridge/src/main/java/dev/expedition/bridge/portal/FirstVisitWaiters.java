package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import java.util.*;
import java.util.function.Predicate;

/**
 * Consent to departure lasts only for the current build and a continuous wait at the door.
 * It is separate from the durable journey, which must retain its outcome on voluntary retry.
 */
final class FirstVisitWaiters {
    private final UUID portal;
    private final TravelRoute route;
    private final Map<UUID,UUID> waiting=new LinkedHashMap<>();

    FirstVisitWaiters(UUID portal,PortalKind kind){
        this.portal=portal;
        this.route=TravelRoute.of(kind,true);
    }
    private boolean eligible(TravelOperation op) {
        return op!=null && op.portal().equals(portal) && op.route()==route
                && op.state()==TravelOperation.State.PREPARED && op.outcome()==TravelOperation.Outcome.DESTINATION;
    }
    void join(TravelOperation op) {
        if(!eligible(op))throw new IllegalArgumentException("Not waiting for this destination");
        waiting.put(op.player(),op.id());
    }
    void retain(Predicate<UUID> stillPresent) { waiting.keySet().removeIf(id->!stillPresent.test(id)); }
    boolean permits(UUID player,TravelOperation op) {
        return eligible(op) && player.equals(op.player()) && op.id().equals(waiting.get(player));
    }
}
