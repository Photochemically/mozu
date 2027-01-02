package dev.expedition.exchange;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;

/** Verify the planner itself against the installed original archives and optional module sources. */
class MidRecipeTest {
    private static final Path MODULES=Path.of(System.getProperty("modulesDir"));
    private static final Map<String,String> PREFIX=Map.of("silentgear","silent-gear-","enigmaticlegacy","EnigmaticLegacy-","apotheosis","Apotheosis-","immersiveengineering","ImmersiveEngineering-",
            "born_in_chaos_v1","born_in_chaos_","create","create-1.","dimdoors","dimdoors-");

    static JsonObject source(String id,String folder) throws IOException {
        var key=id.split(":",2);
        if(key[0].equals("expedition")){
            var module=switch(key[1]){
                case "dark_metal_pile_compacting" -> "resource_processing";
                case "press_stable_fabric","direct_astral_fiber" -> "thread_press";
                case "astral_fiber_mixing","astral_fiber_weaving" -> "astral_fiber";
                case "steelwoven_fiber_mixing","steelwoven_fiber_weaving" -> "steelwoven_fiber";
                case "steelwoven_wire_mixing","steelwoven_wire_weaving" -> "wire_weaving";
                case "mechanical_sigil_socketing","mechanical_sigil_enhancement" -> "sigil_workshop";
                case "infused_enchanter_pearl" -> "ether_industry";
                case "sigil_blank_pressing" -> "apotheosis_support";
                case "bill_component_iron","bill_component_steel" -> "scrap_parts";
                case "mechanical_iron","mechanical_steel" -> "workshop_assembly";
                default -> throw new AssertionError(id);
            };
            var data=JsonParser.parseString(Files.readString(MODULES.resolve(module+".json"))).getAsJsonObject();
            return data.getAsJsonObject("recipes").getAsJsonObject(key[1]);
        }
        var manifest=MODULES.resolve("../../mod-audit/manifest.json").normalize();
        for(var pin:JsonParser.parseString(Files.readString(manifest)).getAsJsonArray()){
            String file=pin.getAsJsonObject().get("file").getAsString();
            if(!file.startsWith(PREFIX.get(key[0])))continue;
            try(var zip=new ZipFile(Path.of(System.getProperty("midModsDir"),file).toFile())){
                var entry=zip.getEntry("data/"+key[0]+"/"+folder+"/"+key[1]+".json");
                assertNotNull(entry,id);
                try(var reader=new InputStreamReader(zip.getInputStream(entry),UTF_8)){
                    return JsonParser.parseReader(reader).getAsJsonObject();
                }
            }
        }
        throw new AssertionError(id);
    }

    static String key(JsonObject node){
        boolean item=node.has("item");
        var id=node.get(item?"item":"tag").getAsString();
        return (item?"":"#")+(id.contains(":")?id:"minecraft:"+id);
    }

    @Test void everySlotQuantityAndOutputMatchesTheSource() throws Exception {
        var ids=new HashSet<String>();
        for(var method:MidRecipe.values()){
            assertTrue(ids.add(method.id));
            var raw=source(method.id,"recipes");
            String kind=raw.get("type").getAsString();
            var cells=new ArrayList<String>();
            switch(kind){
                case "minecraft:crafting_shaped","dimdoors:shaped_tesselating","create:mechanical_crafting" -> {
                    var layout=raw.getAsJsonArray("pattern");
                    var lookup=raw.getAsJsonObject("key");
                    for(var row:layout){
                        var text=row.getAsString();
                        for(char c:text.toCharArray())cells.add(c==' '?EMPTY:key(lookup.getAsJsonObject(""+c)));
                    }
                    if(kind.equals("dimdoors:shaped_tesselating"))assertEquals(LOOM,method.station);
                    if(kind.equals("create:mechanical_crafting"))assertEquals(CRAFTER,method.station);
                }
                case "minecraft:blasting" -> {
                    assertEquals(FURNACE,method.station);
                    cells.add(key(raw.getAsJsonObject("ingredient")));
                }
                case "immersiveengineering:blueprint" -> {
                    assertEquals(BLUEPRINT,raw.get("category").getAsString());
                    assertEquals(BLUEPRINT,method.station);
                    for(var e:raw.getAsJsonArray("inputs")){
                        var obj=e.getAsJsonObject();
                        if(obj.has("count"))cells.addAll(Collections.nCopies(obj.get("count").getAsInt(),key(obj.getAsJsonObject("base_ingredient"))));
                        else cells.add(key(obj));
                    }
                }
                case "create:compacting","create:item_application" -> {
                    for(var e:raw.getAsJsonArray("ingredients"))cells.add(key(e.getAsJsonObject()));
                    assertEquals(1,raw.getAsJsonArray("results").size());
                    assertFalse(raw.has("heatRequirement"));
                }
                default -> fail(kind);
            }
            JsonElement out=raw.has("result")?raw.get("result"):raw.getAsJsonArray("results").get(0);
            if(out.isJsonPrimitive())assertEquals(method.product,out.getAsString(),method.id);
            else {
                var product=out.getAsJsonObject();
                assertEquals(method.product,key(product),method.id);
                assertEquals(1,product.has("count")?product.get("count").getAsInt():1);
                assertFalse(product.has("chance"));
                if(method==MidRecipe.PRINT_KIT){
                    assertEquals(1,product.getAsJsonObject("nbt").size());
                    assertEquals(BLUEPRINT,product.getAsJsonObject("nbt").get("blueprint").getAsString());
                }else assertFalse(product.has("nbt"));
            }
            assertEquals(method.cells,cells,method.id);
            for(String cell:cells)if(cell.startsWith("#"))assertTrue(TAGS.containsKey(cell),cell);
        }
    }

    @Test void equipmentAndSupplyHintsHaveSourceEvidence() throws Exception {
        var blueprint=source("immersiveengineering:crafting/blueprint_components","recipes").getAsJsonObject("result");
        assertEquals(PRINT,key(blueprint));
        assertEquals(BLUEPRINT,blueprint.getAsJsonObject("nbt").get("blueprint").getAsString());
        for(var pair:Map.of("dimdoors:dungeon_chest",THREAD,"born_in_chaos_v1:entities/bonescaller","born_in_chaos_v1:pieceofdarkmetal").entrySet()){
            boolean seen=false;
            for(var pool:source(pair.getKey(),"loot_tables").getAsJsonArray("pools"))
                for(var entry:pool.getAsJsonObject().getAsJsonArray("entries")){
                    var row=entry.getAsJsonObject();
                    if(row.has("name") && pair.getValue().equals(row.get("name").getAsString()))seen=true;
                }
            assertTrue(seen,pair.getKey());
        }
    }
}
