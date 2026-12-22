package dev.expedition.bridge.domain;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Only confirmed departure releases a participant. Logging out and death never do. */
public final class VisitLedger {
    public enum Presence { ENTERING, ACTIVE, DISCONNECTED, AWAITING_RESPAWN, EXITED }
    private final Map<UUID, Presence> participants = new LinkedHashMap<>();
    private boolean hasArrived;
    private int outstanding;
    private void update(UUID player, Presence next) {
        var previous=participants.put(Objects.requireNonNull(player),Objects.requireNonNull(next));
        if(previous!=null && previous!=Presence.EXITED)outstanding--;
        if(next!=Presence.EXITED)outstanding++;
    }
    public boolean hasOutstanding(){return outstanding!=0;}

    public VisitLedger() {}
    public VisitLedger(Map<UUID, Presence> saved) {
        this(saved,saved.values().stream().anyMatch(p->p!=Presence.ENTERING));
    }
    public VisitLedger(Map<UUID, Presence> saved, boolean hasArrived) {
        saved.forEach(this::update);
        this.hasArrived=hasArrived;
    }
    public Map<UUID, Presence> snapshot() { return Map.copyOf(participants); }
    public Presence presence(UUID player){return participants.get(player);}
    public boolean hasParticipant(UUID player) { return participants.containsKey(player); }
    public boolean enteredBefore() { return hasArrived; }
    public void entryIntent(UUID player) { update(player,Presence.ENTERING); }
    public void entered(UUID player) { update(player,Presence.ACTIVE);hasArrived=true; }
    public void disconnected(UUID player) {
        if (participants.get(player) == Presence.ACTIVE || participants.get(player)==Presence.ENTERING) update(player,Presence.DISCONNECTED);
    }
    public void died(UUID player) {
        if (participants.containsKey(player) && participants.get(player) != Presence.EXITED)
            update(player,Presence.AWAITING_RESPAWN);
    }
    /** Caller must establish that this living player is outside the tracked destination. */
    public void confirmedSafeExit(UUID player) {
        if (!participants.containsKey(player)) throw new IllegalArgumentException("Player did not enter this portal");
        update(player,Presence.EXITED);
    }
    public boolean allSafelyExited() {
        return enteredBefore() && !participants.isEmpty() && !hasOutstanding();
    }
}
