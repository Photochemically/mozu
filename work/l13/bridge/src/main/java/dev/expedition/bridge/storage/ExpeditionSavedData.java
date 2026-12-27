package dev.expedition.bridge.storage;

import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.domain.SourceDimensions;
import dev.expedition.bridge.domain.TravelLedger;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.city.RoofBook;
import dev.expedition.bridge.city.RoofCoverage;
import dev.expedition.bridge.domain.EntranceIndex;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

public final class ExpeditionSavedData extends SavedData {
    public static final int SCHEMA=8;
    static final String NAME="expedition_bridge";
    // Keep existing worlds on v7 until a distinct door would otherwise be mistaken for its tier.
    private boolean typedDoors;
    // Local observation only. Not serialized: a second export from the same load is not a reload test.
    private final UUID loadId=UUID.randomUUID();
    public UUID loadId(){return loadId;}
    public int saveSchema(){return typedDoors?SCHEMA:7;}
    private final Map<UUID,PortalRecord> records=new LinkedHashMap<>();
    private final Map<PortalRecord.Site,UUID> entrances=new HashMap<>();
    private final EntranceIndex index=new EntranceIndex();
    public boolean nearby(String dimension,int x,int z,int distance){return index.nearby(dimension,x,z,distance);}
    private final TravelLedger travel=new TravelLedger();
    private final Map<String,NaturalEntryPlan.Policy> naturalPolicies=new LinkedHashMap<>();
    private final Set<UUID> naturalAttempts=new LinkedHashSet<>();
    private final RoofBook roofs=new RoofBook(this::setDirty);
    public RoofBook roofs(){return roofs;}
    private final RoofCoverage coverage=new RoofCoverage(this::setDirty);
    public RoofCoverage roofCoverage(){return coverage;}
    /** Pending natural-entrance chunks, keyed per dimension so identical chunk positions never collide. */
    public record PendingChunk(String dimension,long chunk) {}
    private final Set<PendingChunk> pendingNaturalChunks=new LinkedHashSet<>();
    public void visitNearby(String dimension,int x,int z,int distance,java.util.function.Predicate<PortalRecord> stop){
        index.anyNearby(dimension,x,z,distance,site->stop.test(at(site)));
    }
    public TravelLedger travel(){return travel;}
    public NaturalEntryPlan.Policy naturalPolicy(){return naturalPolicy(SourceDimensions.OVERWORLD);}
    public NaturalEntryPlan.Policy naturalPolicy(String dimension){return naturalPolicies.get(dimension);}
    public NaturalEntryPlan.Policy initializeNaturalPolicy(NaturalEntryPlan.Policy configured) {
        return initializeNaturalPolicy(SourceDimensions.OVERWORLD,configured);
    }
    public NaturalEntryPlan.Policy initializeNaturalPolicy(String dimension,NaturalEntryPlan.Policy configured) {
        if(configured.settlements()&&!SourceDimensions.OVERWORLD.equals(dimension))
            throw new IllegalArgumentException("Only the overworld supports settlement layouts");
        var pinned=naturalPolicies.get(dimension);
        if(pinned==null){naturalPolicies.put(dimension,Objects.requireNonNull(configured));setDirty();}
        return naturalPolicies.get(dimension);
    }
    public boolean naturalAttempted(UUID id){return naturalAttempts.contains(id);}
    public void recordNaturalAttempt(UUID id){if(naturalAttempts.add(Objects.requireNonNull(id)))setDirty();}
    public boolean naturalPending(long chunk){return naturalPending(SourceDimensions.OVERWORLD,chunk);}
    public boolean naturalPending(String dimension,long chunk){return pendingNaturalChunks.contains(new PendingChunk(dimension,chunk));}
    public void naturalPending(long chunk,boolean pending){naturalPending(SourceDimensions.OVERWORLD,chunk,pending);}
    public void naturalPending(String dimension,long chunk,boolean pending) {
        if(!pending&&SourceDimensions.OVERWORLD.equals(dimension))coverage.finish(chunk);
        if(pending?pendingNaturalChunks.add(new PendingChunk(dimension,chunk)):pendingNaturalChunks.remove(new PendingChunk(dimension,chunk)))setDirty();
    }

