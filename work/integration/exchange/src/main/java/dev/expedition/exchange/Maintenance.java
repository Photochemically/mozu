package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.HashMap;
import java.util.Map;
import static dev.expedition.exchange.Catalog.*;

/** Pure price calculation. No per-player state, reservations or inventory writes. */
record Maintenance(Map<String,Rule> targets) {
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
