package dev.expedition.exchange;

import java.util.*;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidRecipeTest.*;
import static dev.expedition.exchange.MasterCraft.*;
import static dev.expedition.exchange.MidGoods.*;

class MasterRecipeTest {
    @Test void slotsHeatAndOutputOfEveryProductionOptionArePinned() throws Exception {
        var unique=new HashSet<String>();
        for(var method:MasterCraft.values()){
            assertTrue(unique.add(method.id));
            var data=source(method.id,"recipes");
            var cells=new ArrayList<String>();
            String kind=data.get("type").getAsString();
            if(method==STURDY){
                assertEquals("create:sequenced_assembly",kind);
                cells.add(key(data.getAsJsonObject("ingredient")));
                assertEquals(1,data.get("loops").getAsInt());
                var seq=data.getAsJsonArray("sequence");
                assertEquals(3,seq.size());
                String blank="create:unprocessed_obsidian_sheet";
                assertEquals(blank,key(data.getAsJsonObject("transitionalItem")));
                for(int i=0;i<3;i++){
                    var step=seq.get(i).getAsJsonObject();
                    assertEquals(i==0?"create:filling":"create:pressing",step.get("type").getAsString());
                    var ingredients=step.getAsJsonArray("ingredients");
                    assertEquals(i==0?2:1,ingredients.size());
                    assertEquals(blank,key(ingredients.get(0).getAsJsonObject()));
                    if(i==0){
                        var fluid=ingredients.get(1).getAsJsonObject();
                        assertEquals(500,fluid.get("amount").getAsInt());
                        assertEquals("minecraft:lava",fluid.get("fluid").getAsString());
                    }
                    assertEquals(1,step.getAsJsonArray("results").size());
                    assertEquals(blank,key(step.getAsJsonArray("results").get(0).getAsJsonObject()));
                }
            }else if(data.has("pattern")){
                assertEquals(method.station.equals(BENCH)?"minecraft:crafting_shaped":
                        method.station.equals(CRAFTER)?"create:mechanical_crafting":"dimdoors:shaped_tesselating",kind);
                for(var row:data.getAsJsonArray("pattern")){
                    if(!method.station.equals(LOOM))assertEquals(3,row.getAsString().length());
                    for(char c:row.getAsString().toCharArray())
                        cells.add(c==' '?EMPTY:key(data.getAsJsonObject("key").getAsJsonObject(""+c)));
                }
            }else{
                assertEquals(method==COMPACT_BASE?"create:compacting":method==PRESS?"create:pressing":"create:mixing",kind);
                if(method==PRESS||method==COMPACT_BASE)assertFalse(data.has("heatRequirement"));
                else assertEquals(method==INFUSE?"superheated":"heated",data.get("heatRequirement").getAsString());
                for(var input:data.getAsJsonArray("ingredients"))cells.add(key(input.getAsJsonObject()));
            }
            assertEquals(method.cells,cells,method.id);
            if(data.has("results"))assertEquals(1,data.getAsJsonArray("results").size());
            var out=data.has("result")?data.getAsJsonObject("result"):data.getAsJsonArray("results").get(0).getAsJsonObject();
            assertEquals(method.product,key(out));
            assertEquals(method.units,out.has("count")?out.get("count").getAsInt():1);
            assertFalse(out.has("chance")||out.has("nbt"));
        }
        assertEquals(20,unique.size());
    }
}
