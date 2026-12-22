package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import java.io.ByteArrayInputStream;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.content.wda.BicTestSource.*;
import static org.junit.jupiter.api.Assertions.*;

class FirewellLayoutTest {
    private static final WdaStructurePlanner.Environment ENV=
            new WdaStructurePlanner.Environment(64,8,6,8,IslandPlan.Surface.GRASS);

    @Test void pinnedWellRetainsConcealedChestEightSourcesAndAllResidentsInEveryRotation() throws Exception {
        CompoundTag data;
        var pins=BicResources.FIREWELL;
        try(var jar=source()) {
            checked(jar,"minecraft/loot_tables/chests/firewell_d.json",pins.loot().get("firewell_d"));
            data=NbtIo.readCompressed(new ByteArrayInputStream(checked(jar,"born_in_chaos_v1/structures/firewell.nbt",pins.templateSha())));
        }
        assertEquals(List.of(10,8,10),ints(data,"size"));
        var palette=data.getList("palette",Tag.TAG_COMPOUND);
        var blocks=new HashMap<List<Integer>,String>();
        int sources=0;
        for(var row:data.getList("blocks",Tag.TAG_COMPOUND)) {
            var tag=(CompoundTag)row;
            var pos=ints(tag,"pos");
            var state=palette.getCompound(tag.getInt("state"));
            var id=state.getString("Name");
            assertNull(blocks.put(pos,id));
            if("minecraft:lava".equals(id)) {
                assertEquals("0",state.getCompound("Properties").getString("level"));
                assertTrue(Set.of(4,5).contains(pos.get(0)) && Set.of(1,2).contains(pos.get(1)) && Set.of(4,5).contains(pos.get(2)));
                sources++;
            }
            if("minecraft:chest".equals(id)) {
                assertEquals(List.of(6,1,5),pos);
                assertEquals("minecraft:chests/firewell_d",tag.getCompound("nbt").getString("LootTable"));
            }
        }
        assertEquals(8,sources);
        assertEquals("minecraft:chest",blocks.get(List.of(6,1,5)));
        assertEquals("born_in_chaos_v1:chipped_black_argillite_brick",blocks.get(List.of(6,2,5)));
        for(var r:Rotation.values()) {
            var end=new BlockPos(9,7,9).rotate(r);
            var bounds=new BlockBounds(Math.min(0,end.getX()),63,Math.min(0,end.getZ()),Math.max(0,end.getX()),70,Math.max(0,end.getZ()));
            var p=new WdaTemplatePiece(BicPilot.FIREWELL.template,new BlockPos(0,63,0),r,bounds,false);
            var layout=FirewellLayout.inspect(List.of(p),ENV).move(-40,5,60);
            assertThrows(IllegalArgumentException.class,()->FirewellLayout.inspect(List.of(p,p),ENV));
            var spawns=new ArrayList<BicLayout.Spawn>();
            for(var entity:data.getList("entities",Tag.TAG_COMPOUND)) {
                var t=(CompoundTag)entity;
                assertTrue(t.getCompound("nbt").getBoolean("PersistenceRequired"));
                var at=ints(t,"blockPos");
                spawns.add(new BicLayout.Spawn(layout.block(at.get(0),at.get(1),at.get(2)),t.getCompound("nbt").getString("id")));
            }
            assertTrue(layout.matchesEntities(spawns));
            spawns.set(0,spawns.get(1));
            assertFalse(layout.matchesEntities(spawns));
            var island=new IslandPlan(bounds.move(-40,5,60),69,8,6,8,IslandPlan.Surface.GRASS);
            var route=layout.route(island,1,c->c.y()==68?Type.SUPPORT:
                    island.building().contains(c.x(),c.y(),c.z())?Type.SUPPORT:Type.AIR);
            int steps=0;
            while(!route.step())assertTrue(++steps<1000);
            var broken=layout.route(island,1,c->Type.AIR);
            assertThrows(IllegalStateException.class,broken::step);
        }
    }
}
