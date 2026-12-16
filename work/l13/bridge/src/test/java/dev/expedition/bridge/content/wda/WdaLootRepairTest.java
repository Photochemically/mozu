package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;

import static dev.expedition.bridge.content.wda.WdaLootRepair.*;
import static dev.expedition.bridge.content.wda.WdaTemplateFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class WdaLootRepairTest {
    @Test void threeDefaultGatesSelectAnAffectedStartUsingNativePoolOrderAndWeights() throws Exception {
        try(var zip=new ZipFile(JAR.toFile())) {
            var targets=Map.of("loot_house_i","mushroom_house_bottom_3","loot_fort_ii","illager_fort_part_0",
                    "loot_towers_iii","bandit_towers_crossing_0");
            for(var entry:targets.entrySet()) {
                var fixture=AcceptanceFixtures.all().stream().filter(f->f.id().equals(entry.getKey())).findFirst().orElseThrow();
                var record=fixture.record(new PortalRecord.Site("minecraft:overworld",3,64,0),fixture.defaultSeed());
                var owner=record.selection().content().target();
                var group=owner.split(":")[1];
                var structure=json(zip,"data/dungeons_arise/worldgen/structure/"+group+".json");
                assertEquals("minecraft:jigsaw",structure.get("type").getAsString());
                assertTrue(structure.getAsJsonObject("start_height").has("absolute"));
                var startPool=structure.get("start_pool").getAsString().split(":")[1];
                var pool=json(zip,"data/dungeons_arise/worldgen/template_pool/"+startPool+".json");
                var weighted=new ArrayList<String>();
                for(var item:pool.getAsJsonArray("elements")) {
                    var e=item.getAsJsonObject();
                    var location=e.getAsJsonObject("element").get("location").getAsString();
                    weighted.addAll(Collections.nCopies(e.get("weight").getAsInt(),location));
                }
                // Constant height, structure chunk (0,0). Rotation is consumed before the root draw.
                var random=new net.minecraft.world.level.levelgen.WorldgenRandom(
                        new net.minecraft.world.level.levelgen.LegacyRandomSource(0));
                random.setLargeFeatureSeed(record.seed(),0,0);
                var rotation=Rotation.getRandom(random);
                String picked=weighted.get(random.nextInt(weighted.size()));
                assertEquals(owner+"/"+entry.getValue(),picked);
                var root=templates(group).values().stream().filter(t->t.resource().equals(picked)).findFirst().orElseThrow();
                assertFalse(sites(owner,List.of(new Placed(root,BlockPos.ZERO,rotation).piece())).isEmpty());
            }
        }
    }

    private record Lookup(boolean original,boolean raw,boolean safe) implements Tables {
        public boolean loaded(String id){return original;}
        public boolean resource(String id){return raw;}
        public boolean audited(Rule rule){return safe;}
    }
    private static final Tables ABSENT=new Lookup(false,false,true);
    private static String path(String id){return "data/"+id.replace(":","/loot_tables/")+".json";}
    private static CompoundTag saved(Rule rule) {
        var n=new CompoundTag();
        n.putString("LootTable",rule.missing);
        return n;
    }

    @Test void allActiveSitesMatchRealNbtAndAllFourRotationsAfterRelocation() throws Exception {
        var seen=EnumSet.noneOf(Rule.class);
        int positions=0;
        for(var group:Map.of("bandit_towers",5,"illager_fort",2,"mushroom_house",2).entrySet()) {
            var target="dungeons_arise:"+group.getKey();
            var templates=templates(group.getKey());
            try(var zip=new ZipFile(JAR.toFile())) {
                for(var rotation:Rotation.values()) {
                    int count=0;
                    for(var t:templates.values()) {
                        var placed=new Placed(t,new BlockPos(-113,91,221),rotation);
                        var expected=new HashMap<BlockPos,Rule>();
                        for(var block:t.blocks()) {
                            String id=block.data().getString("LootTable");
                            if(!id.startsWith("dungeons_arise:") || zip.getEntry(path(id))!=null)continue;
                            var rule=Arrays.stream(Rule.values()).filter(r->r.missing.equals(id)).findFirst().orElseThrow();
                            assertEquals(target,rule.owner);
                            assertEquals(rule.block,block.id());
                            if(block.id().equals("minecraft:chest"))assertEquals("single",block.props().getString("type"));
                            assertFalse(t.pools().isEmpty());
                            assertFalse(block.data().contains("Items"));
                            assertNull(expected.put(placed.at(block.pos()).offset(357,-5,-1004),rule));
                            seen.add(rule);
                        }
                        for(var local:sites(target,List.of(placed.piece()))) {
                            var site=local.move(357,-5,-1004);
                            assertEquals(expected.remove(site.pos()),site.rule(),t.resource());
                            count++;
                        }
                        assertTrue(expected.isEmpty(),t.resource());
                    }
                    assertEquals(group.getValue().intValue(),count);
                    positions+=count;
                }
            }
        }
        assertEquals(36,positions);
        assertEquals(EnumSet.allOf(Rule.class),seen);
    }

    @Test void onlyPinnedSameBuildingTablesNoTreasureOrNewSupplyPilotEligibility() throws Exception {
        assertEquals(HASH,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(JAR))));
        try(var zip=new ZipFile(JAR.toFile())) {
            for(var r:Rule.values()) {
                assertNull(zip.getEntry(path(r.missing)));
                var name=path(r.substitute);
                var root=json(zip,name);
                assertEquals("minecraft:chest",root.get("type").getAsString());
                assertFalse(root.getAsJsonArray("pools").isEmpty());
                assertTrue(r.substitute.startsWith("dungeons_arise:chests/"+r.owner.split(":")[1]+"/"));
                assertFalse(r.substitute.endsWith("_treasure"));
                assertFalse(TechSupplies.eligible(r.owner,r.substitute));
                try(var in=zip.getInputStream(zip.getEntry(name))){assertTrue(r.matches(in),name);}
                assertFalse(r.matches(new ByteArrayInputStream("{}".getBytes())));
                assertFalse(r.matches(new ByteArrayInputStream(new byte[65537])));
            }
        }
    }

    @Test void neverBorrowLocationsFromForeignProjectedAmbiguousOrOutOfBoundsPieces() {
        var t=Rule.HOUSE_NORMAL.owner;
        var id=t+"/mushroom_house_bottom_3";
        var p=new WdaTemplatePiece(id,BlockPos.ZERO,Rotation.NONE,new BlockBounds(0,0,0,33,33,33),false);
        assertEquals(2,sites(t,List.of(p)).size());
        assertTrue(sites(t,List.of(p,p,p)).isEmpty());
        assertTrue(sites(Rule.FORT_BARREL.owner,List.of(p)).isEmpty());
        assertTrue(sites(t,List.of(new WdaTemplatePiece(id,p.origin(),p.rotation(),p.bounds(),true))).isEmpty());
        assertTrue(sites(t,List.of(new WdaTemplatePiece(id,p.origin(),p.rotation(),new BlockBounds(0,0,0,7,8,9),false))).isEmpty());
        assertTrue(sites(t,List.of(new WdaTemplatePiece(id+"_extra",p.origin(),p.rotation(),p.bounds(),false))).isEmpty());
    }

    @Test void onlyActualWritesInReservationAndCorrectChunkConsumedOnce() {
        var a=new Site(new BlockPos(-1,20,-17),Rule.TOWER_NORMAL);
        var b=a.move(1,0,1);
        var c=b.move(1,0,0);
        var outside=c.move(20,0,0);
        var repair=new WdaLootRepair(List.of(a,b,c,outside),new BlockBounds(-10,0,-22,10,32,2),ABSENT);
        var mutable=a.pos().mutable();
        repair.placed(mutable);repair.placed(a.pos());repair.placed(outside.pos());
        mutable.set(b.pos());repair.placed(mutable);mutable.set(c.pos());
        assertTrue(repair.take(ChunkPos.asLong(1,-1)).isEmpty());
        assertEquals(List.of(b),repair.take(ChunkPos.asLong(0,-1)));
        assertEquals(List.of(a),repair.take(ChunkPos.asLong(-1,-2)));
        repair.placed(a.pos());
        assertTrue(repair.take(ChunkPos.asLong(-1,-2)).isEmpty());
    }

    @Test void explicitOriginalAndEvenUnparsedOverridesWinAndInvalidSubstitutesAreSkipped() {
        for(var rule:Rule.values()) {
            for(boolean raw:List.of(false,true)) {
                assertEquals(Result.ORIGINAL_LOADED,apply(rule,rule.block,saved(rule),new Lookup(true,raw,true),(id,seed)->fail()));
            }
            assertEquals(Result.ORIGINAL_RESOURCE,apply(rule,rule.block,saved(rule),new Lookup(false,true,true),(id,seed)->fail()));
            assertEquals(Result.SUBSTITUTE_UNAVAILABLE,apply(rule,rule.block,saved(rule),new Lookup(false,false,false),(id,seed)->fail()));
        }
    }

    @Test void noOpenedBoxChangedIdWrongBlockOrMalformedSeedIsRepaired() {
        var r=Rule.HOUSE_NORMAL;
        var n=saved(r);
        assertEquals(Result.CHANGED_SITE,apply(r,"minecraft:barrel",n,ABSENT,(id,seed)->fail()));
        n.putLong("LootTableSeed",23);
        n.put("Items",new ListTag());
        assertEquals(Result.CHANGED_SITE,apply(r,r.block,n,ABSENT,(id,seed)->fail()));
        n.remove("Items");n.putInt("LootTableSeed",29);
        assertEquals(Result.CHANGED_SITE,apply(r,r.block,n,ABSENT,(id,seed)->fail()));
        n.remove("LootTableSeed");n.remove("LootTable");
        assertEquals(Result.CHANGED_SITE,apply(r,r.block,n,ABSENT,(id,seed)->fail()));
        n.putString("LootTable",Rule.TOWER_NORMAL.missing);
        assertEquals(Result.CHANGED_SITE,apply(r,r.block,n,ABSENT,(id,seed)->fail()));
    }

    @Test void keepsSeedAndNeverReissuesAfterSaveOrOpening() throws Exception {
        for(var r:Rule.values())for(long before:new long[]{0,Long.MIN_VALUE,7088123490234L}) {
            var n=saved(r);
            if(before!=0)n.putLong("LootTableSeed",before);
            n.putString("Other","untouched");
            assertEquals(Result.REPAIRED,apply(r,r.block,n,ABSENT,(id,seed)->{
                assertEquals(before,seed);
                n.putString("LootTable",id);
                if(seed!=0)n.putLong("LootTableSeed",seed);
            }));
            var out=new ByteArrayOutputStream();
            NbtIo.writeCompressed(n,out);
            var reloaded=NbtIo.readCompressed(new ByteArrayInputStream(out.toByteArray()));
            assertEquals(r.substitute,reloaded.getString("LootTable"));
            assertEquals(before,reloaded.getLong("LootTableSeed"));
            assertEquals("untouched",reloaded.getString("Other"));
            assertEquals(Result.CHANGED_SITE,apply(r,r.block,reloaded,ABSENT,(id,seed)->fail()));
            reloaded.remove("LootTable");
            assertEquals(Result.CHANGED_SITE,apply(r,r.block,reloaded,ABSENT,(id,seed)->fail()));
        }
    }

    @Test void onlyThePinnedGeneratingInstanceCanStart() {
        String t=Rule.TOWER_NORMAL.owner,dim=TechSupplies.DIMENSION;
        var p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,2,
                new PortalRecord.Site("minecraft:overworld",1,64,1),20261104);
        var spec=new DungeonSpec("expedition_bridge:bandit_towers",DungeonSpec.Provider.WDA,
                t,Set.of(2),1,new DungeonSpec.Environment(96,8,6,24,IslandPlan.Surface.GRASS),2);
        p.selectContent(new DungeonCatalog.Choice(2,spec));
        p.reserve(t,new PortalRecord.Destination(dim,9,new BlockBounds(-10,0,-10,20,120,20),
                new PortalRecord.Site(dim,1,64,1)));
        assertFalse(eligible(p,t,dim));
        p.generationStarted();
        assertTrue(eligible(p,t,dim));
        assertFalse(eligible(p,t,"minecraft:overworld"));
        assertFalse(eligible(p,Rule.FORT_BARREL.owner,dim));
        p.generationComplete();
        assertFalse(eligible(p,t,dim));
    }
}
