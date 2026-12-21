package dev.expedition.bridge.content.wda;

import java.nio.file.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

/** One resumable observation per dimension, separate from the authoritative signed ledger. */
final class DiscoveryJournal extends SavedData {
    static final String NAME="expedition_discovery_v1";
    private BuildingDiscovery run;

    static DiscoveryJournal open(ServerLevel level,boolean create){
        var storage=level.getDataStorage();
        var db=storage.get(DiscoveryJournal::load,NAME);
        if(db==null){
            var root=level.getServer().getWorldPath(LevelResource.ROOT);
            requireNew(DimensionType.getStorageFolder(level.dimension(),root));
            if(!create)return null;
            db=storage.computeIfAbsent(DiscoveryJournal::load,DiscoveryJournal::new,NAME);
        }
        db.requireHost(level.dimension().location().toString());
        return db;
    }
    static void requireNew(Path root){
        var file=root.resolve("data").resolve(NAME+".dat");
        if(!Files.notExists(file,LinkOption.NOFOLLOW_LINKS))
            throw new IllegalStateException("已有发现记录但无法读取，拒绝覆盖，请检查存档");
    }
    void requireHost(String host){
        if(run!=null && !run.host.equals(host))throw new IllegalStateException("观测维度不符");
    }
    BuildingDiscovery unfinished(){return run!=null && run.running()?run:null;}
    void start(BuildingDiscovery next){
        if(unfinished()!=null)throw new IllegalStateException("此维度有未完成观测，请先续办或停止");
        run=next;run.onChange(this::setDirty);setDirty();
    }
    static DiscoveryJournal load(CompoundTag n){
        var db=new DiscoveryJournal();
        if(n.getInt("Version")!=1 && n.getInt("Version")!=2 && n.getInt("Version")!=3 && n.getInt("Version")!=4 && n.getInt("Version")!=5)throw new IllegalArgumentException("Unknown discovery version");
        if(n.contains("Observation"))db.start(BuildingDiscovery.restore(n.getCompound("Observation")));
        if(!db.save(new CompoundTag()).equals(n))throw new IllegalArgumentException("Invalid discovery data");
        db.setDirty(false);
        return db;
    }
    @Override public CompoundTag save(CompoundTag n){
        n.putInt("Version",unfinished()==null?1:run.scale>0?run.scale+1:run.witnessed?2:1);
        if(unfinished()!=null){
            n.put("Observation",run.checkpoint());
            if(run.witnessed)n.putInt("ReceiptCount",run.rewards.receipts.size());
        }
        return n;
    }
}
