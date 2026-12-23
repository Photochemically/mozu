package dev.expedition.bridge.domain;

import java.util.*;
import static dev.expedition.bridge.domain.BuildingBudget.*;

/** Versioned policies for the untouched giant keep, distinct from the old perimeter probe. */
public final class KayraSite {
    private KayraSite(){}
    public static final String TARGET="dungeons_arise:keep_kayra", ID="expedition_bridge:external_v10/keep_kayra";
    public static final String ROOT="dungeons_arise:chests/keep_kayra/keep_kayra_";
    public static final Map<String,Integer> TABLES=Map.of(
            ROOT+"normal",24,ROOT+"treasure",12,ROOT+"garden_normal",7,
            ROOT+"garden_treasure",10,ROOT+"library_normal",19,ROOT+"library_treasure",12);
    public static final DungeonSpec.Environment ENV=new DungeonSpec.Environment(65,8,6,32,
            IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM);
    public static boolean target(String name){return TARGET.equals(name);}
    public static boolean selected(DungeonSpec spec){return spec!=null&&target(spec.target())&&ID.equals(spec.id());}
    public static DungeonSpec spec(){
        return new DungeonSpec(ID,DungeonSpec.Provider.WDA,TARGET,Set.of(1,2,3,4,5),1,ENV,4,
                List.of(3420,5700,9120,12540,17100),Map.of());
    }
    public static void height(int actual){
        if(actual<512)throw new IllegalArgumentException("The complete keep needs a 512-high exploration pocket");
    }
    public static int cageLimit(int tier,String mob){
        if(tier<1||tier>5)return 0;
        return switch(mob){
            case "minecraft:skeleton" -> new int[]{0,0,12,18,24}[tier-1];
            case "minecraft:wither_skeleton" -> new int[]{0,0,0,4,7}[tier-1];
            case "minecraft:slime","minecraft:creeper" -> new int[]{0,0,0,2,3}[tier-1];
            default -> 0;
        };
    }
    public static int potionLimit(int tier,boolean barrel){
        if(tier<1||tier>5)throw new IllegalArgumentException("Invalid keep tier");
        return barrel?tier:Math.max(1,tier-1);
    }
    public static int potions(int tier){return 9*potionLimit(tier,true)+8*potionLimit(tier,false);}
    public static int keep(String name,int tier){
        return switch(name){
            case "bookshelf" -> new int[]{0,2,4,8,12}[tier-1];
            case "magma_block" -> 4*(tier-1);
            case "coal_block" -> new int[]{0,0,1,1,2}[tier-1];
            case "gold_block","raw_iron_block" -> Math.max(0,tier-3);
            default -> 0;
        };
    }
    public static int stock36(int tier){
        // Eight hoppers, nine dispensers, the retained trap payload, then the salvageable blocks.
        return UNIT*(8*5+9*2+potions(tier)*2+3*keep("bookshelf",tier)+keep("magma_block",tier)/2
                +18*keep("coal_block",tier)+27*keep("gold_block",tier)+9*keep("raw_iron_block",tier));
    }
    public static int allowance36(int tier){return UNIT*new int[]{54,38,20,10,0}[tier-1];}
    public static int take(FoundryBudget.Balance balance,String id,int count){
        if(id.startsWith("minecraft:diamond_")&&!id.equals("minecraft:diamond_block"))id="minecraft:diamond";
        if(id.equals("minecraft:netherite_leggings"))id="minecraft:netherite_ingot";
        return SkySite.take(balance,id,count);
    }
    public static Offer price(int tier,String id,String rarity,Offer base){
        var offer=AviarySite.price(tier,id,rarity,base);
        if(offer==Offer.BLOCK)return offer;
        int floor=switch(id){
            case "minecraft:netherite_leggings","minecraft:netherite_helmet","minecraft:netherite_boots" -> 60*UNIT;
            case "minecraft:diamond_sword","minecraft:diamond_helmet","minecraft:diamond_chestplate",
                    "minecraft:diamond_leggings","minecraft:diamond_boots" -> 12*UNIT;
            case "minecraft:glow_lichen","minecraft:azalea_leaves","minecraft:blue_orchid",
                    "minecraft:paper","minecraft:feather","minecraft:glass_bottle" -> UNIT/2;
            case "minecraft:map","minecraft:soul_lantern","minecraft:slime_ball" -> 2*UNIT;
            case "minecraft:blaze_powder","minecraft:ender_pearl" -> 3*UNIT;
            default -> 0;
        };
        return offer.price()>=floor?offer:new Offer(offer==Offer.PASS?Group.BULK:offer.group(),floor,
                offer.loose(),offer.salvage(),offer.book());
    }

    /** Reserve diamond slots per wing and table. Two distinct treasure wings may pay for netherite. */
    public static Map<UUID,FoundryBudget.Quota> shares(int tier,List<FoundryBudget.Chest> boxes){
        var mix=new HashMap<String,Integer>();
        boxes.forEach(b->mix.merge(b.table(),1,Integer::sum));
        if(tier<1||tier>5||!TABLES.equals(mix))throw new IllegalArgumentException("Incomplete keep tables");
        var grants=new HashMap<UUID,FoundryBudget.Quota>();
        var order=Comparator.comparingLong(FoundryBudget.Chest::seed).thenComparing(FoundryBudget.Chest::ticket);
        var winners=TABLES.keySet().stream().filter(s->s.endsWith("_treasure"))
                .map(s->boxes.stream().filter(b->s.equals(b.table())).min(order).orElseThrow())
                .sorted(order).limit(tier==5?2:0).map(FoundryBudget.Chest::ticket).toList();
        for(var table:TABLES.keySet()){
            var sorted=boxes.stream().filter(b->table.equals(b.table())).sorted(order).toList();
            int stones=table.endsWith("_treasure")?Math.max(0,tier-2):Math.max(0,tier-3);
            for(var b:sorted){
                if(grants.put(b.ticket(),new FoundryBudget.Quota(winners.contains(b.ticket())?4:0,stones-->0?1:0))!=null)
                    throw new IllegalArgumentException("Repeated keep site");
            }
        }
        return Map.copyOf(grants);
    }
}
