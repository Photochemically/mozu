package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureEntityInfo;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarFile;
import static dev.expedition.bridge.content.wda.BicTestSource.*;
import static dev.expedition.bridge.domain.ApoTowerPilot.*;
import static org.junit.jupiter.api.Assertions.*;

class ApoTowerPilotTest {
    private static final WdaStructurePlanner.Environment ENV=
            new WdaStructurePlanner.Environment(64,8,6,8,IslandPlan.Surface.GRASS);

    @Test void fixedDoorsRoundTripButCannotEnterEitherCatalogOrBorrowOtherTiers() {
        var gates=AcceptanceFixtures.all().stream().filter(f->f.choice()!=null
                && f.choice().content().provider()==DungeonSpec.Provider.APOTHEOSIS).toList();
        assertEquals(4,gates.size());
        for(var pilot:values()) {
            var gate=gates.stream().filter(f->f.id().equals(pilot.gate)).findFirst().orElseThrow();
            var spec=gate.choice().content();
            assertEquals(pilot.spec(),spec);
            assertEquals(4,gate.choice().tier());
            assertEquals(NaturalEntryPlan.Type.WARPED,gate.door());
            WdaBuildQueue.validateBeforeAllocation(gate.choice(),pilot.target);
            var json=DungeonSpecJson.write(spec);
            assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),json));
            assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot(BicPilot.LOOKOUT.id,json));
            assertThrows(IllegalArgumentException.class,()->WdaBuildQueue.validateBeforeAllocation(gate.choice(),BicPilot.LOOKOUT.target));
            for(boolean enabled:List.of(false,true))
                assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(enabled,List.of(spec),List.of(1,1,1,1,1)));
            for(String target:List.of(pilot.target,"apotheosis:tower_unknown","born_in_chaos_v1:lookout_tower"))
                assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),target,Set.of(3),1,spec.environment(),1));
            assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","apotheosis",pilot.target.substring(11)));
        }
    }

    @Test void noSubstitutionOfOtherTowersInlineProcessorsOrEmptyHolders() {
        var tag=new CompoundTag();
        tag.putString("location",SPRUCE.target);
        tag.putString("processors",ApoTowerResources.PROCESSOR);
        assertTrue(ApoTowerResources.matchesElement(SPRUCE,tag));
        assertFalse(ApoTowerResources.matchesElement(LEAF,tag));
        tag.putString("processors","minecraft:empty");
        assertFalse(ApoTowerResources.matchesElement(SPRUCE,tag));
        tag.put("processors",new ListTag());
        assertFalse(ApoTowerResources.matchesElement(SPRUCE,tag));
    }

    private static CompoundTag gem() {
        var item=new CompoundTag();
        var data=new CompoundTag();
        data.putString("gem","apotheosis:core/test");
        item.put("tag",data);
        item.putString("id","apotheosis:gem");
        item.putByte("Count",(byte)1);
        return item;
    }

    private static StructureEntityInfo roll(StructureEntityInfo info,long seed) {
        var item=gem();
        item.getCompound("tag").putLong("test_seed",seed);
        info.nbt.put("Item",item);
        info.nbt.putInt("TileX",info.blockPos.getX());
        info.nbt.putInt("TileY",info.blockPos.getY());
        info.nbt.putInt("TileZ",info.blockPos.getZ());
        return info;
    }

    private static CompoundTag sample() {
        var template=new CompoundTag();
        var frames=new ListTag();
        for(int i=0;i<4;i++) {
            var frame=new CompoundTag();
            var tag=new CompoundTag();
            tag.putString("id","minecraft:item_frame");
            tag.putByte("Facing",(byte)(i+2));
            var pos=new ListTag();
            var block=new ListTag();
            for(int v:List.of(i+1,6,4)) {
                pos.add(DoubleTag.valueOf(v+0.5));
                block.add(IntTag.valueOf(v));
            }
            frame.put("nbt",tag);
            frame.put("pos",pos);
            frame.put("blockPos",block);
            frames.add(frame);
        }
        template.put("entities",frames);
        return template;
    }

    @Test void localDrawsAreIsolatedFromCachedNbtOtherSeedsAndChunkCount() {
        var raw=sample();
        var before=raw.copy();
        var draws=new HashSet<Long>();
        var frames=ApoTowerFrames.roll(raw,42,(info,seed)->{
            assertTrue(draws.add(seed));
            return roll(info,seed);
        });
        assertEquals(4,draws.size());
        assertEquals(before,raw);
        frames.get(0).item().remove("tag");
        assertEquals(frames,ApoTowerFrames.roll(raw,42,ApoTowerPilotTest::roll));
        assertNotEquals(frames,ApoTowerFrames.roll(raw,43,ApoTowerPilotTest::roll));
        var bounds=new BlockBounds(-60,0,-60,60,130,60);
        for(int x=-32;x<=32;x+=16)for(var rot:Rotation.values())
            for(var frame:frames)frame.relocate(new BlockPos(x,64,16),rot,bounds);
        assertEquals(4,draws.size());
    }

    @Test void rejectsMissingDuplicateOrEmptyFramesAndEscapedBacking() {
        var raw=sample();
        assertThrows(IllegalStateException.class,()->ApoTowerFrames.roll(raw,1,(i,s)->null));
        assertThrows(IllegalStateException.class,()->ApoTowerFrames.roll(raw,1,(i,s)->i));
        assertThrows(IllegalStateException.class,()->ApoTowerFrames.roll(raw,1,(i,s)->{
            var result=roll(i,s);
            result.nbt.getCompound("Item").remove("tag");
            return result;
        }));
        var frame=new ApoTowerFrames.Frame(BlockPos.ZERO,Direction.NORTH,gem());
        assertThrows(IllegalStateException.class,()->frame.relocate(BlockPos.ZERO,Rotation.NONE,
                new BlockBounds(-5,-5,-5,5,5,0)));
        var entries=raw.getList("entities",Tag.TAG_COMPOUND);
        entries.set(1,entries.getCompound(0).copy());
        assertThrows(IllegalArgumentException.class,()->ApoTowerFrames.roll(raw,1,ApoTowerPilotTest::roll));
        entries.remove(1);
        assertThrows(IllegalArgumentException.class,()->ApoTowerFrames.roll(raw,1,ApoTowerPilotTest::roll));
    }

    @Test void onlyCachedGemAndItsTileCanDiffer() {
        var original=sample();
        var entry=original.getList("entities",Tag.TAG_COMPOUND).getCompound(0).getCompound("nbt");
        for(String axis:List.of("TileX","TileY","TileZ"))entry.putInt(axis,-2);
        var cached=original.copy();
        var changed=cached.getList("entities",Tag.TAG_COMPOUND).getCompound(0).getCompound("nbt");
        changed.putInt("TileY",64);
        assertFalse(ApoTowerResources.sameTemplate(original,cached));
        changed.put("Item",gem());
        var before=cached.copy();
        assertTrue(ApoTowerResources.sameTemplate(original,cached));
        assertEquals(before,cached);
        changed.putByte("Facing",(byte)5);
        assertFalse(ApoTowerResources.sameTemplate(original,cached));
        changed.putByte("Facing",(byte)2);
        changed.getCompound("Item").putString("id","minecraft:diamond");
        assertFalse(ApoTowerResources.sameTemplate(original,cached));
    }

    private static JarFile pinned() throws Exception {
        var file=System.getenv("MOZU_APO_JAR");
        Assumptions.assumeTrue(file!=null && !file.isBlank(),"Requires local Apotheosis 7.4.8 jar");
        assertEquals("5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(file)))));
        return new JarFile(file);
    }

    private static JsonObject json(JarFile jar,String path,String sha) throws IOException {
        return JsonParser.parseString(new String(checked(jar,"apotheosis/"+path+".json",sha),
                StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test void pinnedAdventureResourcesMatchTheActualSinglePieceAndProcessorChain() throws Exception {
        try(var jar=pinned()) {
            var list=json(jar,"worldgen/processor_list/item_frame_gems",ApoTowerResources.PROCESSOR_SHA);
            assertEquals(1,list.getAsJsonArray("processors").size());
            assertEquals(ApoTowerResources.PROCESSOR,list.getAsJsonArray("processors").get(0)
                    .getAsJsonObject().get("processor_type").getAsString());
            assertNotNull(jar.getEntry(ApoTowerResources.PROCESSOR_CLASS.replace('.','/')+".class"));
            assertTrue(json(jar,"loot_tables/chests/tome_tower",ApoTowerResources.LOOT_SHA).has("pools"));
            for(var pilot:values()) {
                var pins=ApoTowerResources.pins(pilot);
                String name=pilot.target.substring(11);
                var structure=json(jar,"worldgen/structure/"+name,pins.structure());
                var pool=json(jar,"worldgen/template_pool/"+name,pins.pool());
                for(var resource:List.of(list,structure,pool))
                    assertEquals("adventure",resource.getAsJsonArray("forge:conditions").get(0).getAsJsonObject().get("module").getAsString());
                assertEquals(pilot.target,structure.get("start_pool").getAsString());
                assertEquals(1,pool.getAsJsonArray("elements").size());
                var element=pool.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("element");
                assertEquals("rigid",element.get("projection").getAsString());
                assertEquals("minecraft:single_pool_element",element.get("element_type").getAsString());
                assertEquals(pilot.target,element.get("location").getAsString());
                assertEquals(ApoTowerResources.PROCESSOR,element.get("processors").getAsString());
            }
        }
    }

    @Test void upstreamDungeonHasCoreGemCandidatesWithoutBorrowingOtherDimensions() throws Exception {
        try(var jar=pinned()) {
            var gems=jar.stream().filter(e->e.getName().startsWith("data/apotheosis/gems/")
                    && e.getName().endsWith(".json")).toList();
            assertEquals(21,gems.size());
            var matching=new TreeSet<String>();
            for(var file:gems) {
                try(var in=jar.getInputStream(file)) {
                    var gem=JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
                    var dimensions=gem.getAsJsonArray("dimensions");
                    if(dimensions.isEmpty() || dimensions.asList().stream()
                            .anyMatch(id->"dimdoors:dungeon_pockets".equals(id.getAsString()))) {
                        assertTrue(file.getName().startsWith("data/apotheosis/gems/core/"));
                        assertTrue(gem.get("weight").getAsInt()>0);
                        matching.add(file.getName());
                    }
                }
            }
            assertEquals(13,matching.size());
        }
    }

    private static BlockPos pos(CompoundTag tag,String key) {
        var v=ints(tag,key);
        return new BlockPos(v.get(0),v.get(1),v.get(2));
    }

    @Test void originalChestsThresholdsTrapsAndAll64RotatedFrameAnchorsAreIntact() throws Exception {
        try(var jar=pinned()) {
            for(var pilot:values()) {
                byte[] bytes=checked(jar,"apotheosis/structures/"+pilot.target.substring(11)+".nbt",
                        ApoTowerResources.pins(pilot).template());
                var tag=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
                var size=pos(tag,"size");
                var blocks=new HashMap<BlockPos,String>();
                var palette=tag.getList("palette",Tag.TAG_COMPOUND);
                int boxes=0;
                for(var raw:tag.getList("blocks",Tag.TAG_COMPOUND)) {
                    var b=(CompoundTag)raw;
                    var key=pos(b,"pos");
                    var state=palette.getCompound(b.getInt("state"));
                    var name=state.getString("Name");
                    assertNull(blocks.put(key,name));
                    assertNotEquals("minecraft:jigsaw",name);
                    assertNotEquals("minecraft:structure_block",name);
                    if(name.equals("minecraft:spruce_door"))assertEquals(pilot==SAND?"west":"east",
                            state.getCompound("Properties").getString("facing"));
                    if(b.contains("nbt")) {
                        assertEquals(ApoTowerLayout.chest(pilot),key);
                        assertEquals(ApoTowerLayout.LOOT,b.getCompound("nbt").getString("LootTable"));
                        assertEquals(pilot==MAIN||pilot==SAND?"minecraft:trapped_chest":"minecraft:chest",name);
                        boxes++;
                    }
                }
                assertEquals(1,boxes);
                var box=ApoTowerLayout.chest(pilot);
                assertEquals(pilot==SPRUCE?"minecraft:bookshelf":"minecraft:air",blocks.get(box.above()));
                if(pilot==MAIN || pilot==SAND) {
                    assertEquals("minecraft:bookshelf",blocks.get(box.below()));
                    for(var trap:ApoTowerLayout.TRAPS)assertEquals("minecraft:tnt",blocks.get(trap));
                }
                int x=pilot==SPRUCE?3:1,z=size.getZ()/2;
                for(int y=1;y<=2;y++) {
                    assertEquals("minecraft:air",blocks.get(new BlockPos(x-1,y,z)));
                    assertEquals(pilot==LEAF?"minecraft:vine":"minecraft:spruce_door",blocks.get(new BlockPos(x,y,z)));
                    assertEquals("minecraft:air",blocks.get(new BlockPos(x+1,y,z)));
                }
                var frames=ApoTowerFrames.roll(tag,123,ApoTowerPilotTest::roll);
                var origin=new BlockPos(-17,63,15);
                for(var rot:Rotation.values()) {
                    var end=size.offset(-1,-1,-1).rotate(rot).offset(origin);
                    var bounds=new BlockBounds(Math.min(-17,end.getX()),63,Math.min(15,end.getZ()),
                            Math.max(-17,end.getX()),end.getY(),Math.max(15,end.getZ()));
                    var piece=new WdaTemplatePiece(pilot.target,origin,rot,bounds,false);
                    assertSame(piece,ApoTowerLayout.root(pilot,List.of(piece),ENV));
                    assertThrows(IllegalArgumentException.class,()->ApoTowerLayout.root(pilot,List.of(piece,piece),ENV));
                    var layout=ApoTowerObservation.layout(pilot,tag,piece);
                    assertEquals(box.rotate(rot).offset(origin),layout.chest());
                    assertEquals(pilot==MAIN||pilot==SAND?4:0,layout.traps().size());
                    var anchors=new HashSet<BlockPos>();
                    for(var f:frames) {
                        var moved=f.relocate(origin,rot,bounds);
                        var observed=layout.mounts().get(anchors.size());
                        assertEquals(moved.anchor(),observed.anchor());
                        assertEquals(moved.facing(),observed.facing());
                        assertTrue(anchors.add(moved.anchor()));
                        assertEquals("minecraft:air",blocks.get(f.anchor()));
                        var support=f.anchor().relative(f.facing().getOpposite());
                        assertNotNull(blocks.get(support));
                        assertNotEquals("minecraft:air",blocks.get(support));
                        assertEquals(support.rotate(rot).offset(origin),moved.anchor().relative(moved.facing().getOpposite()));
                    }
                    assertEquals(4,anchors.size());
                }
            }
        }
    }
}
