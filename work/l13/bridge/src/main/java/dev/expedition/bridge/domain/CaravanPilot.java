package dev.expedition.bridge.domain;

import java.util.Set;

/** The first external jigsaw is a frozen acceptance fixture only. No ambient catalog selection. */
public final class CaravanPilot {
    public static final String GATE = "bic_caravan_i";
    public static final String ID = "expedition_bridge:acceptance/" + GATE;
    public static final String TARGET = "born_in_chaos_v1:clown_caravan_plains";
    public static final String TEMPLATE = "born_in_chaos_v1:clown_caravan";
    public static final DungeonSpec.Environment ENVIRONMENT =
            new DungeonSpec.Environment(64, 8, 6, 8, IslandPlan.Surface.GRASS);
    private CaravanPilot() {}

    public static DungeonSpec spec() {
        return new DungeonSpec(ID, DungeonSpec.Provider.BIC, TARGET, Set.of(1), 1, ENVIRONMENT, 1);
    }
}
