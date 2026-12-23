package dev.expedition.bridge.domain;

import java.util.*;

/** New dark-tower choices only. The original IV/V test layouts must not be migrated by target alone. */
public final class DarkSite {
    private DarkSite(){}
    public static final String ID="expedition_bridge:external_v5/dark_tower_plain";
    public static final Map<String,Integer> ROOTS=Map.of("minecraft:chests/basic_chest",2,
            "minecraft:chests/chest_level_1",3,"minecraft:chests/chest_level_2",2,"minecraft:chests/chest_level_3",2);
    public static boolean target(String id){return BicPilot.DARK_TOWER.target.equals(id);}
    public static boolean selected(DungeonSpec spec){
        return spec!=null && ID.equals(spec.id()) && target(spec.target()) && spec.provider()==DungeonSpec.Provider.BIC;
    }
    public static boolean selected(PortalRecord p){
        return p!=null && p.selection()!=null && selected(p.selection().content());
    }
    public static int residents(int tier){return List.of(0,2,5,8,11).get(tier-1);}
    public static int cost(int tier){return List.of(0,1,2,3,4).get(tier-1);}
    public static int opening(int tier){return residents(tier)*cost(tier)+List.of(1,3,6,10).get(tier-2);}
    public static int summons(int tier){return tier==5?6:tier==4?3:0;}
    public static int cap(int tier,String id){
        if(tier<2||tier>5)return 0;
        return switch(id){
            case "minecraft:zombie","minecraft:spider" -> tier;
            case "minecraft:cave_spider","minecraft:stray" -> tier<3?0:tier-1;
            case "born_in_chaos_v1:baby_skeleton","born_in_chaos_v1:decrepit_skeleton" -> Math.max(0,tier-3);
            case "minecraft:vex" -> tier==5?1:0;
            default -> 0;
        };
    }
    // Per-barrel cap. Prefer the four original mod materials from tier III.
    public static int slots(int tier){return List.of(1,2,4,27,27).get(tier-1);}
    public static int retained(int tier){return List.of(13,25,45,87,87).get(tier-1);}
    public static int stock36(int tier){
        return 207+retained(tier)*36+(tier>=3?4*(144-36)+2*144:0);
    }
}
