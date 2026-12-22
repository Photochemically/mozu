package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.BicTestSource.*;

/** Prove aliases differ only by natural placement, not by processors or dungeon contents. */
class TowerPreflightTest {
    private static JsonObject json(JarFile jar,String id,String category,String sha) throws IOException {
        var path=id.replace(":","/worldgen/"+category+"/")+".json";
        if(sha!=null)return JsonParser.parseString(new String(checked(jar,path,sha),StandardCharsets.UTF_8)).getAsJsonObject();
        try(var in=jar.getInputStream(jar.getJarEntry("data/"+path))) {
            return JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void single(JarFile jar,String id) throws IOException {
        var all=json(jar,id,"structure_set",null).getAsJsonArray("structures");
        assertEquals(1,all.size());
        assertEquals(id,all.get(0).getAsJsonObject().get("structure").getAsString());
        assertEquals(1,all.get(0).getAsJsonObject().get("weight").getAsInt());
    }

    @Test void entireBicReleaseIsPartitionedWithoutLosingFunctionalSites() throws Exception {
        try(var jar=source()) {
            String prefix="data/born_in_chaos_v1/worldgen/structure/";
            var originals=jar.stream().map(java.util.jar.JarEntry::getName)
                    .filter(n->n.startsWith(prefix) && n.endsWith(".json"))
                    .map(n->n.substring(prefix.length(),n.length()-5)).toList();
            assertEquals(31,originals.size());
            int graves=0,routed=0;
            for(var path:originals) {
                var route=TowerRoutes.find(SourceDimensions.OVERWORLD,"born_in_chaos_v1:"+path);
                if(path.equals("farm") || path.startsWith("grave")) {
                    assertNull(route,path);
                    if(!path.equals("farm"))graves++;
                } else {
                    assertNotNull(route,path);
                    routed++;
                }
            }
            assertEquals(11,routed);
            assertEquals(19,graves);
        }
    }

    @Test void originalBicTowersHaveEquivalentJigsawsWithinEachFamily() throws Exception {
        var aliases=new HashSet<String>();
        try(var jar=source()) {
            for(var route:List.of(TowerRoutes.DARK,TowerRoutes.LOOKOUT,TowerRoutes.CARAVAN,TowerRoutes.HOUNDS,TowerRoutes.PUMPKIN,TowerRoutes.FIREWELL)) {
                var pilot=BicPilot.forTarget(route.destination.target());
                var original=BicResources.forPilot(pilot);
                JsonObject template=null,base=null;
                for(String id:route.sources) {
                    single(jar,id);
                    boolean alias=!pilot.target.equals(id);
                    if(alias)aliases.add(id);
                    var pins=TowerPreflight.ALIASES.get(id);
                    var structure=json(jar,id,"structure",alias?pins.structure():original.structureSha());
                    assertEquals(id,structure.remove("start_pool").getAsString());
                    assertNotNull(structure.remove("biomes"));
                    assertEquals("minecraft:jigsaw",structure.get("type").getAsString());
                    assertEquals(1,structure.get("size").getAsInt());
                    var pool=json(jar,id,"template_pool",alias?pins.pool():original.poolSha());
                    assertEquals(id,pool.remove("name").getAsString());
                    var elements=pool.getAsJsonArray("elements");
                    assertEquals(1,elements.size());
                    assertEquals(pilot.template,elements.get(0).getAsJsonObject().getAsJsonObject("element").get("location").getAsString());
                    if(!alias){template=pool;base=structure;}
                    else {assertEquals(template,pool);assertEquals(base,structure);}
                }
            }
        }
        assertEquals(TowerPreflight.ALIASES.keySet(),aliases);
    }

    @Test void actualAdventureTowersEachRetainTheirOwnPoolAndGemProcessor() throws Exception {
        try(var jar=ApoTowerPilotTest.pinned()) {
            for(var pilot:ApoTowerPilot.values()) {
                var id=pilot.target;
                single(jar,id);
                var pins=ApoTowerResources.pins(pilot);
                var structure=json(jar,id,"structure",pins.structure());
                assertEquals(id,structure.get("start_pool").getAsString());
                assertEquals(1,structure.get("size").getAsInt());
                var pool=json(jar,id,"template_pool",pins.pool());
                var elements=pool.getAsJsonArray("elements");
                assertEquals(1,elements.size());
                var element=elements.get(0).getAsJsonObject().getAsJsonObject("element");
                assertEquals(id,element.get("location").getAsString());
                assertEquals(ApoTowerResources.PROCESSOR,element.get("processors").getAsString());
                assertEquals(List.of(id),TowerRoutes.find(SourceDimensions.OVERWORLD,id).sources);
            }
        }
    }
}
