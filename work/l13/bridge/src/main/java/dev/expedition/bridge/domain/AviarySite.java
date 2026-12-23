package dev.expedition.bridge.domain;

import java.util.*;
import static dev.expedition.bridge.domain.BuildingBudget.*;

/** One fixed native graph. Quotas are tied to signed sites before any box is opened. */
public final class AviarySite {
    private AviarySite(){}
    public static final String TARGET="dungeons_arise:aviary", ID="expedition_bridge:external_v8/aviary";
    public static final DungeonSpec.Environment ENV=new DungeonSpec.Environment(50,6,4,8,
            IslandPlan.Surface.VOID,0,false,DungeonSpec.EntryMode.START_DECK);
    private static final String ROOT="dungeons_arise:chests/aviary/aviary_";
    public static final String BARREL=ROOT+"barrels", NORMAL=ROOT+"normal", TREASURE=ROOT+"treasure";
    public static final Map<String,Integer> TABLES=Map.of(BARREL,20,NORMAL,12,TREASURE,5);
    public static boolean table(String table){return table!=null&&TABLES.containsKey(table);}
    public static boolean target(String target){return TARGET.equals(target);}
    public static boolean selected(DungeonSpec spec){return target(spec.target())&&ID.equals(spec.id());}
    public static DungeonSpec spec(){
        return new DungeonSpec(ID,DungeonSpec.Provider.WDA,TARGET,Set.of(1,2,3,4,5),1,ENV,4,
                List.of(684,1140,1824,2508,3420),Map.of());
    }
    // Original variants include a skeleton carrying a guardian. Count the passenger separately.
    public static int cap(int tier,String id){
        if(tier<1||tier>5)return 0;
        return switch(id){
            case "minecraft:skeleton" -> new int[]{0,1,3,5,7}[tier-1];
            case "minecraft:guardian" -> new int[]{0,0,1,1,2}[tier-1];
            case "minecraft:creeper" -> new int[]{0,0,0,1,2}[tier-1];
            case "minecraft:phantom" -> new int[]{0,0,0,1,2}[tier-1];
            default -> 0;
        };
    }
    public static int shelves(int tier){
        if(tier<1||tier>5)throw new IllegalArgumentException("Invalid aviary tier");
        return 2*(tier-1);
    }
    // 13 crystal bases, dragon head, enchanting table, brewer, 7 vision and 8 healing trap charges.
    public static int stock36(int tier){return UNIT*(13+8+10+4+7+8*2+3*shelves(tier));}
    public static Map<UUID,FoundryBudget.Quota> shares(int tier,List<FoundryBudget.Chest> boxes){
        var result=new HashMap<UUID,FoundryBudget.Quota>();
        var counts=new HashMap<String,Integer>();
        for(var c:boxes)counts.merge(c.table(),1,Integer::sum);
        if(!TABLES.equals(counts)||tier<1||tier>5)throw new IllegalArgumentException("Aviary table mix changed");
        for(var key:TABLES.keySet()){
            var group=boxes.stream().filter(c->c.table().equals(key))
                    .sorted(Comparator.comparingLong(FoundryBudget.Chest::seed).thenComparing(FoundryBudget.Chest::ticket)).toList();
            int diamonds=tier<3?0:key.equals(TREASURE)?new int[]{2,4,5}[tier-3]:
                    key.equals(NORMAL)?tier-2:tier==5?1:0;
            for(int i=0;i<group.size();i++){
                int fragments=key.equals(TREASURE)&&tier>=3&&i<Math.min(2,tier-2)?(tier==5&&i==0?4:1):0;
                if(result.put(group.get(i).ticket(),new FoundryBudget.Quota(fragments,i<diamonds?1:0))!=null)
                    throw new IllegalArgumentException("Duplicate aviary ticket");
            }
        }
        return Map.copyOf(result);
    }
    public static Offer price(int tier,String id,String rarity,Offer base){
        if(base==Offer.BLOCK||tier<3&&id.startsWith("minecraft:diamond")
                ||tier<4&&Set.of("minecraft:totem_of_undying","minecraft:wither_skeleton_skull").contains(id))
            return Offer.BLOCK;
        var offer=FoundrySite.price(tier,id,rarity,base);
        if(offer==Offer.BLOCK)return offer;
        int floor=switch(id){
            case "minecraft:totem_of_undying" -> 28*UNIT;
            case "minecraft:wither_skeleton_skull" -> 18*UNIT;
            case "minecraft:splash_potion","minecraft:potion","minecraft:glistering_melon_slice" -> 2*UNIT;
            case "minecraft:golden_carrot","minecraft:pumpkin_pie","minecraft:book" -> UNIT;
            case "minecraft:paper" -> UNIT/4;
            case "minecraft:brewing_stand" -> 4*UNIT;
            case "minecraft:flint_and_steel" -> 81;
            case "minecraft:crossbow" -> 6*UNIT;
            default -> 0;
        };
        if(offer.price()>=floor)return offer;
        return new Offer(offer==Offer.PASS?Group.BULK:offer.group(),floor,offer.loose(),offer.salvage(),offer.book());
    }
}
