package dev.expedition.bridge.domain;

import java.util.*;

/** External batch four. Counts are per physical container, including both halves of double chests. */
public enum FleetSite {
    LOOKOUT("lookout",BicPilot.LOOKOUT.target,List.of(0,1,2,3,4),
            Map.of("minecraft:chests/basic_chest",4,"minecraft:chests/chest_level_1",1)),
    CORSAIR("corsair","illager_corsair",13,8,4,3,0),
    GALLEY("galley","illager_galley",8,4,5,2,0),
    PIRATE("pirate","undead_pirate_ship",22,14,8,4,2);

    public static final DungeonSpec.Environment SEA=new DungeonSpec.Environment(64,8,6,24,IslandPlan.Surface.WATER,12,true);
    public final String gate,target,id;
    public final Map<String,Integer> roots;
    private final List<Integer> crew;
    FleetSite(String gate,String target,List<Integer> crew,Map<String,Integer> roots){
        this.gate="site_"+gate;
        this.target=target;
        this.id="expedition_bridge:external_v4/"+target.substring(target.indexOf(':')+1);
        this.crew=crew;
        this.roots=roots;
    }
    FleetSite(String gate,String name,int natives,int barrels,int supply,int treasure,int enchants){
        this(gate,"dungeons_arise:"+name,List.of(0,1,3,natives>13?9:6,natives),
                roots(name,barrels,supply,treasure,enchants));
    }
    private static Map<String,Integer> roots(String name,int barrels,int supply,int treasure,int enchants){
        String prefix="dungeons_arise:chests/"+name+"/"+name+"_";
        var map=new TreeMap<String,Integer>();
        map.put(prefix+"barrels",barrels);
        map.put(prefix+"supply",supply);
        map.put(prefix+"treasure",treasure);
        if(enchants>0)map.put(prefix+"enchants",enchants);
        return Map.copyOf(map);
    }
    public static FleetSite find(String target){
        for(var site:values())if(site.target.equals(target))return site;
        return null;
    }
    public static FleetSite selected(DungeonSpec spec){
        var site=find(spec.target());
        return site!=null && site.id.equals(spec.id()) && site.provider()==spec.provider()?site:null;
    }
    public DungeonSpec.Provider provider(){return this==LOOKOUT?DungeonSpec.Provider.BIC:DungeonSpec.Provider.WDA;}
    public DungeonSpec.Environment environment(){return this==LOOKOUT?BicPilot.ENVIRONMENT:SEA;}
    public int exits(){return this==LOOKOUT?1:2;}
    public int count(){return roots.values().stream().mapToInt(Integer::intValue).sum();}
    // Discount ordinary dismantling relative to items handed out in a chest. No block drops are rewritten.
    public int salvage36(){
        return switch(this){
            case LOOKOUT -> 72; // bell
            case CORSAIR -> 6*36+7*9+11*18; // coal, hay and empty dispensers
            case GALLEY -> 0;
            case PIRATE -> 8*36+6*18+15*9; // coal, bookshelves and cosmetic heads
        };
    }
    public int stock36(){return (this==LOOKOUT?528:0)+salvage36();}
    public int natives(int tier){return crew.get(tier-1);}
    public int cost(){return this==LOOKOUT?3:2;}
    public static boolean secondary(String id){
        return switch(id){
            case "born_in_chaos_v1:decrepit_skeleton","born_in_chaos_v1:swarmer",
                 "born_in_chaos_v1:corpse_fly","born_in_chaos_v1:maggot","born_in_chaos_v1:bloody_gadfly" -> true;
            default -> false;
        };
    }
    /** Includes both low-health and infestation branches in one live population. Never removes saved mobs. */
    public static boolean secondaryAllowed(int tier,String id,int same,int total){
        if(!secondary(id))return true;
        if(tier<4||tier>5||total>=(tier==4?5:8))return false;
        return same<switch(id){
            case "born_in_chaos_v1:swarmer","born_in_chaos_v1:decrepit_skeleton" -> tier-3;
            case "born_in_chaos_v1:bloody_gadfly" -> 1;
            default -> tier-1;
        };
    }
    public int opening(int tier){
        return natives(tier)*cost()+switch(tier){case 2->1;case 3->3;case 4->6;case 5->10;default->throw new IllegalArgumentException();};
    }
    /** Native rules, light and event vetoes still apply. A cap never grants a spawn. */
    public int cap(int tier,String type){
        if(tier<1||tier>5)throw new IllegalArgumentException("Invalid site tier");
        if(tier==1)return 0;
        if(this==LOOKOUT)return switch(type){
            case "minecraft:spider" -> tier-1;
            case "born_in_chaos_v1:restless_spirit" -> tier<3?0:tier-1;
            case "minecraft:vex" -> Math.max(0,tier-3);
            default -> 0;
        };
        if(this==PIRATE)return switch(type){
            case "minecraft:dolphin" -> Math.max(0,tier-3);
            case "minecraft:skeleton" -> tier<3?0:natives(tier)+tier-2;
            default -> 0;
        };
        return type.equals("minecraft:vindicator")?Math.max(0,tier-2):0;
    }
}
