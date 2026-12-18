package dev.expedition.bridge.content.wda;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ShirazLootBudgetTest {
    record Layout(String structure, int withoutTable, Map<String,Integer> tables) {}

    @Test void palaceContainersSurviveEncounterOverlaysInAllFixtureVariants() throws Exception {
        assertEquals(WdaTemplateFixture.HASH, HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(WdaTemplateFixture.JAR))));
        var expected=JsonParser.parseString(Files.readString(Path.of("../loot-budget/palace.json")));
        var seen=new HashSet<String>();
        for (var rotation: Rotation.values()) for (int variant=0;variant<3;variant++) {
            var parts=ShirazAuditTest.assemble(rotation,variant);
            ShirazAuditTest.inspect(parts);
            var positions=new HashSet<BlockPos>();
            var tables=new TreeMap<String,Integer>();
            int empty=0;
            for (var part:parts) {
                seen.add(part.t().key());
                for (var feature:part.t().features()) {
                    var state=feature.state();
                    if (!Set.of("minecraft:chest","minecraft:barrel").contains(state.id())) continue;
                    assertTrue(part.t().key().startsWith("part_"));
                    var at=part.at(feature.pos());
                    assertTrue(positions.add(at));
                    // A plain filler block in a later piece is not itself a tracked feature.
                    // Check every overlay's palette as well as the feature collision check.
                    for (var other:parts) {
                        if (other==part) continue;
                        var q=at.subtract(other.origin()).rotate(ShirazAuditTest.inverse(other.r()));
                        var size=other.t().size();
                        if (q.getX()>=0 && q.getY()>=0 && q.getZ()>=0 && q.getX()<size.getX()
                                && q.getY()<size.getY() && q.getZ()<size.getZ())
                            assertNull(other.t().at(q), "Container overlapped by "+other.t().key());
                    }
                    var tag=state.data();
                    assertTrue(tag.getList("Items",10).isEmpty());
                    String id=tag.getString("LootTable");
                    if (id.isEmpty()) empty++;
                    else tables.merge(id,1,Integer::sum);
                }
            }
            assertEquals(expected,new Gson().toJsonTree(new Layout(ShirazLayout.TARGET,empty,tables)));
        }
        assertTrue(seen.containsAll(ShirazLayout.ENCOUNTERS));
        assertFalse(seen.contains("husk_elite_0"));
    }
}