    /** Visual sampling must not create a ledger in a world without entrances. */
    public static ExpeditionSavedData existing(MinecraftServer server) {
        if(!server.isSameThread())throw new IllegalStateException("Portal state accessed off the server thread");
        return server.overworld().getDataStorage().get(ExpeditionSavedData::load,NAME);
    }
    public static ExpeditionSavedData get(MinecraftServer server) {
        if(!server.isSameThread())throw new IllegalStateException("Portal state accessed off the server thread");
        var storage=server.overworld().getDataStorage();
        var loaded=storage.get(ExpeditionSavedData::load,NAME);
        if(loaded!=null)return loaded;
        // DimensionDataStorage also reports null on decompression / parse errors.
        // Never let computeIfAbsent replace an unreadable world ledger with an empty one.
        return storage.computeIfAbsent(ExpeditionSavedData::load,()->createIfAbsent(
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)),NAME);
    }
    static ExpeditionSavedData createIfAbsent(java.nio.file.Path root) {
        var file=root.resolve("data").resolve(NAME+".dat");
        if(!java.nio.file.Files.notExists(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IllegalStateException("探索账本存在或无法确认文件状态，已拒绝覆盖。请保留存档并检查之前的读取错误。");
        return new ExpeditionSavedData();
    }
    /** Vanilla's regular save path must preserve the same atomicity as pre-teleport writes. */
    @Override public void save(java.io.File file) {
        if(!isDirty())return;
        try { PortalCheckpoint.store(this,file.toPath(),net.minecraft.SharedConstants.getCurrentVersion().getDataVersion().getVersion()); }
        catch(java.io.IOException failure){
            dev.expedition.bridge.ExpeditionBridge.LOGGER.error("Cannot replace exploration ledger, keeping dirty for retry",failure);
        }
    }
    private static void checkList(CompoundTag tag,String key) {
        if(tag.contains(key) && (!(tag.get(key) instanceof ListTag list)
                || (!list.isEmpty() && list.getElementType()!=Tag.TAG_COMPOUND)))
            throw new IllegalArgumentException("Invalid saved "+key+" list");
    }
    public static ExpeditionSavedData load(CompoundTag tag) {
        if(!tag.contains("Schema",Tag.TAG_INT))throw new IllegalStateException("Missing or invalid expedition save version");
        int schema=tag.getInt("Schema");
        if(schema<1 || schema>SCHEMA)throw new IllegalStateException("Unsupported expedition save schema; refusing to discard portal state");
        var data=new ExpeditionSavedData();
        data.typedDoors=schema>=8;
        if(schema>=7)for(String name:List.of("Portals","Travel","NaturalPolicies","NaturalAttempts","PendingChunks"))
            if(!tag.contains(name))throw new IllegalArgumentException("Missing "+name+" ledger");
        checkList(tag,"Portals");
        if(schema>=2)checkList(tag,"Travel");
        for(Tag child:tag.getList("Portals",Tag.TAG_COMPOUND)) {
            if(data.typedDoors!=((CompoundTag)child).contains("DoorType"))
                throw new IllegalArgumentException("Missing or unexpected saved door type");
            if(schema>=6 && !((CompoundTag)child).contains("ProtectedBlocks"))
                throw new IllegalArgumentException("Missing saved block protection; refusing to discard it");
            var saved=(CompoundTag)child;
            for(var name:List.of("Participants","ReturnAnchors","Exits","InternalLinks")){
                if(schema>=7&&!saved.contains(name))throw new IllegalArgumentException("Missing "+name);
                checkList(saved,name);
            }
            if(schema>=7&&(!saved.contains("Attempts",Tag.TAG_INT)||!saved.contains("Tier",Tag.TAG_INT)))
                throw new IllegalArgumentException("Missing attempt count or tier");
            if(schema>=7&&(!saved.contains("HasArrived",Tag.TAG_BYTE)||!saved.contains("Seed",Tag.TAG_LONG)
                    ||!saved.contains("DefeatedBosses",Tag.TAG_LIST)))
                throw new IllegalArgumentException("Missing visit history, boss history or instance seed");
            PortalRecord record=PortalNbt.read(saved,schema<7);
            record.recoverInterruptedGeneration(); data.add(record);
        }
        if(schema>=2)for(Tag child:tag.getList("Travel",Tag.TAG_COMPOUND)) {
            var trip=(CompoundTag)child;
            var portal=data.get(trip.getUUID("Portal"));
            if(portal==null)throw new IllegalArgumentException("Transit references missing portal");
            var op=TravelNbt.read(trip,schema<7 && SourceDimensions.OVERWORLD.equals(portal.entrance().dimension()));
            data.travel.restore(op);
        }
        if(schema>=7) {
            checkList(tag,"NaturalPolicies");
            if(tag.contains("NaturalPolicies",Tag.TAG_LIST)) {
                for(Tag child:tag.getList("NaturalPolicies",Tag.TAG_COMPOUND)) {
                    var policy=(CompoundTag)child;
                    String dimension=policy.getString("Dimension");
                    var layout=NaturalEntryNbt.read(policy.getCompound("Policy"));
                    if(!SourceDimensions.isManagedEntrance(dimension) || layout.settlements()&&!SourceDimensions.OVERWORLD.equals(dimension)
                            || data.naturalPolicies.putIfAbsent(dimension,layout)!=null)
                        throw new IllegalArgumentException("Duplicate or invalid saved natural policy");
                }
            }
        } else if(schema>=4 && tag.contains("NaturalPolicy",Tag.TAG_COMPOUND)) {
            data.naturalPolicies.put(SourceDimensions.OVERWORLD,NaturalEntryNbt.read(tag.getCompound("NaturalPolicy")));
        }
        if(schema>=4)checkList(tag,"NaturalAttempts");
        if(schema>=4)for(Tag child:tag.getList("NaturalAttempts",Tag.TAG_COMPOUND)) {
            UUID id=((CompoundTag)child).getUUID("Id");
            if(!data.naturalAttempts.add(id))throw new IllegalArgumentException("Duplicate natural entry attempt");
        }
        if(!data.naturalAttempts.isEmpty() && data.naturalPolicies.isEmpty())throw new IllegalArgumentException("Natural attempts without pinned policy");
        if(schema>=7) {
            checkList(tag,"PendingChunks");
            if(tag.contains("PendingChunks",Tag.TAG_LIST)) {
                for(Tag child:tag.getList("PendingChunks",Tag.TAG_COMPOUND)) {
                    var pending=(CompoundTag)child;
                    String dimension=pending.getString("Dimension");
                    if(!pending.contains("Chunk",Tag.TAG_LONG) || !SourceDimensions.isManagedEntrance(dimension) || !data.pendingNaturalChunks.add(new PendingChunk(dimension,pending.getLong("Chunk"))))
                        throw new IllegalArgumentException("Duplicate or invalid saved pending chunk");
                }
            }
        } else if(schema>=4) {
            // Legacy single-dimension pending list is interpreted as overworld chunks.
            for(long chunk:tag.getLongArray("PendingNaturalChunks"))data.pendingNaturalChunks.add(new PendingChunk(SourceDimensions.OVERWORLD,chunk));
        }
        for(var pending:data.pendingNaturalChunks)
            if(data.naturalPolicies.get(pending.dimension())==null)throw new IllegalArgumentException("Pending natural chunks without pinned policy for "+pending.dimension());
        data.roofs.read(tag);
        data.coverage.read(tag,data.naturalPolicy()==null?0:data.naturalPolicy().minDistance(),
                data.pendingNaturalChunks.stream().filter(p->SourceDimensions.OVERWORLD.equals(p.dimension())).mapToLong(PendingChunk::chunk));
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag) {
        tag.putInt("Schema",saveSchema());ListTag list=new ListTag();records.values().forEach(r->list.add(PortalNbt.write(r,typedDoors)));tag.put("Portals",list);
        ListTag operations=new ListTag();travel.operations().forEach(op->operations.add(TravelNbt.write(op)));tag.put("Travel",operations);
        ListTag policies=new ListTag();naturalPolicies.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->{
            var t=new CompoundTag();t.putString("Dimension",entry.getKey());t.put("Policy",NaturalEntryNbt.write(entry.getValue()));policies.add(t);
        });
        tag.put("NaturalPolicies",policies);
        ListTag attempts=new ListTag();naturalAttempts.forEach(id->{var t=new CompoundTag();t.putUUID("Id",id);attempts.add(t);});
        tag.put("NaturalAttempts",attempts);
        ListTag pending=new ListTag();pendingNaturalChunks.stream().sorted(Comparator.comparing(PendingChunk::dimension).thenComparingLong(PendingChunk::chunk))
                .forEach(entry->{var t=new CompoundTag();t.putString("Dimension",entry.dimension());t.putLong("Chunk",entry.chunk());pending.add(t);});
        tag.put("PendingChunks",pending);
        roofs.write(tag);
        coverage.write(tag);
        return tag;
    }
    public void add(PortalRecord record) {
        if(records.containsKey(record.id())||entrances.containsKey(record.entrance()))throw new IllegalArgumentException("Duplicate portal identity or entrance");
        if(record.door().exclusive())typedDoors=true;
        records.put(record.id(),record);entrances.put(record.entrance(),record.id());
        index.add(record.entrance());setDirty();
    }
    public PortalRecord get(UUID id) { return records.get(id); }
    public PortalRecord at(PortalRecord.Site site) { return records.get(entrances.get(site)); }
    public boolean hasRecords(){return !records.isEmpty();}
    // Use the same add/load index as natural entrance spacing. No negative
    // cache: new devices and closing transitions take effect in this write.
    public PortalRecord protectedEntrance(String dimension,int x,int y,int z){
        if(!index.hasBucket(dimension,x,z))return null;
        for(int dy=-1;dy<=1;dy++){
            var record=at(new PortalRecord.Site(dimension,x,y+dy,z));
            if(record!=null&&record.phase()!=PortalRecord.Phase.CLOSED)return record;
        }
        return null;
    }
    public Collection<PortalRecord> records() { return Collections.unmodifiableCollection(records.values()); }
}
