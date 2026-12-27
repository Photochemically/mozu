package dev.expedition.bridge.domain;

import java.util.Objects;
import java.util.UUID;

/** Persist before any generation or teleport. A retry may reselect unsafe footing, but never the outcome. */
public final class TravelOperation {
    public enum Outcome { DESTINATION, LIMBO }
    public enum State { PREPARED, LANDED }
    private final UUID id,player,portal;
    private final TravelRoute route;
    private final PortalRecord.Site source,anchor;
    private final Outcome outcome;
    private State state;
    private PortalRecord.Site landing;
    private long releaseAfter;
    // Ephemeral only. A restart always requires a fresh durable acknowledgement.
    private boolean entryWritten;
    @FunctionalInterface public interface Checkpoint { void save() throws java.io.IOException; }
    public void checkpointEntry(PortalRecord record,Checkpoint checkpoint) throws java.io.IOException {
        if(!route.entering()||state!=State.PREPARED||!belongsTo(record))
            throw new IllegalStateException("Invalid exploration entry intent");
        if(entryWritten&&anchor.equals(record.returnAnchor(player))
                &&record.visits().presence(player)==VisitLedger.Presence.ENTERING)return;
        entryWritten=false;
        record.bindReturnAnchor(player,anchor);
        record.visits().entryIntent(player);
        checkpoint.save();
        entryWritten=true;
    }
    public TravelOperation(UUID id,UUID player,UUID portal,TravelRoute route,PortalRecord.Site source,
                           PortalRecord.Site anchor,Outcome outcome,State state,PortalRecord.Site landing,long releaseAfter) {
        this.id=Objects.requireNonNull(id);this.player=Objects.requireNonNull(player);this.portal=Objects.requireNonNull(portal);
        this.route=Objects.requireNonNull(route);this.source=Objects.requireNonNull(source);this.anchor=Objects.requireNonNull(anchor);
        this.outcome=Objects.requireNonNull(outcome);this.state=Objects.requireNonNull(state);this.landing=landing;this.releaseAfter=releaseAfter;
        if(outcome==Outcome.LIMBO && route.limboBasisPoints()==0)throw new IllegalArgumentException("Risk-free route cannot select Limbo");
        if(state==State.LANDED && landing==null)throw new IllegalArgumentException("Completed transit missing destination");
        if(landing!=null)validateLanding(landing);
    }
    public UUID id(){return id;} public UUID player(){return player;} public UUID portal(){return portal;}
    public TravelRoute route(){return route;} public PortalRecord.Site source(){return source;}
    public PortalRecord.Site anchor(){return anchor;} public Outcome outcome(){return outcome;}
    public State state(){return state;} public PortalRecord.Site landing(){return landing;} public long releaseAfter(){return releaseAfter;}
    public boolean matches(UUID portal,TravelRoute route,PortalRecord.Site source) {
        return this.portal.equals(portal) && this.route==route && this.source.equals(source);
    }
    /** Validate at use time. Older completed trips and receipts of detached pockets stay readable. */
    public boolean belongsTo(PortalRecord record) {
        if(record==null || !record.id().equals(portal) || route.living()
                || route!=TravelRoute.of(record.kind(),route.entering()))return false;
        if(route.entering())return record.entrance().equals(source) && source.equals(anchor);
        return record.destination()!=null && record.exits().contains(source)
                && anchor.equals(record.returnAnchor(player));
    }
    public boolean canConfirm(PortalRecord record) {
        if(!belongsTo(record) || landing==null || !anchor.equals(record.returnAnchor(player)))return false;
        if(outcome==Outcome.LIMBO)return true;
        if(!route.entering())return landing.dimension().equals(anchor.dimension());
        var d=record.destination();
        return record.phase()==PortalRecord.Phase.READY && d!=null && NativeRiftPlan.inside(d,landing);
    }

    public void bindLanding(PortalRecord.Site landing) {
        if(state!=State.PREPARED)throw new IllegalStateException("Completed transit cannot move again");
        validateLanding(Objects.requireNonNull(landing));this.landing=landing;
    }
    private void validateLanding(PortalRecord.Site landing) {
        if((outcome==Outcome.LIMBO)!=landing.dimension().equals("dimdoors:limbo"))
            throw new IllegalArgumentException("Landing contradicts persisted outcome");
        if(outcome==Outcome.DESTINATION && !route.living()) {
            // A managed exit must return to the player's own source dimension, recorded on the anchor.
            String expected=route.entering()?"dimdoors:dungeon_pockets":anchor.dimension();
            if(!landing.dimension().equals(expected))throw new IllegalArgumentException("Landing violates route direction");
        }
    }
    public void landed(long now) {
        if(landing==null)throw new IllegalStateException("Missing landing intent");
        if(state==State.LANDED)return;
        // Keep this server tick journaled, including duplicate upper/lower door callbacks.
        releaseAfter=Math.addExact(now,1);state=State.LANDED;
    }
    public boolean mayRelease(boolean clearOfTriggers,long now) {
        return state==State.LANDED && now>=releaseAfter && clearOfTriggers;
    }
}
