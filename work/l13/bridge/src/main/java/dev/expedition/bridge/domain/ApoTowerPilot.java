package dev.expedition.bridge.domain;

import java.util.Set;

/** These doors compare tower variants in the isolated world. Their tier does not set a reward tier. */
public enum ApoTowerPilot {
    SPRUCE("spruce"), LEAF("leaf"), MAIN("main"), SAND("sand");

    public static final DungeonSpec.Environment ENVIRONMENT =
            new DungeonSpec.Environment(64,8,6,8,IslandPlan.Surface.GRASS);
    public final String gate, id, target;

    ApoTowerPilot(String variant) {
        gate="apo_"+variant+"_iv";
        id="expedition_bridge:acceptance/"+gate;
        target="apotheosis:tower_"+variant;
    }

    public static ApoTowerPilot forTarget(String target) {
        for(var pilot:values())if(pilot.target.equals(target))return pilot;
        return null;
    }

    public DungeonSpec spec() {
        return new DungeonSpec(id,DungeonSpec.Provider.APOTHEOSIS,target,Set.of(4),1,ENVIRONMENT,1);
    }
}
