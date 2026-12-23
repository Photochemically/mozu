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
    public static boolean supports(String target){return KayraSite.target(target)||SkySite.find(target)!=null||AviarySite.target(target)||MiningSite.target(target)||FoundrySite.target(target)||DarkSite.target(target)||FleetSite.find(target)!=null||caravan(target)||well(target)||ApoTowerPilot.forTarget(target)!=null;}
    static JsonObject table(String root){
        if(root!=null&&KayraSite.TABLES.containsKey(root)||SkySite.table(root)||AviarySite.table(root)||MiningSite.table(root)||FoundryBudget.limit(root)>0){
            var rates=RATES.deepCopy();
            rates.addProperty("priority",root.endsWith("_treasure")||root.endsWith("_theater"));
            return rates;
        }
        if(root!=null&&DarkSite.ROOTS.containsKey(root)){
            var rates=RATES.deepCopy();
            rates.addProperty("priority",root.endsWith("_2")||root.endsWith("_3"));
            return rates;
        }
        for(var site:FleetSite.values())if(site.roots.containsKey(root))return RATES;
        return CAMP.equals(root)||TOWER.equals(root)||WELL.equals(root)?RATES:null;
    }
    static boolean eligible(String target,String root){
        if(KayraSite.target(target))return root!=null&&KayraSite.TABLES.containsKey(root);
        var ship=SkySite.find(target);
        if(ship!=null)return root!=null&&ship.tables.containsKey(root);
        if(AviarySite.target(target))return AviarySite.table(root);
        if(MiningSite.target(target))return MiningSite.table(root);
        if(FoundrySite.target(target))return FoundryBudget.limit(root)>0;
        if(DarkSite.target(target))return root!=null&&DarkSite.ROOTS.containsKey(root);
        var fleet=FleetSite.find(target);
        if(fleet!=null)return fleet.roots.containsKey(root);
        return well(target)?WELL.equals(root):caravan(target)?CAMP.equals(root):
            ApoTowerPilot.forTarget(target)!=null && TOWER.equals(root);}

    private static Offer value(int points){return new Offer(Group.BULK,points*UNIT,0,0,false);}
    // Only new claims get the additional food, nautical supplies and ornament prices.
    public static Offer fleet(int tier,String id,String rarity,Offer base){
        var offer=adjust(tier,id,rarity,base);
        if(offer!=Offer.PASS || !id.startsWith("minecraft:"))return offer;
        int cost=switch(id.substring(10)){
            case "spruce_wood" -> 96;
            case "skeleton_skull" -> 288;
            case "milk_bucket","water_bucket" -> 216;
            case "barrel","leather_horse_armor" -> 108;
            case "flint_and_steel" -> 81;
            case "pufferfish","honey_bottle","mushroom_stew","cooked_cod","cooked_salmon","bread",
                 "baked_potato","honeycomb" -> 36;
            case "cod","salmon","tropical_fish","porkchop","beef","mutton","apple","potato" -> 18;
            case "red_mushroom","brown_mushroom","flint","arrow","wheat" -> 9;
            case "poisonous_potato","wheat_seeds","stone" -> 3;
            default -> 0;
        };
        return cost>0?new Offer(Group.BULK,cost,0,0,false):offer;
    }
    public static Offer dark(int tier,String id,String rarity,Offer base){
        if(base==Offer.BLOCK)return base;
        var quote=switch(id){
            case "born_in_chaos_v1:nightmare_claw","born_in_chaos_v1:dark_rod" ->
                    tier<3?Offer.BLOCK:new Offer(Group.GROWTH,10*UNIT,0,0,false);
            case "born_in_chaos_v1:death_totem","born_in_chaos_v1:nightmare_scythe","born_in_chaos_v1:great_reaper_axe",
                 "born_in_chaos_v1:dark_ritual_dagger","born_in_chaos_v1:skullbreaker_hammer" ->
                    tier<5?Offer.BLOCK:new Offer(Group.APEX,32*UNIT,0,0,false);
            case "minecraft:enchanted_golden_apple" -> tier<4?Offer.BLOCK:new Offer(Group.APEX,24*UNIT,0,0,false);
            case "minecraft:music_disc_11" -> value(5);
            case "minecraft:golden_horse_armor","minecraft:iron_horse_armor" -> value(6);
            case "minecraft:rotten_flesh" -> new Offer(Group.BULK,3,0,0,false);
            default -> fleet(tier,id,null,base);
        };
        if(quote==Offer.BLOCK)return quote;
        if(base.price()>quote.price())quote=base;
        return rarity==null?quote:adjust(tier,id,rarity,quote);
    }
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
