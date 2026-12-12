package dev.expedition.bridge.worldgen;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.NaturalEntranceFactory;
import dev.expedition.bridge.storage.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.*;
import java.util.concurrent.*;

/**
 * New full chunks only; pending candidates survive unload, consumed attempts never regenerate after restart.
 * The overworld keeps its original per-tick pacing; nether and end run their own per-dimension queues,
 * plans and pinned policies with the same rules.
 */
public final class NaturalEntryEvents {
    private record Observed(long chunk,boolean fresh){}
    private static final List<String> DIMENSIONS=List.of(SourceDimensions.OVERWORLD,SourceDimensions.NETHER,SourceDimensions.END);
    private final Map<MinecraftServer,Map<String,ConcurrentLinkedQueue<Observed>>> observed=new ConcurrentHashMap<>();
    private final Map<MinecraftServer,Map<String,LinkedHashSet<Long>>> queues=new IdentityHashMap<>();
    private final Set<Key> initialized=new HashSet<>();
    private record Key(MinecraftServer server,String dimension){}

    @SubscribeEvent public void starting(ServerAboutToStartEvent event) {
        if(!NaturalEntryConfig.enabled())return;
        NaturalEntryConfig.policy();NaturalEntranceFactory.validateBlocks();
        if(!DungeonCatalogLoader.current().enabled())throw new IllegalStateException("Natural entrances require a complete enabled dungeon catalog; refusing a partially enabled world");
    }
    @SubscribeEvent public void loaded(ChunkEvent.Load event) {
        if(!NaturalEntryConfig.enabled() || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getChunk() instanceof LevelChunk chunk))return;
        var dimension=level.dimension().location().toString();
        if(!SourceDimensions.isManagedEntrance(dimension))return;
        // Forge warns that chunks may not be FULL here. No world queries, SavedData access, writes or chunk references retained.
        observed.computeIfAbsent(level.getServer(),s->new ConcurrentHashMap<>())
                .computeIfAbsent(dimension,d->new ConcurrentLinkedQueue<>())
                .add(new Observed(chunk.getPos().toLong(),event.isNewChunk()));
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || !NaturalEntryConfig.enabled())return;
        var server=event.getServer();
        for(var dimension:DIMENSIONS) {
            if(!process(server,dimension))return;
        }
    }
    private boolean process(MinecraftServer server,String dimension) {
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(dimension)));
        if(level==null)return true;
        var data=ExpeditionSavedData.get(server);
        var policy=data.initializeNaturalPolicy(dimension,NaturalEntryConfig.policy(dimension));
        var plan=new NaturalEntryPlan(level.getSeed(),policy,dimension);
        if(initialized.add(new Key(server,dimension)) && !policy.equals(NaturalEntryConfig.policy(dimension)))
            ExpeditionBridge.LOGGER.warn("This save keeps its pinned natural entrance layout for {}; changed config applies to fresh worlds only",dimension);
        var incoming=observed.getOrDefault(server,Map.of()).get(dimension);
        var dimensionQueues=queues.computeIfAbsent(server,s->new LinkedHashMap<>());
        if(incoming!=null)for(int i=0;i<64;i++) {
            var load=incoming.poll();if(load==null)break;
            int x=ChunkPos.getX(load.chunk()),z=ChunkPos.getZ(load.chunk());
            if(load.fresh() && !plan.chunk(x,z).isEmpty())data.naturalPending(dimension,load.chunk(),true);
            // A newly available neighbor can complete a deferred probe. Only already
            // journaled chunks may be retried, never an old unexplored proposal.
            int reach=dimension.equals(SourceDimensions.OVERWORLD)?0:1;
            for(int dx=-reach;dx<=reach;dx++)for(int dz=-reach;dz<=reach;dz++) {
                var pending=ChunkPos.asLong(x+dx,z+dz);
                if(data.naturalPending(dimension,pending))
                    dimensionQueues.computeIfAbsent(dimension,d->new LinkedHashSet<>()).add(pending);
            }
        }
        var queue=dimensionQueues.get(dimension);if(queue==null || queue.isEmpty())return true;
        // One candidate chunk per tick per dimension; no getChunk/force-load calls for abandoned work.
        var iterator=queue.iterator();long key=iterator.next();iterator.remove();
        var chunk=level.getChunkSource().getChunkNow(ChunkPos.getX(key),ChunkPos.getZ(key));if(chunk==null)return true;
        try {
            if(!DungeonCatalogLoader.current().enabled())return true; // Keep pending metadata for a later load; never select an alternative pool.
            boolean deferred=false;
            for(var candidate:plan.chunk(chunk.getPos().x,chunk.getPos().z)) {
                if(data.naturalAttempted(candidate.id()))continue;
                if(candidate.type()!=null && !NaturalEntranceSite.probeReady(dimension,candidate.x(),candidate.z(),
                        (x,z)->level.getChunkSource().getChunkNow(x,z)!=null)) {
                    deferred=true;
                    continue;
                }
                data.recordNaturalAttempt(candidate.id());PortalCheckpoint.write(server,data);
                if(!plan.survivesSpacing(candidate))continue;
                boolean nearby=data.records().stream().anyMatch(p->p.entrance().dimension().equals(dimension)
                        && NaturalEntryPlan.tooClose(candidate.x(),candidate.z(),p.entrance().x(),p.entrance().z(),policy.minDistance()));
                if(nearby)continue; // Includes closed/failed entrances; closing does not open a refill slot.
                if(candidate.type()==null) {
                    // Exclusive ember/echo doors are approved but not registered yet; the attempt stays consumed
                    // and the position stays reserved so future registration does not double-place doors.
                    ExpeditionBridge.LOGGER.info("Exclusive {} door candidate {} in {} deferred; block not registered",candidate.door(),candidate.id(),dimension);
                    continue;
                }
                var site=NaturalEntranceSite.findForDimension(level,candidate.x(),candidate.z(),dimension);if(site.isEmpty())continue;
                NaturalEntranceFactory.place(level,site.get(),candidate);
            }
            if(!deferred)data.naturalPending(dimension,key,false);
        } catch(Exception failure) {
            // Consumed attempt and any allocated identity stay intact; never replay a partially written entrance.
            ExpeditionBridge.LOGGER.error("Natural entrance chunk {} in {} failed; retained attempt journal, no automatic rebuild",chunk.getPos(),dimension,failure);
        }
        return true;
    }
    @SubscribeEvent public void stopped(ServerStoppedEvent event){
        observed.remove(event.getServer());queues.remove(event.getServer());
        initialized.removeIf(key->key.server()==event.getServer());
    }
}
