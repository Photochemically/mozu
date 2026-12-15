package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.content.wda.WdaTemplateFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/** Isolated source pieces only, without terrain underneath or a claim about live entity collision. */
class WaterEncounterAuditTest {
    @Test void aquaticSourcePiecesHaveNoClearThreeByThreeDryPlatform() throws Exception {
        var rows=new ArrayList<String>();
        for(String name:List.of("bathhouse","mushroom_village")) {
            for(var t:new TreeMap<>(templates(name)).values()) {
                if(t.entities().isEmpty())continue;
                var origin=new BlockPos(0,128,0);
                var terrain=new Terrain(List.of(new Placed(t,origin,Rotation.NONE)));
                for(int i=0;i<t.entities().size();i++) {
                    var entity=t.entities().getCompound(i);
                    var xyz=entity.getList("pos",Tag.TAG_DOUBLE);
                    var id=entity.getCompound("nbt").getString("id");
                    if(!id.equals("minecraft:tropical_fish") && !id.equals("minecraft:turtle"))continue;
                    var feet=BlockPos.containing(xyz.getDouble(0),xyz.getDouble(1),xyz.getDouble(2)).offset(origin);
                    int dry=0,strict=0;
                    var center=new Cell(feet.getX(),feet.getY(),feet.getZ());
                    var state=terrain.placed.get(center);
                    assertNotNull(state);
                    assertTrue(state.id().equals("minecraft:water") || state.props().getString("waterlogged").equals("true"));
                    for(var pos:BlockPos.withinManhattan(feet,2,2,2)) {
                        var c=new Cell(pos.getX(),pos.getY(),pos.getZ());
                        if(terrain.at(c.move(0,-1,0))==Type.SUPPORT && terrain.at(c)==Type.AIR && terrain.at(c.move(0,1,0))==Type.AIR)dry++;
                        if(LargeEncounterSites.clearFootprint(pos,(p,floor,body)->terrain.at(new Cell(p.getX(),p.getY(),p.getZ()))==(floor?Type.SUPPORT:Type.AIR)))strict++;
                    }
                    assertEquals(0,strict);
                    rows.add(name+" "+t.id()+" "+id+" "+feet.subtract(origin).toShortString()+" "+state.id()+" "+dry+" "+strict);
                }
            }
        }
        Files.createDirectories(Path.of("build/reports"));
        Files.write(Path.of("build/reports/water-encounter-audit.txt"),rows);
        assertEquals(4,rows.size());
        assertEquals(3,rows.stream().filter(s->s.startsWith("bathhouse middle_3 minecraft:tropical_fish ")).count());
        assertEquals(1,rows.stream().filter(s->s.startsWith("mushroom_village house_small_7 minecraft:turtle ")).count());
    }
}
