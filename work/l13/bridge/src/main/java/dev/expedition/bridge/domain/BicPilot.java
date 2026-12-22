package dev.expedition.bridge.domain;

import java.util.Set;

/** Fixed isolated fixtures only. Never inferred from a template name shared by several structures. */
public enum BicPilot {
    CARAVAN("bic_caravan_i",1,"clown_caravan_plains","clown_caravan"),
    FIREWELL("bic_firewell_iv",4,"firewell","firewell"),
    HOUNDS("bic_hounds_iii",3,"mound_of_hounds","mound_of_hounds"),
    LOOKOUT("bic_lookout_iv",4,"observation_tower_plains","lookout_tower"),
    DARK_TOWER("bic_dark_tower_v",5,"dark_tower_plain","dark_tower"),
    PUMPKIN("bic_pumpkin_v",5,"infernal_pumpkin","pumkin_evil");

    public static final DungeonSpec.Environment ENVIRONMENT =
            new DungeonSpec.Environment(64,8,6,8,IslandPlan.Surface.GRASS);
    public final String gate, id, target, template;
    public final int tier;

    BicPilot(String gate,int tier,String structure,String template) {
        this.gate=gate;
        this.tier=tier;
        this.id="expedition_bridge:acceptance/"+gate;
        this.target="born_in_chaos_v1:"+structure;
        this.template="born_in_chaos_v1:"+template;
    }

    public static BicPilot forTarget(String target) {
        for(var pilot:values())if(pilot.target.equals(target))return pilot;
        return null;
    }

    public DungeonSpec spec() {
        return new DungeonSpec(id,DungeonSpec.Provider.BIC,target,Set.of(tier),1,ENVIRONMENT,1);
    }
}
