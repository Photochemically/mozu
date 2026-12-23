package dev.expedition.bridge.domain;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.*;
import static dev.expedition.bridge.domain.BuildingBudget.*;

/** Costs scoped to signed external candidates. Nothing here changes a historic WDA quote. */
public final class ExternalLoot {
    private ExternalLoot(){}
    public static final String CAMP="minecraft:chests/shater", TOWER="apotheosis:chests/tome_tower";
    private static final JsonObject RATES=JsonParser.parseString(
            "{\"priority\":false,\"hit\":{\"gear\":1,\"artifact\":1,\"growth\":1,\"apex\":1}}").getAsJsonObject();

    public static boolean caravan(String target){return BicPilot.CARAVAN.target.equals(target);}
    public static final String WELL="minecraft:chests/firewell_d";
    public static boolean well(String target){return BicPilot.FIREWELL.target.equals(target);}
    public static boolean supports(String target){return caravan(target)||well(target)||ApoTowerPilot.forTarget(target)!=null;}
    static JsonObject table(String root){return CAMP.equals(root)||TOWER.equals(root)||WELL.equals(root)?RATES:null;}
    static boolean eligible(String target,String root){return well(target)?WELL.equals(root):caravan(target)?CAMP.equals(root):
            ApoTowerPilot.forTarget(target)!=null && TOWER.equals(root);}

    private static Offer value(int points){return new Offer(Group.BULK,points*UNIT,0,0,false);}
    public static Offer adjust(int tier,String id,String rarity,Offer base) {
        if(base==Offer.BLOCK)return base;
        if(rarity!=null) {
            int rank=List.of("apotheosis:common","apotheosis:uncommon","apotheosis:rare",
                    "apotheosis:epic","apotheosis:mythic","apotheosis:ancient").indexOf(rarity);
            if(rank<0 || rank>new int[]{-1,0,2,3,4}[tier-1])return Offer.BLOCK;
            // GLM and native affix equipment may lack a WDA base row. Never treat those as free.
            int cost=Math.max(base.price(),UNIT*(6+rank*5));
            return new Offer(base.group()==Group.APEX||base.group()==Group.GROWTH?base.group():Group.GEAR,
                    cost,base.loose(),base.salvage(),base.book());
        }
        if(id.startsWith("born_in_chaos_v1:"))return switch(id.substring(id.indexOf(':')+1)) {
            case "pileof_dark_metal","seedof_chaos" -> tier<3?Offer.BLOCK:value(10);
            case "smoldering_scorched_log","anluka_doors" -> value(2);
            case "fire_dust","pieceofdarkmetal","fused_bone","shattered_skull","intoxicating_decoction",
                    "stimulating_decoction","monster_skin" -> tier<3?Offer.BLOCK:value(4);
            case "serpumpkinhead_m","killer_rabbit_ears_helmet","intoxicating_dagger" ->
                    tier<3?Offer.BLOCK:new Offer(Group.GEAR,12*UNIT,0,0,false);
            case "transmuting_elixir","dark_upgrade" ->
                    tier<4?Offer.BLOCK:new Offer(Group.APEX,24*UNIT,0,0,false);
            case "monstrous_easter_egg","spiritual_easter_egg","rotten_easter_egg" ->
                    tier<3?Offer.BLOCK:value(6);
            case "smoked_flesh","holiday_candy","cultivated_pumpkin","monster_flesh","mint_candy",
                    "mint_ice_cream","caramel_pepper","gummy_vampire_teeth","chocolate_heart","coffee_candy" -> value(1);
            default -> base;
        };
        if(tier<3&&Set.of("minecraft:blaze_rod","minecraft:blaze_powder","minecraft:nether_wart").contains(id))return Offer.BLOCK;
        if(base!=Offer.PASS)return base;
        return switch(id) {
            case "minecraft:blaze_rod","minecraft:coal_block" -> value(5);
            case "minecraft:bone","minecraft:coal","minecraft:fire_charge","minecraft:magma_block" -> value(1);
            case "minecraft:nether_wart","minecraft:blaze_powder","minecraft:magma_cream","minecraft:experience_bottle",
                    "minecraft:name_tag","minecraft:lead","minecraft:cake" -> value(2);
            case "minecraft:bucket","minecraft:golden_apple" -> value(6);
            case "minecraft:rabbit_hide","minecraft:sweet_berries","minecraft:glow_berries",
                    "minecraft:melon_slice","minecraft:carrot","minecraft:sugar" -> new Offer(Group.BULK,18,0,0,false);
            default -> base;
        };
    }
}
