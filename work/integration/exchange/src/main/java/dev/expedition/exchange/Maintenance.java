package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.HashMap;
import java.util.Map;
import static dev.expedition.exchange.Catalog.*;

/** Pure price calculation. No per-player state, reservations or inventory writes. */
record Maintenance(Map<String,Rule> targets,boolean preservation) {
    Maintenance(Map<String,Rule> targets){this(targets,false);}
    static final Maintenance EMPTY=new Maintenance(Map.of());
    Maintenance { targets=Map.copyOf(targets); }

    // Only known equipment/material pairs may opt in. Never match a common gear tag.
    private static String part(String item) {
        return switch(item) {
            case "immersiveengineering:hammer", "immersiveengineering:wirecutter" -> "create:iron_sheet";
            case "immersiveengineering:armor_steel_helmet", "immersiveengineering:armor_steel_chestplate",
                 "immersiveengineering:armor_steel_leggings", "immersiveengineering:armor_steel_boots"
                    -> "immersiveengineering:component_steel";
            case "immersiveengineering:armor_faraday_helmet", "immersiveengineering:armor_faraday_chestplate",
                 "immersiveengineering:armor_faraday_leggings", "immersiveengineering:armor_faraday_boots"
                    -> "immersiveengineering:wire_aluminum";
            case "create:copper_diving_helmet", "create:copper_diving_boots" -> "immersiveengineering:component_iron";
            case "create:netherite_diving_helmet", "create:netherite_diving_boots" -> "silentgear:tyrian_steel_ingot";
            default -> "";
        };
    }

    static boolean accepts(String id) { return !part(id).isEmpty(); }

    static Maintenance read(JsonElement data) {
        var map=new HashMap<String,Rule>();
        for(var element:entries(data,"service")) {
            var row=element.getAsJsonObject();
            fields(row,"targets","material","percent","cap","levels","limit");
            var rule=new Rule(row.get("material").getAsString(),integer(row,"percent",50),
                integer(row,"cap",256),integer(row,"levels",8),integer(row,"limit",4));
            var ids=row.getAsJsonArray("targets");
            require(ids.size()>0 && ids.size()<=4,"Invalid service group");
            for(var id:ids) {
                var key=id.getAsString();
                require(!rule.material().isEmpty() && part(key).equals(rule.material()),"Unsupported service pair");
                require(map.putIfAbsent(key,rule)==null,"Ambiguous service");
            }
        }
        return new Maintenance(map);
    }

    // Quote the same repair with a smaller pile, without changing the anvil or the inventory.
    record Plan(Quote full,Quote affordable,int missing) {}
    static Plan plan(Rule rule,int max,int damage,int prior,int available,int level,boolean creative) {
        var full=rule.quote(max,damage,rule.limit,prior);
        if(full==null)return null;
        int units=Math.min(Math.max(0,available),full.units);
        if(!creative)units=Math.min(units,Math.max(0,level-prior)/rule.levels);
        return new Plan(full,rule.quote(max,damage,units,prior),Math.max(0,full.units-available));
    }

    static String fee(int cost,int level,boolean creative,boolean apotheosis,
                      java.util.function.IntUnaryOperator points) {
        if(creative)return "铁砧报价 "+cost+" 级，创造模式免经验";
        String gate="铁砧要求 "+cost+" 级"+(level<cost?"（还差 "+(cost-level)+" 级）":"");
        if(!apotheosis)return gate+"，原版预计扣 "+cost+" 级";
        try {
            int xp=points.applyAsInt(cost);
            if(xp>0)return gate+"，神化预计扣 "+xp+" 点经验";
        } catch(RuntimeException | LinkageError unavailable) {
            // Optional or incompatible provider. Never substitute a vanilla charge.
        }
        return gate+"，经验点数暂无法估算";
    }

    record Quote(int units,int restored,int cost) {}
    record Rule(String material,int percent,int cap,int levels,int limit) {
        // Prior work is charged, never erased. Additional maintenance is billed per part.
        Quote quote(int max,int damage,int available,int prior) {
            if(max<=0 || damage<=0 || damage>max || available<=0 || prior<0 || prior>=40) return null;
            int per=(int)Math.max(1,Math.min(cap,(long)max*percent/100));
            int units=Math.min(Math.min(limit,available),Math.min(1+(damage-1)/per,(39-prior)/levels));
            if(units==0) return null;
            return new Quote(units,Math.min(damage,per*units),prior+levels*units);
        }
    }
}
