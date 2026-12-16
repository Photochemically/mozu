package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static dev.expedition.bridge.content.wda.ApoTowerObservation.*;
import static dev.expedition.bridge.domain.ApoTowerPilot.*;
import static org.junit.jupiter.api.Assertions.*;

class ApoTowerObservationTest {
    private static final UUID FRAME=UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final BlockPos box=new BlockPos(-1,70,4);
    private final List<Mount> anchors=List.of(new Mount(box.north(),Direction.NORTH),new Mount(box.south(),Direction.NORTH),
            new Mount(box.east(),Direction.NORTH),new Mount(box.west(),Direction.NORTH));
    private final Map<BlockPos,List<Seen>> entities=new HashMap<>();
    private final Map<BlockPos,String> blocks=new HashMap<>();
    private CompoundTag saved=new CompoundTag();
    private int reads;

    private JsonObject inspect() {
        return ApoTowerObservation.inspect(MAIN,new Layout(anchors,box,List.of(box.below(2))),new Reader() {
            @Override public List<Seen> frames(BlockPos pos){return entities.getOrDefault(pos,List.of());}
            @Override public String block(BlockPos pos){return blocks.getOrDefault(pos,"minecraft:air");}
            @Override public CompoundTag chest(BlockPos pos){reads++;return saved;}
        });
    }
    private JsonObject slot(JsonObject out,int i) {return out.getAsJsonArray("frames").get(i).getAsJsonObject();}
    private String status(JsonObject row) {return row.get("status").getAsString();}
    private void put(int i,Seen... values){entities.put(anchors.get(i).anchor(),List.of(values));}
    private Seen item(String id,CompoundTag tag) {return seen(FRAME,Direction.NORTH,"minecraft:item_frame",id,tag);}

    @Test void unrelatedAndUnbuiltInstancesNeverQueryTheWorld() {
        var p=new PortalRecord(UUID.randomUUID(),NaturalEntryPlan.Type.WARPED,4,
                new PortalRecord.Site("minecraft:overworld",0,65,0),42);
        var report=new JsonObject();
        ApoTowerAudit.append(report,null,p);
        assertFalse(report.has("apoTower"));
        p.selectContent(new DungeonCatalog.Choice(4,SPRUCE.spec()));
        assertEquals(SPRUCE,pilot(p));
        ApoTowerAudit.append(report,null,p);
        var data=report.getAsJsonObject("apoTower");
        assertEquals("NOT_READY",data.get("reason").getAsString());
        assertFalse(data.has("observedGems"));
    }

    @Test void usesExpandedBuildingForIndexAndPhysicalPieceForHeight() {
        var piece=new BlockBounds(-38,63,-12,-30,87,-4);
        var building=piece.expand(12);
        var island=new IslandPlan(building,64,8,6,8,IslandPlan.Surface.GRASS);
        var entry=new PortalRecord.Site("dimdoors:dungeon_pockets",island.entryX(),island.entryY(),island.entryZ());
        var d=new PortalRecord.Destination(entry.dimension(),9,island.completeBounds(),entry);
        assertEquals(new BlockPos(-18,64,-8),indexProbe(d));
        assertTrue(matches(d,building,piece));
        assertFalse(matches(d,piece,piece));
        assertFalse(matches(d,building,piece.move(0,1,0)));
        assertFalse(matches(d,building,piece.move(64,0,0)));
        assertFalse(matches(d,building.move(0,0,1),piece));
        var narrow=new PortalRecord.Destination(entry.dimension(),9,
                new BlockBounds(entry.x(),64,-8,entry.x(),65,-8),entry);
        assertThrows(IllegalArgumentException.class,()->indexProbe(narrow));
    }

    @Test void referenceMustStayInsideReservationAndVanillaChunkDistance() {
        var b=new BlockBounds(-160,-20,-1,15,100,31);
        var edge=new ChunkPos(-1,0);
        assertTrue(ApoTowerAudit.validReference(b,edge,new ChunkPos(-9,-1)));
        assertFalse(ApoTowerAudit.validReference(b,edge,new ChunkPos(-10,-1)));
        assertFalse(ApoTowerAudit.validReference(b,edge,new ChunkPos(1,0)));
        assertFalse(ApoTowerAudit.validReference(b,edge,new ChunkPos(-1,2)));
        assertFalse(ApoTowerAudit.validReference(b,edge,new ChunkPos(Integer.MAX_VALUE,0)));
    }

    @Test void missingEmptyDuplicateAndUnavailableStayDistinct() {
        put(1,item("",null));
        put(2,item("",null),item("minecraft:stone",null));
        entities.put(anchors.get(3).anchor(),null);
        var out=inspect();
        assertEquals("MISSING",status(slot(out,0)));
        assertEquals("EMPTY",status(slot(out,1)));
        assertEquals("MULTIPLE",status(slot(out,2)));
        assertEquals("UNAVAILABLE",status(slot(out,3)));
        assertFalse(slot(out,3).has("entitiesAtAnchor"));
        assertEquals(3,out.get("observedAnchors").getAsInt());
        assertEquals("PARTIAL",out.get("coverage").getAsString());
    }

