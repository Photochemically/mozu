package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DoorModelsTest {
    private JsonObject asset(String name)throws IOException{
        var path="/assets/expedition_bridge/"+name+".json";
        try(var stream=Objects.requireNonNull(getClass().getResourceAsStream(path),path)) {
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
    @Test void allDoorStatesUseTheCorrectHingeRotationAndPairedTextures() throws IOException {
        var directions=Map.of("east",0,"south",90,"west",180,"north",270);
        var models=new HashSet<String>();
        for(var style:List.of("ember","echo")) {
            var variants=asset("blockstates/"+style+"_door").getAsJsonObject("variants");
            assertEquals(128,variants.size());
            for(int stage=0;stage<4;stage++)for(var direction:directions.entrySet())
                for(var hinge:List.of("left","right"))for(var half:List.of("lower","upper"))for(boolean open:List.of(true,false)){
                    var key="expedition_stage="+stage+",facing="+direction.getKey()+",half="+half+",hinge="+hinge+",open="+open;
                    var variant=variants.getAsJsonObject(key);
                    int turn=open?(hinge.equals("left")?90:-90):0;
                    assertEquals(Math.floorMod(direction.getValue()+turn,360),variant.get("y").getAsInt(),key);
                    var id=variant.get("model").getAsString();
                    assertTrue(id.startsWith("expedition_bridge:block/"));models.add(id);
                    var model=asset("models/"+id.split(":")[1]);
                    String part=half.equals("lower")?"bottom":"top";
                    assertEquals("minecraft:block/door_"+part+"_"+hinge+(open?"_open":""),model.get("parent").getAsString());
                    assertEquals("minecraft:cutout",model.get("render_type").getAsString());
                    for(var side:List.of("bottom","top")) {
                        String texture="block/expedition_doors/"+style+"_"+stage+"_"+side;
                        assertEquals("expedition_bridge:"+texture,model.getAsJsonObject("textures").get(side).getAsString());
                        assertNotNull(getClass().getResource("/assets/expedition_bridge/textures/"+texture+".png"));
                    }
                }
        }
        assertEquals(64,models.size());
    }

    @Test void registeredNamesHaveBothTranslations()throws IOException {
        for(var name:List.of("en_us","zh_cn"))for(var style:List.of("ember","echo"))
            assertFalse(asset("lang/"+name).get("block.expedition_bridge."+style+"_door").getAsString().isBlank());
    }
}
