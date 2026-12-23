package dev.expedition.bridge.domain;

import java.util.*;
import static dev.expedition.bridge.domain.BuildingBudget.*;

/** One mine per selection. The whole rail network, its ore and one supply cart share one account. */
public final class MiningSite {
    private MiningSite(){}
    public static final String TARGET="dungeons_arise:mining_system", ID="expedition_bridge:external_v7/mining_system";
    public static final DungeonSpec.Environment ENV=new DungeonSpec.Environment(64,10,6,12,
            IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM);
    private static final String ROOT="dungeons_arise:chests/mining_system/mining_system_";
    public static final String BARREL=ROOT+"barrels", TREASURE=ROOT+"treasure";
    public static boolean target(String target){return TARGET.equals(target);}
    public static boolean selected(DungeonSpec spec){return target(spec.target())&&ID.equals(spec.id());}
    public static boolean table(String table){return BARREL.equals(table)||TREASURE.equals(table);}
    public static DungeonSpec spec(){
        return new DungeonSpec(ID,DungeonSpec.Provider.WDA,TARGET,Set.of(1,2,3,4,5),1,ENV,3,
                List.of(171,285,456,627,855),Map.of());
    }
    public static int cap(int tier,String id){
        return "minecraft:skeleton".equals(id)&&tier>=1&&tier<=5?new int[]{0,3,5,8,12}[tier-1]:0;
    }
    // Quantity and cost are fixed at construction, independent of the first opener or cart position.
    public record Supplies(int iron,int coal,int rails,int powered,int torches,int bread){
        public int cost36(){return UNIT*(23+9*iron+2*coal+rails+6*powered+bread)+torches*(UNIT/2);}
    }
    public static Supplies supplies(int tier,int iron,int coal){
        if(tier<1||tier>5||iron<0||coal<0)throw new IllegalArgumentException("Invalid mine stock");
        return new Supplies(Math.min(iron,new int[]{0,2,4,8,12}[tier-1]),Math.min(coal,2*tier),
                2+2*tier,tier-1,4+2*tier,2+tier);
    }
    /** Spread the limited retained ore across the whole native assembly. */
    public static boolean retain(int i,int total,int keep){
        if(i<0||i>=total||keep<0||keep>total)throw new IllegalArgumentException("Invalid mine allocation");
        return ((long)(i+1)*keep+total/2)/total!=((long)i*keep+total/2)/total;
    }
    public static Offer price(int tier,String id,String rarity,Offer base){
        if(base==Offer.BLOCK||restricted(tier,id,true)||tier<3&&(id.startsWith("minecraft:diamond")
                ||id.equals("minecraft:enchanted_golden_apple")))return Offer.BLOCK;
        var offer=ExternalLoot.fleet(tier,id,rarity,base);
        if(offer==Offer.BLOCK)return offer;
        int cost=switch(id){
            case "minecraft:gold_ore" -> 14*UNIT;
            case "minecraft:iron_ore" -> 9*UNIT;
            case "minecraft:powered_rail" -> 6*UNIT;
            case "minecraft:detector_rail","minecraft:activator_rail" -> 5*UNIT;
            case "minecraft:rail" -> UNIT;
            case "minecraft:torch","minecraft:glow_berries","minecraft:melon_seeds",
                    "minecraft:pumpkin_seeds","minecraft:beetroot_seeds" -> UNIT/2;
            case "minecraft:name_tag","minecraft:golden_apple" -> 6*UNIT;
            case "minecraft:slime_ball","minecraft:stone_pickaxe","minecraft:book" -> UNIT;
            default -> id.startsWith("minecraft:music_disc_")?5*UNIT:FoundryBudget.floor(id);
        };
        return cost<=offer.price()?offer:new Offer(offer==Offer.PASS?Group.BULK:offer.group(),cost,
                offer.loose(),offer.salvage(),offer.book());
    }
}
