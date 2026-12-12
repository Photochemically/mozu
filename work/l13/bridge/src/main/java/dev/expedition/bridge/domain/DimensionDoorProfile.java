package dev.expedition.bridge.domain;

import java.util.List;

/**
 * Approved type distribution for an otherwise valid entrance site. The profile
 * describes the first slot explicitly so an exclusive door can never be
 * mistaken for a tier-I cherry door. All profiles use exactly seven saved slots.
 */
public enum DimensionDoorProfile {
    OVERWORLD("minecraft:overworld", Door.CHERRY, List.of(150,300,300,150,50,25,25)),
    NETHER("minecraft:the_nether", Door.EMBER, List.of(150,150,300,250,100,25,25)),
    END("minecraft:the_end", Door.ECHO, List.of(150,50,250,350,150,25,25));

    public enum Door { CHERRY, OAK, DARK_OAK, WARPED, CRIMSON, GOLD, UNSTABLE, EMBER, ECHO }

    public final String dimension;
    private final Door first;
    private final List<Door> slots;
    private final List<Integer> weights;

    DimensionDoorProfile(String dimension, Door first, List<Integer> weights) {
        this.dimension = dimension;
        this.first = first;
        this.slots = List.of(first, Door.OAK, Door.DARK_OAK, Door.WARPED, Door.CRIMSON, Door.GOLD, Door.UNSTABLE);
        this.weights = weights;
    }

    public static DimensionDoorProfile forSource(String dimension) {
        for (var profile : values()) if (profile.dimension.equals(dimension)) return profile;
        throw new IllegalArgumentException("No entrance profile for " + dimension);
    }

    /** The door occupying weight slot zero; exclusive doors are not interchangeable with tier-I cherry doors. */
    public Door first() { return first; }

    public List<Integer> weights() { return weights; }

    /** Default profile sampling. Preserves the stored overworld policy and its sampling intervals. */
    public Door choose(long sample) { return slots.get(slot(weights, sample)); }

    static int slot(List<Integer> weights, long sample) {
        if (sample < 0) throw new IllegalArgumentException("Negative weight sample");
        for (int i = 0; i < weights.size(); i++) {
            sample -= weights.get(i);
            if (sample < 0) return i;
        }
        throw new IllegalArgumentException("Sample outside weights");
    }
}
