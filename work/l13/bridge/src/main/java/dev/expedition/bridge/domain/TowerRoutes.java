package dev.expedition.bridge.domain;

import java.util.*;

/** Each family has one existing pocket identity. Biome aliases are *sources*, never extra draw tickets. */
public enum TowerRoutes {
    DARK(BicPilot.DARK_TOWER,"born_in_chaos_v1:dark_tower_forest","born_in_chaos_v1:dark_tower_taiga"),
    LOOKOUT(BicPilot.LOOKOUT,"born_in_chaos_v1:observation_tower_forest"),
    CARAVAN(BicPilot.CARAVAN,"born_in_chaos_v1:clown_caravan_savanna","born_in_chaos_v1:clown_caravan_taiga"),
    HOUNDS(BicPilot.HOUNDS),
    PUMPKIN(BicPilot.PUMPKIN),
    FIREWELL(BicPilot.FIREWELL),
    SPRUCE(ApoTowerPilot.SPRUCE),
    LEAF(ApoTowerPilot.LEAF),
    MAIN(ApoTowerPilot.MAIN),
    SAND(ApoTowerPilot.SAND);

    public final String gate;
    public final DungeonSpec destination;
    public final List<String> sources;
    private static final Map<String,TowerRoutes> BY_ID;

    TowerRoutes(BicPilot pilot,String... aliases) {
        gate=pilot.gate;
        destination=pilot.spec();
        var ids=new ArrayList<String>();
        ids.add(pilot.target);
        ids.addAll(List.of(aliases));
        sources=List.copyOf(ids);
    }

    TowerRoutes(ApoTowerPilot pilot) {
        gate=pilot.gate;
        destination=pilot.spec();
        sources=List.of(pilot.target);
    }

    static {
        var lookup=new HashMap<String,TowerRoutes>();
        for(var route:values())for(var source:route.sources)
            if(lookup.put(source,route)!=null)throw new IllegalStateException("Ambiguous tower source "+source);
        BY_ID=Map.copyOf(lookup);
    }

    public static TowerRoutes find(String dimension,String structure) {
        if(!SourceDimensions.OVERWORLD.equals(dimension) || structure==null)return null;
        return BY_ID.get(structure);
    }
}