    @Test void readOnlyGemSummaryCanDistinguishTakingOneGemFromLosingTheFrame() {
        var tag=new CompoundTag();
        tag.putString("gem","apotheosis:core/lunar");
        var affix=new CompoundTag();
        affix.putString("rarity","apotheosis:epic");
        tag.put("affix_data",affix);tag.putString("private","do-not-export");
        var copy=tag.copy();
        for(int i=0;i<4;i++)put(i,item("apotheosis:gem",tag));
        var before=inspect();
        assertEquals("OBSERVED",before.get("coverage").getAsString());
        assertEquals(4,before.get("observedGems").getAsInt());
        assertEquals("apotheosis:epic",slot(before,1).get("rarity").getAsString());
        assertEquals("apotheosis:core/lunar",slot(before,1).get("gem").getAsString());
        put(1,item("",null));
        var after=inspect();
        assertEquals(3,after.get("observedGems").getAsInt());
        assertEquals("EMPTY",status(slot(after,1)));
        assertEquals(slot(before,1).get("entity"),slot(after,1).get("entity"));
        assertEquals(slot(before,0),slot(after,0));
        assertEquals(copy,tag);
        assertFalse(before.toString().contains("do-not-export"));
    }

    @Test void wrongDirectionForeignItemAndInvalidDataAreNotGoodGems() {
        put(0,seen(FRAME,Direction.EAST,"minecraft:item_frame","",null));
        put(1,item("minecraft:diamond",null));
        var tag=new CompoundTag();tag.putString("gem","not a resource key");
        put(2,item("apotheosis:gem",tag));
        put(3,seen(FRAME,Direction.NORTH,"minecraft:glow_item_frame","",null));
        var out=inspect();
        assertEquals("MISMATCH",status(slot(out,0)));
        assertEquals("OTHER_ITEM",status(slot(out,1)));
        assertEquals("INCOMPLETE_GEM",status(slot(out,2)));
        assertEquals("MISMATCH",status(slot(out,3)));
        assertEquals(0,out.get("observedGems").getAsInt());
        assertFalse(out.toString().contains("not a resource key"));
    }

    @Test void neverReadMissingWrongOrUnavailableChest() {
        assertEquals("BLOCK_CHANGED",status(inspect().getAsJsonObject("chest")));
        blocks.put(box,"minecraft:chest");
        assertEquals("BLOCK_CHANGED",status(inspect().getAsJsonObject("chest")));
        blocks.put(box,null);
        assertEquals("UNAVAILABLE",status(inspect().getAsJsonObject("chest")));
        assertEquals(0,reads);
        blocks.put(box,"minecraft:trapped_chest");saved=null;
        var out=inspect();
        assertEquals("UNAVAILABLE",status(out.getAsJsonObject("chest")));
        assertEquals("PARTIAL",out.get("coverage").getAsString());
    }

    @Test void pendingLootDoesNotExposeSeedOrInventoryOrPretendToBeEmpty() {
        blocks.put(box,"minecraft:trapped_chest");
        saved.putString("LootTable",ApoTowerLayout.LOOT);
        saved.putLong("LootTableSeed",44556677L);
        var original=saved.copy();
        var chest=inspect().getAsJsonObject("chest");
        assertEquals("TABLE_PENDING",status(chest));
        assertFalse(chest.has("itemCount"));
        assertFalse(chest.toString().contains("44556677"));
        assertEquals(original,saved);
        saved.putString("LootTable","foreign:test");
        assertEquals("OTHER_TABLE",status(inspect().getAsJsonObject("chest")));
    }

    @Test void afterLootOnlyCountsAreReportedAndTrapSitesMayBeUnloaded() {
        blocks.put(box,"minecraft:trapped_chest");
        var list=new ListTag();
        for(byte n:new byte[]{1,7}) {
            var tag=new CompoundTag();tag.putByte("Count",n);tag.putString("id","private:test");list.add(tag);
        }
        saved.put("Items",list);
        blocks.put(box.below(2),null);
        var out=inspect();
        var chest=out.getAsJsonObject("chest");
        assertEquals("NO_TABLE",status(chest));
        assertEquals(2,chest.get("occupiedSlots").getAsInt());
        assertEquals(8,chest.get("itemCount").getAsInt());
        assertFalse(out.toString().contains("private:test"));
        assertEquals("PARTIAL",out.get("coverage").getAsString());
        blocks.put(box.below(2),"minecraft:tnt");
        assertEquals("minecraft:tnt",inspect().getAsJsonArray("trapSites").get(0).getAsJsonObject().get("block").getAsString());
    }
}
