package dev.expedition.exchange;

import com.google.gson.JsonObject;
import java.util.*;
import static dev.expedition.exchange.MidGoods.*;

/** A pack can keep advancement and criterion IDs while changing the actual objective. */
final class MidGoal {
    private MidGoal(){}
    private static final Map<String,Map<String,Integer>> EXPECTED=Map.of(
        "materials",Map.of(FABRIC_ID,4,DARK,1),
        "tube",Map.of(TUBE_ID,1), "component",Map.of(IRON_ID,1,STEEL_ID,1),
        "pearl",Map.of(PEARL_ID,1), "table",Map.of(CUTTER,1,SALVAGE,1),
        "cloth",Map.of(CLOTH_ID,1), "casing",Map.of(CASING,1));

    static boolean agrees(String key,JsonObject criterion){
        try{
            var conditions=criterion.getAsJsonObject("conditions");
            if(conditions==null)return false;
            var player=conditions.get("player");
            if(player!=null && !player.isJsonNull() && !(player.isJsonArray() && player.getAsJsonArray().size()==0))return false;
            var expected=EXPECTED.get(key);
            if("ration".equals(key)){
                if(!"minecraft:consume_item".equals(criterion.get("trigger").getAsString()))return false;
                var item=conditions.getAsJsonObject("item");
                if(conditions.entrySet().stream().anyMatch(e->!Set.of("item","player").contains(e.getKey()) && !e.getValue().isJsonNull())
                        || item.entrySet().stream().anyMatch(e->!e.getKey().equals("items") && !e.getValue().isJsonNull()))return false;
                var allowed=new HashSet<String>();
                for(var food:FieldRation.values())allowed.add(food.item);
                for(var id:item.getAsJsonArray("items"))if(!allowed.remove(id.getAsString()))return false;
                return allowed.isEmpty();
            }
            if(expected==null){
                var alternatives=MasterGoods.GOALS.get(key);
                if(alternatives==null)return false;
                expected=new HashMap<>();
                for(var id:alternatives)expected.put(id,1);
            }
            // Trail's simple predicate parser permits null fields emitted by vanilla.
            if(player!=null && !player.isJsonNull()){
                criterion=criterion.deepCopy();
                criterion.getAsJsonObject("conditions").remove("player");
            }
            var groups=Trail.items(criterion);
            if(groups.size()!=("materials".equals(key)?2:1))return false;
            var found=new HashMap<String,Integer>();
            for(var group:groups){
                if(groups.size()>1 && group.size()!=1)return false;
                for(var row:group)if(found.put(row.item(),row.count())!=null)return false;
            }
            return expected.equals(found);
        }catch(RuntimeException custom){return false;}
    }
}
