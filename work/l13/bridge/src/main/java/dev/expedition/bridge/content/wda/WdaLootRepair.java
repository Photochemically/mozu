package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.BlockBounds;
import dev.expedition.bridge.domain.DungeonSpec;
import dev.expedition.bridge.domain.PortalRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.loot.LootDataType;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import org.dimdev.dimdoors.world.ModDimensions;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.ObjLongConsumer;

/** WDA 2.1.58. Only first-build, actually placed, audited boxes. Never register a global missing ID. */
final class WdaLootRepair {
    private static final String WDA="dungeons_arise:";
    private static final String CHESTS=WDA+"chests/";

    // Same-building substitutes, not recovered originals. Do not grant treasure rolls for obsolete names.
    enum Rule {
        TOWER_BARREL("bandit_towers", "desert_city_small", "barrels",
                "21fed6be91fda7303a0fdf7a7706beb99c06d803ba1be33eac5b986f53d8548f"),
        TOWER_SUPPLY("bandit_towers", "desert_city_medium", "supply",
                "e3aa84a60b1a992f6f5e46bec2650b4ef56643fa5eaf6d58ed124a3977b790e1"),
        TOWER_NORMAL("bandit_towers", "desert_city_big", "normal",
                "fb0596fd3ecc82c3d452f9d34d7cfe7797a8c42e63bae2de5b223efc1422b251"),
        FORT_BARREL("illager_fort", "illager_fortress_small", "barrels",
                "e26d4127677e236c22668482118b965d93ea939b9591104b7c4c15d93d2a76db"),
        HOUSE_NORMAL("mushroom_house", "mushroom_village/mushroom_village_weaponry", "normal",
                "a8c041b7edd6027f876f9153bcc1f55c1922c673170c85502a7e50d100a5f0a9"),
        HOUSE_BARREL("mushroom_house", "mushroom_house/mushroom_house_barrel", "barrels",
                "acd02b23686d5011f19857c84cf97500bf513ebe2a3c3d78d137ba236c86533e");

