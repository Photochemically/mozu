package dev.expedition.bridge.domain;

import java.util.*;

/** The room, shaft and three exits are one immutable choice. No synthetic surface entrance. */
public final class FoundrySite {
    private FoundrySite(){}
    public static final String ID="expedition_bridge:external_v6/foundry";
    public static final DungeonSpec.Environment ENV=new DungeonSpec.Environment(64,10,6,12,
            IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM);
    public static final int COVER=8;
    public static boolean target(String target){return FoundryBudget.START.equals(target);}
    public static boolean selected(DungeonSpec spec){return ID.equals(spec.id()) && target(spec.target());}
    public static DungeonSpec spec(){
        // V6 has three X maps. 342 is divisible by 19 and 3.
        return new DungeonSpec(ID,DungeonSpec.Provider.WDA,FoundryBudget.START,Set.of(1,2,3,4,5),1,ENV,3,
                List.of(342,570,912,1254,1710),Map.of());
    }
    public static int roof(BlockBounds b){return Math.addExact(b.maxY(),1+COVER);}
    public static int cap(int tier,String entity){
        int full=switch(entity){
            case "minecraft:blaze","minecraft:wither_skeleton" -> 3;
            case "minecraft:magma_cube" -> 2;
            case "minecraft:piglin_brute","minecraft:hoglin","minecraft:phantom" -> 4;
            default -> 6;
        };
        return tier<full?0:tier-full+1;
    }
    public static FoundryBudget.Stock keep(int tier,FoundryBudget.Stock stock){
        if(tier<1||tier>5)throw new IllegalArgumentException("Invalid foundry tier");
        return new FoundryBudget.Stock(Math.min(stock.debris(),new int[]{0,0,1,2,4}[tier-1]),
                Math.min(stock.goldBlocks(),Math.max(0,tier-2)),Math.min(stock.goldOre(),2*(tier-1)));
    }
    public static FoundryBudget.Quota allowance(int tier,FoundryBudget.Quota share){
        return new FoundryBudget.Quota(tier<3?0:Math.min(share.fragments(),tier==5?4:tier-2),
                tier<3?0:Math.min(share.diamonds(),tier==5?6:tier-1));
    }
    public static BuildingBudget.Offer price(int tier,String id,String rarity,BuildingBudget.Offer base){
        if(tier<3 && Set.of("minecraft:ancient_debris","minecraft:netherite_scrap","minecraft:diamond",
                "minecraft:diamond_block","minecraft:gold_block").contains(id)
                || tier<5 && (id.startsWith("minecraft:netherite_")&&!id.equals("minecraft:netherite_scrap")
                    || id.equals("minecraft:enchanted_golden_apple")))return BuildingBudget.Offer.BLOCK;
        if(BuildingBudget.restricted(tier,id,true))return BuildingBudget.Offer.BLOCK;
        var offer=ExternalLoot.adjust(tier,id,rarity,base);
        if(offer==BuildingBudget.Offer.BLOCK)return offer;
        int floor=FoundryBudget.floor(id);
        if(floor<=offer.price())return offer;
        var group=offer==BuildingBudget.Offer.PASS?BuildingBudget.Group.BULK:offer.group();
        return new BuildingBudget.Offer(group,floor,offer.loose(),offer.salvage(),offer.book());
    }
}
