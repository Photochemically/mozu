package dev.expedition.bridge.domain;

import java.util.*;

/** One durable ticket per two distinct first-wave defeats, never per player. */
public final class ReinforcementLedger {
    private final Set<UUID> defeated=new LinkedHashSet<>();
    private int joined,spent;
    public Set<UUID> defeated(){return Set.copyOf(defeated);}
    public int claimed(){return defeated.size()/2;}
    public int joined(){return joined;}
    public int spent(){return spent;}

    /** -1 ignored, 0 recorded, positive wave number consumed before any spawn callback. */
    public int defeat(UUID entity,int tier,int waves) {
        if(waves<1 || waves>EncounterScale.maxWaves(tier) || claimed()>=waves
                || !defeated.add(Objects.requireNonNull(entity)))return -1;
        return defeated.size()%2==0?claimed():0;
    }
    public void admitted(int cost) {
        if(cost<1||cost>2||joined>=claimed()*2||spent+cost>claimed()*EncounterScale.WAVE_COST)
            throw new IllegalStateException("Reinforcement exceeds claimed reserve");
        joined++;
        spent+=cost;
    }
    public void restore(Collection<UUID> ids,int joined,int spent,int waves) {
        if(!defeated.isEmpty() || waves<0 || waves>2 || ids.size()>2*waves || new HashSet<>(ids).size()!=ids.size()
                || joined<0 || joined>ids.size()/2*2 || spent<joined || spent>joined*2
                || spent>ids.size()/2*EncounterScale.WAVE_COST)
            throw new IllegalArgumentException("Invalid reinforcement history");
        defeated.addAll(ids);
        this.joined=joined;
        this.spent=spent;
    }
}
