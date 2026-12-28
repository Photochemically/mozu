package dev.expedition.exchange;

import static dev.expedition.exchange.WorkshopPrices.*;

/** Two-ingot buyback threshold, evaluated in nuggets. No currency for fuel or tools. */
final class MarketLimits {
    private MarketLimits() {}
    static boolean smith(String profession){
        return switch(profession){
            case "minecraft:armorer","minecraft:toolsmith","minecraft:weaponsmith" -> true;
            default -> false;
        };
    }
    static boolean vanilla(String profession){
        return smith(profession) || profession.equals("minecraft:fisherman");
    }
    static boolean industrial(String profession){
        return profession.equals(IE+"engineer") || profession.equals(IE+"machinist") || profession.equals(IE+"electrician");
    }
    static boolean eligible(String job,boolean enabled,boolean pocket){
        return enabled && (industrial(job) || vanilla(job) || pocket && job.startsWith(IE));
    }
    // A shared coke oven makes both items. Limit deep discounts independently without changing base or stock.
    static int supplyFloor(Offer o){
        if(!o.single() || !o.plain() || o.level()<1 || o.level()>5 || !o.result().equals(EM)
                || o.count()!=1 || o.xp()!=2 || o.max()!=16 || o.multiplier()!=0.05f)return 0;
        boolean wood=o.job().equals(IE+"engineer") && o.base()>=4 && o.base()<=6 && switch(o.first()){
            case IE+"treated_wood_horizontal", IE+"treated_wood_vertical", IE+"treated_wood_packaged" -> true;
            default -> false;
        };
        boolean coke=o.job().equals(IE+"machinist") && o.first().equals(IE+"coal_coke")
                && o.base()>=8 && o.base()<=16;
        return wood || coke ? (o.base()+1)/2 : 0;
    }
    static int ingotFloor(Offer o){
        if(!o.single() || !o.plain() || o.level()<2 || o.level()>5 || !o.result().equals(EM) ||
                o.count()!=1 || o.xp()!=10 || o.max()!=12 || o.multiplier()!=0.05f)return 0;
        if(smith(o.job()) && o.first().equals("minecraft:iron_ingot") && o.base()==4)return 2;
        if(o.job().equals(IE+"machinist") && o.first().equals(IE+"ingot_steel")
                && o.base()>=3 && o.base()<=6)return 2;
        return 0;
    }
    // Exact listings, including the two standard toolsmith enchantments. Require a live arc recipe.
    static String resaleMetal(Offer o){
        if(!o.single() || !o.plain() || !o.first().equals(EM) || o.level()<1 || o.level()>5 ||
                o.count()!=1)return null;
        if(o.job().equals("minecraft:fisherman") && o.base()==3 && o.result().equals("minecraft:cod_bucket")
                && o.xp()==1 && o.max()==16 && o.multiplier()==0.05f)return "iron";
        if(o.multiplier()!=0.2f)return null;
        if(o.job().equals("minecraft:toolsmith") && o.level()>=3 && o.max()==3 && o.xp()==10){
            if(o.result().equals("minecraft:iron_pickaxe") && o.base()>=8 && o.base()<=22)return "iron";
            if(o.result().equals("minecraft:iron_axe") && o.base()>=6 && o.base()<=20)return "iron";
        }
        if(o.job().equals(IE+"machinist") && o.max()==3 && o.level()>=3){
            if(o.xp()==15 && o.base()>=20 && o.base()<=40){
                if(o.result().equals(IE+"drillhead_iron"))return "iron";
                if(o.result().equals(IE+"sawblade"))return "steel";
            }
            if(o.level()>=4 && o.xp()==30 && o.base()>=32 && o.base()<=48
                    && o.result().equals(IE+"drillhead_steel"))return "steel";
        }
        if(o.max()!=12 || o.xp()!=1)return null;
        if(o.job().equals("minecraft:weaponsmith") && o.result().equals("minecraft:iron_axe")
                && o.base()==3)return "iron";
        if(!o.job().equals("minecraft:armorer"))return null;
        int base=switch(o.result()){
            case "minecraft:iron_helmet" -> 5;
            case "minecraft:iron_chestplate" -> 9;
            case "minecraft:iron_leggings" -> 7;
            case "minecraft:iron_boots" -> 4;
            default -> -1;
        };
        return base>0 && o.base()==base?"iron":null;
    }
    static int resaleFloor(int grains,int base){
        // Even when the buyer accepts exactly two ingots, leftovers can be accumulated.
        if(grains<1 || grains>64*9 || base<1 || base>64)return 0;
        return Math.min(base,(grains+17)/18);
    }
}
