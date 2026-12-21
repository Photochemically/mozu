package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import java.util.*;

/** Check the physical side of the per-dimension file pair without loading or rolling any target. */
public final class ExteriorIntegrity {
    private ExteriorIntegrity(){}
    enum Finding {
        MATCH, UNLOADED, VEHICLE, SPENT, MISSING, CHANGED, CONSUMED, REPLAY, OTHER, ERROR;
        boolean conflict(){return this==MISSING || this==CHANGED || this==CONSUMED || this==REPLAY || this==ERROR;}
    }
    static Finding compare(Entry entry,Site actual,UUID token){
        if(actual==null)return entry.pending()?Finding.MISSING:Finding.OTHER;
        if(entry.pending()){
            if(actual.table().isEmpty())return Finding.CONSUMED;
            return entry.ready(actual,token)?Finding.MATCH:Finding.CHANGED;
        }
        if(!actual.table().isEmpty() && entry.ticket.equals(token))return Finding.REPLAY;
        return actual.table().isEmpty() && entry.site.kind().equals(actual.kind())?Finding.SPENT:Finding.OTHER;
    }
    static Finding inspect(ServerLevel level,Entry entry){
        if(entry.site.kind().equals("cart"))return Finding.VEHICLE;
        try{
            var p=BlockPos.of(Long.parseLong(entry.site.key().substring(2)));
            var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
            if(chunk==null || chunk.getBlockEntityNbt(p)!=null)return Finding.UNLOADED;
            if(!(chunk.getBlockEntities().get(p) instanceof RandomizableContainerBlockEntity box)
                    || box.isRemoved() || !box.getBlockPos().equals(p))return compare(entry,null,null);
            var n=box.saveWithoutMetadata();
            var actual=new Site(level.dimension().location().toString(),ExteriorFill.key(box),ExteriorFill.kind(box),
                    n.getString("LootTable"),n.getLong("LootTableSeed"));
            return compare(entry,actual,ExteriorFill.ticket(box));
        }catch(RuntimeException | LinkageError failure){return Finding.ERROR;}
    }
    // Called inside unpackLootTable after vanilla has established a pending table.
    // An inactive or unsigned unload nonce must never lock a box. Do not use
    // saveWithoutMetadata here: third-party serialization can call unpack again.
    public static boolean replaying(RandomizableContainerBlockEntity box){
        if(!(box.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())return false;
        if(!Cargo.vanilla(level.dimension().location().toString()))return false;
        var tag=box.getPersistentData();
        if(!tag.hasUUID(ExteriorLedger.MARK) && !tag.hasUUID(DetachedSites.MARK))return false;
        var ledger=ExteriorFill.read(level);
        if(ledger==null)return tag.hasUUID(ExteriorLedger.MARK);
        var entry=ledger.get(ExteriorFill.key(box));
        if(entry==null)return tag.hasUUID(ExteriorLedger.MARK);
        if(tag.hasUUID(ExteriorLedger.MARK))return !entry.ready(entry.site,ExteriorFill.ticket(box));
        return entry.detached && !entry.pending() && entry.ticket.equals(ExteriorFill.ticket(box));
    }
    static void requireConsistent(ServerLevel level,ExteriorLedger ledger,String run){
        if(ledger==null)return;
        for(var e:ledger.entries())if(run.equals(e.discovery) && inspect(level,e).conflict())
            throw new IllegalStateException("已加载箱位与账本矛盾，请先用 auto audit 核对，不自动重发");
    }
    private static ExteriorLedger ledger(ServerLevel level){
        var ledger=ExteriorFill.read(level);
        if(ledger==null)ExteriorLedger.requireNew(DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(LevelResource.ROOT)));
        return ledger;
    }
    static String summary(ServerLevel level){
        var l=ledger(level);if(l==null)return "当前维度暂无已签发箱位";
        var counts=new EnumMap<Finding,Integer>(Finding.class);var issues=new ArrayList<String>();
        for(var e:l.entries()){
            var f=inspect(level,e);counts.merge(f,1,Integer::sum);
            if((f.conflict() || e.interrupted) && issues.size()<8)issues.add(e.label()+" "+f+(e.interrupted?" 冻结":""));
        }
        return "只读核对 "+counts+"。未加载与矿车另核。待查样本 "+issues;
    }
    public static JsonArray snapshot(MinecraftServer server){
        var results=new JsonArray();
        for(var level:server.getAllLevels()){
            if(!Cargo.vanilla(level.dimension().location().toString()))continue;
            var l=ledger(level);if(l==null)continue;
            for(var e:l.entries()){
                var row=new JsonObject();row.addProperty("sample",e.label());
                row.addProperty("finding",inspect(level,e).name());results.add(row);
            }
        }
        return results;
    }
}
