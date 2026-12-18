package dev.expedition.bridge.content.wda;

import com.google.gson.Gson;
import dev.expedition.bridge.domain.TechSupplies;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;

import static dev.expedition.bridge.content.wda.WdaTemplateFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/** Regression layouts, never a sample of the native random distribution. No level or loot rolls. */
class WdaBuildingLootFixtureTest {
    private static final Set<String> CONTAINERS=Set.of("minecraft:barrel","minecraft:chest","minecraft:trapped_chest");
    record Layout(String structure, int variant, int pieces, int withoutTable, int eligible,
                  Map<String,Integer> tables, Map<String,Integer> conditionalRepairs) {}

    // The baseline is the pinned JAR alone. Outside packs may veto a repair at runtime.
    private record Original(ZipFile zip) implements WdaLootRepair.Tables {
        private String file(String id) {
            return "data/dungeons_arise/loot_tables/" + id.substring(id.indexOf(':')+1) + ".json";
        }
        public boolean loaded(String id) { return resource(id); }
        public boolean resource(String id) { return zip.getEntry(file(id))!=null; }
        public boolean audited(WdaLootRepair.Rule rule) {
            if(!resource(rule.substitute))return false;
            try(var input=zip.getInputStream(zip.getEntry(file(rule.substitute)))) {
                return rule.matches(input);
            } catch(IOException ex) { throw new UncheckedIOException(ex); }
        }
    }

    private static Layout inventory(Original jar,String group,int variant,List<Placed> pieces) {
        String owner="dungeons_arise:"+group;
        var terrain=new Terrain(pieces);
        var sites=new HashMap<BlockPos,WdaLootRepair.Rule>();
        for(var site:WdaLootRepair.sites(owner,pieces.stream().map(Placed::piece).toList()))
            sites.put(site.pos(),site.rule());
        var tables=new TreeMap<String,Integer>();
        var repairs=new TreeMap<String,Integer>();
        int empty=0,eligible=0;
        // Count surviving block entities by position, never by template frequency or GUI.
        for(var entry:terrain.placed.entrySet()) {
            var pos=entry.getKey();
            var state=entry.getValue();
            if(!CONTAINERS.contains(state.id()))continue;
            var tag=state.data();
            String id=tag.getString("LootTable");
            if(id.isEmpty()) {empty++;continue;}
            assertTrue(id.startsWith("dungeons_arise:chests/"),id);
            assertFalse(tag.contains("Items"));
            if(!jar.resource(id)) {
                var rule=sites.get(new BlockPos(pos.x(),pos.y(),pos.z()));
                assertNotNull(rule,id);
                if(state.id().equals("minecraft:chest"))assertEquals("single",state.props().getString("type"));
                assertEquals(WdaLootRepair.Result.REPAIRED,WdaLootRepair.apply(rule,state.id(),tag,jar,
                        (table,seed)->repairs.merge(table,1,Integer::sum)),id);
            } else {
                tables.merge(id,1,Integer::sum);
                if(!state.id().equals("minecraft:trapped_chest") && TechSupplies.eligible(owner,id))eligible++;
            }
        }
        assertFalse(tables.isEmpty());
        return new Layout(owner,variant,pieces.size(),empty,eligible,tables,repairs);
    }

    @Test void finalContainersAreInvariantUnderRotationAndConditionalRepairsRemainSeparate() throws Exception {
        assertEquals(HASH,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(JAR))));
        var layouts=new ArrayList<Layout>();
        try(var zip=new ZipFile(JAR.toFile())) {
            var jar=new Original(zip);
            for(String group:List.of("bandit_towers","plague_asylum","thornborn_towers")) {
                var templates=templates(group);
                int variants=group.equals("bandit_towers")?10:group.equals("plague_asylum")?14:16;
                for(int v=0;v<variants;v++) {
                    Layout reference=null;
                    for(var r:Rotation.values()) {
                        var parts=switch(group) {
                            case "bandit_towers" -> BanditTowersAuditTest.assemble(templates,r,v,v%3);
                            case "plague_asylum" -> PlagueAuditTest.assemble(templates,r,v);
                            default -> ThornbornAuditTest.assemble(r,v);
                        };
                        var layout=inventory(jar,group,v,parts);
                        if(reference==null)reference=layout;
                        else assertEquals(reference,layout);
                    }
                    layouts.add(reference);
                }
            }
        }
        assertEquals(40,layouts.size());
        assertTrue(layouts.stream().anyMatch(l->!l.conditionalRepairs().isEmpty()));
        var output=Path.of("build/reports/wda-loot-layouts.json");
        Files.createDirectories(output.getParent());
        var json=new Gson();
        Files.writeString(output,json.toJson(layouts)+"\n");
        var committed=Path.of("../loot-valuation/building/layouts.json");
        assertEquals(json.toJsonTree(layouts),com.google.gson.JsonParser.parseString(Files.readString(committed)),
                "Review the generated layout counts before updating the valuation");
    }
}