        final String owner,missing,substitute,block,sha256;
        Rule(String structure,String obsolete,String suffix,String digest) {
            owner=WDA+structure;
            missing=CHESTS+obsolete;
            substitute=CHESTS+structure+"/"+structure+"_"+suffix;
            block=suffix.equals("barrels")?"minecraft:barrel":"minecraft:chest";
            sha256=digest;
        }
        boolean matches(InputStream input) throws IOException {
            var bytes=input.readNBytes(65537);
            if(bytes.length>65536)return false;
            try {return sha256.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));}
            catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        }
    }

    record Site(BlockPos pos,Rule rule) {
        Site move(int x,int y,int z){return new Site(pos.offset(x,y,z),rule);}
    }
    private static final Map<String,List<Site>> LOCAL=Map.of(
            WDA+"bandit_towers/bandit_towers_crossing_0",List.of(new Site(new BlockPos(15,14,4),Rule.TOWER_BARREL)),
            WDA+"bandit_towers/bandit_towers_crossing_1",List.of(new Site(new BlockPos(15,9,13),Rule.TOWER_SUPPLY)),
            WDA+"bandit_towers/bandit_towers_part_0",List.of(new Site(new BlockPos(25,3,18),Rule.TOWER_SUPPLY),
                    new Site(new BlockPos(4,2,16),Rule.TOWER_NORMAL),new Site(new BlockPos(12,2,4),Rule.TOWER_NORMAL)),
            WDA+"illager_fort/illager_fort_part_0",List.of(new Site(new BlockPos(19,17,10),Rule.FORT_BARREL)),
            WDA+"illager_fort/illager_fort_part_1",List.of(new Site(new BlockPos(18,17,11),Rule.FORT_BARREL)),
            WDA+"mushroom_house/mushroom_house_bottom_3",List.of(new Site(new BlockPos(8,1,13),Rule.HOUSE_NORMAL),
                    new Site(new BlockPos(11,1,8),Rule.HOUSE_BARREL)));

    static List<Site> sites(String target,List<WdaTemplatePiece> pieces) {
        Map<BlockPos,Site> unique=new LinkedHashMap<>();
        for(var piece:pieces) {
            if(piece.terrainMatching())continue;
            for(var local:LOCAL.getOrDefault(piece.id(),List.of())) {
                if(!target.equals(local.rule.owner))continue;
                var pos=local.pos.rotate(piece.rotation()).offset(piece.origin());
                if(!contains(piece.bounds(),pos))continue;
                // Ambiguous overlaps are never eligible, even when both pieces carry the same ID.
                if(unique.containsKey(pos))unique.put(pos,null);
                else unique.put(pos,new Site(pos,local.rule));
            }
        }
        return unique.values().stream().filter(Objects::nonNull).toList();
    }

    private static boolean contains(BlockBounds bounds,BlockPos p){return bounds.contains(p.getX(),p.getY(),p.getZ());}

    enum Result { CHANGED_SITE, ORIGINAL_LOADED, ORIGINAL_RESOURCE, SUBSTITUTE_UNAVAILABLE, REPAIRED }
    interface Tables {
        boolean loaded(String id);
        boolean resource(String id);
        boolean audited(Rule rule);
    }

    static Result apply(Rule rule,String block,CompoundTag saved,Tables tables,ObjLongConsumer<String> replace) {
        if(!rule.block.equals(block) || !rule.missing.equals(saved.getString("LootTable")) || saved.contains("Items")
                || (saved.contains("LootTableSeed") && !saved.contains("LootTableSeed",Tag.TAG_LONG)))return Result.CHANGED_SITE;
        if(tables.loaded(rule.missing))return Result.ORIGINAL_LOADED;
        // A raw but unparsed or deliberately disabled pack resource must not be silently bypassed.
        if(tables.resource(rule.missing))return Result.ORIGINAL_RESOURCE;
        if(!tables.audited(rule))return Result.SUBSTITUTE_UNAVAILABLE;
        replace.accept(rule.substitute,saved.getLong("LootTableSeed"));
        return Result.REPAIRED;
    }

    // Cache only the audited substitute bytes for this build and this resource reload.
    private static final class LiveTables implements Tables {
        private final MinecraftServer server;
        private final Map<Rule,Boolean> fingerprints=new EnumMap<>(Rule.class);
        private net.minecraft.server.packs.resources.ResourceManager resources;
        LiveTables(MinecraftServer server){this.server=server;}
        private static ResourceLocation file(String id) {
            var key=ResourceLocation.parse(id);
            return ResourceLocation.fromNamespaceAndPath(key.getNamespace(),"loot_tables/"+key.getPath()+".json");
        }
        public boolean loaded(String id) {
            // getLootTable returns EMPTY for absent IDs. A registered empty table counts as present.
            return server.getLootData().getElement(LootDataType.TABLE,ResourceLocation.parse(id))!=null;
        }
        public boolean resource(String id){return server.getResourceManager().getResource(file(id)).isPresent();}
        public boolean audited(Rule rule) {
            var key=ResourceLocation.parse(rule.substitute);
            var table=server.getLootData().getElement(LootDataType.TABLE,key);
            if(table==null || table==LootTable.EMPTY || !key.equals(table.getLootTableId())
                    || table.getParamSet()!=LootContextParamSets.CHEST)return false;
            if(resources!=server.getResourceManager()) {
                resources=server.getResourceManager();
                fingerprints.clear();
            }
            return fingerprints.computeIfAbsent(rule,this::verified);
        }
        private boolean verified(Rule rule) {
            var file=resources.getResource(file(rule.substitute));
            if(file.isEmpty())return false;
            try(var input=file.get().open()){return rule.matches(input);}
            catch(IOException e){return false;}
        }
    }

    private final Map<BlockPos,Site> expected=new HashMap<>();
    private final Map<Long,List<Site>> byChunk=new HashMap<>();
    private final Map<Result,Integer> counts=new EnumMap<>(Result.class);
    private final Tables tables;

    WdaLootRepair(List<Site> sites,BlockBounds bounds,Tables tables) {
        this.tables=tables;
        for(var site:sites)if(contains(bounds,site.pos))expected.put(site.pos,site);
    }

    static boolean eligible(PortalRecord portal,String target,String dimension) {
        return portal.phase()==PortalRecord.Phase.GENERATING && portal.destination()!=null
                && dimension.equals(portal.destination().dimension())
                && portal.selection()!=null && portal.selection().content().provider()==DungeonSpec.Provider.WDA
                && target.equals(portal.structureId()) && target.equals(portal.selection().content().target());
    }

    static WdaLootRepair begin(ServerLevel world,PortalRecord portal,WdaStructurePlan plan) {
        if(plan.lootSites().isEmpty() || !world.dimension().equals(ModDimensions.DUNGEON)
                || !eligible(portal,plan.id().toString(),world.dimension().location().toString()))return null;
        return new WdaLootRepair(plan.lootSites(),portal.destination().bounds(),new LiveTables(world.getServer()));
    }
    void placed(BlockPos pos) {
        var site=expected.remove(pos);
        if(site!=null)byChunk.computeIfAbsent(ChunkPos.asLong(pos),k->new ArrayList<>()).add(site);
    }
    List<Site> take(long chunk) {
        var selected=byChunk.remove(chunk);
        return selected==null?List.of():selected;
    }

    // INDEX runs after the native route/device checks. Do not open, replace or scan inventories.
    void index(LevelChunk chunk,UUID instance) {
        for(var site:take(chunk.getPos().toLong())) {
            var state=chunk.getBlockState(site.pos);
            String block=state.is(Blocks.BARREL)?"minecraft:barrel":
                    state.is(Blocks.CHEST) && state.getValue(ChestBlock.TYPE)==ChestType.SINGLE?"minecraft:chest":"";
            var result=Result.CHANGED_SITE;
            if(site.rule.block.equals(block) && chunk.getBlockEntity(site.pos) instanceof RandomizableContainerBlockEntity box
                    && !box.isRemoved() && site.pos.equals(box.getBlockPos())) {
                result=apply(site.rule,block,box.saveWithoutMetadata(),tables,
                        (table,seed)->box.setLootTable(ResourceLocation.parse(table),seed));
                // setLootTable only assigns the ID and seed. INDEX has already marked this chunk unsaved.
            }
            counts.merge(result,1,Integer::sum);
            ExpeditionBridge.LOGGER.info("WDA loot site {} {} {} candidate={} result={}",
                    instance,site.pos,site.rule.missing,site.rule.substitute,result);
        }
    }
    void finish(UUID instance) {
        ExpeditionBridge.LOGGER.info("WDA loot repair {} notWritten={} notIndexed={} results={}",instance,
                expected.size(),byChunk.values().stream().mapToInt(List::size).sum(),counts);
    }
}
