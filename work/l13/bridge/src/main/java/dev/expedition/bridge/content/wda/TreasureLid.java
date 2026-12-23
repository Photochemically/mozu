package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

/** Keep the cage and vault ceiling. Only the obstruction test changes, never menu or loot creation. */
public final class TreasureLid {
    private TreasureLid(){}
    static final String OPENED="expedition_bridge:treasure_lid_v1";
    static final String VAULT=FoundryBudget.ROOT+"treasure";
    private static final String COVER="OriginalCover";

    // Match only reviewed original table/ceiling pairs. An empty stamp explicitly
    // distinguishes an originally clear site from a legacy mine or foundry vault.
    private static final Map<String,String> TABLES=Map.of(
            "minecraft:spawner",MiningSite.TREASURE,
            "minecraft:obsidian",VAULT,
            "minecraft:stone",KayraSite.ROOT+"library_treasure",
            "minecraft:acacia_wood",KayraSite.ROOT+"garden_treasure",
            "minecraft:spruce_planks",KayraSite.ROOT+"normal",
            "minecraft:stripped_warped_hyphae",AviarySite.TREASURE,
            "minecraft:packed_ice",AviarySite.NORMAL,
            "minecraft:ice",AviarySite.NORMAL,
            "minecraft:snow_block",AviarySite.NORMAL);
    static String tableFor(String block){return TABLES.get(block);}
    static boolean eligible(String table){return TABLES.containsValue(table);}
    private static boolean legacy(String table){return MiningSite.TREASURE.equals(table)||VAULT.equals(table);}
    static void record(CompoundTag data,String table,String cover){
        if(eligible(table))data.getCompound(GemLedger.MARK).putString(COVER,table.equals(tableFor(cover))?cover:"");
    }
    static boolean matches(CompoundTag source,String table,String cover){
        if(!table.equals(tableFor(cover)))return false;
        return source.contains(COVER)?cover.equals(source.getString(COVER)):legacy(table);
    }

    static void remember(CompoundTag data,String table){
        var source=data.getCompound(GemLedger.MARK);
        if(source.hasUUID("Portal") && (source.contains(COVER)?table.equals(tableFor(source.getString(COVER)))
                :legacy(table)))data.put(OPENED,source.copy());
    }

    public static boolean accessible(BlockGetter world,BlockPos pos){
        if(!(world instanceof ServerLevel level)||!level.getServer().isSameThread()
                ||!TechSupplies.DIMENSION.equals(level.dimension().location().toString())
                ||!level.hasChunkAt(pos))return false;
        String cover=BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos.above()).getBlock()).toString();
        String table=tableFor(cover);
        if(table==null || !(level.getBlockEntity(pos) instanceof ChestBlockEntity box)
                || box.isRemoved() || !box.getBlockState().is(Blocks.CHEST)
                || box.getBlockState().getValue(ChestBlock.TYPE)!=ChestType.SINGLE)return false;
        var data=box.getPersistentData();
        boolean opened=data.contains(OPENED,10);
        var source=data.getCompound(opened?OPENED:GemLedger.MARK);
        if(!source.hasUUID("Portal") || !matches(source,table,cover))return false;
        var portal=ExpeditionSavedData.get(level.getServer()).get(source.getUUID("Portal"));
        var site=new TechSupplies.Site(pos.getX(),pos.getY(),pos.getZ(),table);
        var saved=level.getDataStorage().get(GemLedger::load,GemLedger.NAME);
        if(saved==null)return false;
        // Saving the NBT reads the unrolled table/seed without unpacking it. Never call getItems here.
        return saved.lid(portal,site,data,opened?null:box.saveWithoutMetadata());
    }
}
