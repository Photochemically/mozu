package dev.expedition.bridge.worldgen;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.city.CityRoofs;
import dev.expedition.bridge.city.RoofPriority;
import dev.expedition.bridge.city.SkylineHooks;
import dev.expedition.bridge.city.Skyline;
import dev.expedition.bridge.content.wda.CityFootprint;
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
    private final Map<Key,NaturalEntryPlan> plans=new HashMap<>();
    private final Map<MinecraftServer,RoofPriority> priorities=new IdentityHashMap<>();
    private record Key(MinecraftServer server,String dimension){}

    @SubscribeEvent public void starting(ServerAboutToStartEvent event) {
        TowerRouting.starting(event.getServer());
        CityRoofs.starting(event.getServer());
        if(!TowerRouting.placing(event.getServer()))return;
        NaturalEntryConfig.policy();NaturalEntranceFactory.validateBlocks();
        var catalog=TowerRouting.catalog(event.getServer());
        if(!catalog.enabled() || !catalog.hasExclusivePools())throw new IllegalStateException("Natural entrances require a complete enabled dungeon catalog with ember and echo pools; refusing a partially enabled world");
    }
    @SubscribeEvent public void loaded(ChunkEvent.Load event) {
        if(!(event.getLevel() instanceof ServerLevel level)
                || !(event.getChunk() instanceof LevelChunk chunk))return;
        if(level.dimension()==Level.OVERWORLD && event.isNewChunk()){
            var audit=TowerRouting.audit(level.getServer());
            if(audit!=null)audit.fresh(chunk.getPos().toLong());
        }
        if(!TowerRouting.entries(level))return;
        var dimension=level.dimension().location().toString();
        if(!SourceDimensions.isManagedEntrance(dimension))return;
        // Forge warns that chunks may not be FULL here. No world queries, SavedData access, writes or chunk references retained.
        observed.computeIfAbsent(level.getServer(),s->new ConcurrentHashMap<>())
                .computeIfAbsent(dimension,d->new ConcurrentLinkedQueue<>())
                .add(new Observed(chunk.getPos().toLong(),event.isNewChunk()));
    }
    @SubscribeEvent public void unload(ChunkEvent.Unload event) {
        if(!(event.getLevel() instanceof ServerLevel level)||!TowerRouting.entries(level)
                ||level.dimension()!=Level.OVERWORLD||!level.getServer().isSameThread())return;
        var priority=priorities.get(level.getServer());
        if(priority!=null)priority.forget(event.getChunk().getPos().toLong());
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || !TowerRouting.placing(event.getServer()))return;
        var server=event.getServer();
        for(var dimension:DIMENSIONS) {
            if(TowerRouting.paired(server)&&!dimension.equals(SourceDimensions.OVERWORLD))continue;
            if(!process(server,dimension))return;
        }
    }
    private boolean process(MinecraftServer server,String dimension) {
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(dimension)));
        if(level==null)return true;
        var data=ExpeditionSavedData.get(server);
        var plan=plans.computeIfAbsent(new Key(server,dimension),k->{
            var configured=NaturalEntryConfig.policy(dimension);
            if(TowerRouting.settlements(level))configured=configured.forSettlements();
            var pinned=data.initializeNaturalPolicy(dimension,configured);
            if(!pinned.equals(configured))
                ExpeditionBridge.LOGGER.warn("This save keeps its pinned natural entrance layout for {}; changed config applies to fresh worlds only",dimension);
            return new NaturalEntryPlan(level.getSeed(),pinned,dimension);
        });
        var policy=plan.policy();
        boolean overworld=dimension.equals(SourceDimensions.OVERWORLD);
        var priority=overworld?priorities.computeIfAbsent(server,key->new RoofPriority()):null;
        var incoming=observed.getOrDefault(server,Map.of()).get(dimension);
        var dimensionQueues=queues.computeIfAbsent(server,s->new LinkedHashMap<>());
        boolean batch=incoming!=null&&!incoming.isEmpty();
        boolean track=overworld&&batch&&SkylineHooks.active(level);
        if(batch)for(int i=0;i<64;i++) {
            var load=incoming.poll();if(load==null)break;
            if(overworld) {
                if(track) {
                    CityRoofs.accept(level,load.chunk());
                    data.roofCoverage().observe(load.chunk());
                }
                data.roofs().wake(load.chunk());
                priority.loaded(load.chunk(),pending->{
                    if(data.naturalPending(dimension,pending))
                        dimensionQueues.computeIfAbsent(dimension,d->new LinkedHashSet<>()).add(pending);
                });
            }
            int x=ChunkPos.getX(load.chunk()),z=ChunkPos.getZ(load.chunk());
            if(load.fresh()){
                var proposals=plan.chunk(x,z);
                var audit=overworld&&policy.settlements()?TowerRouting.audit(server):null;
                if(audit!=null&&audit.routed()&&audit.settlements())audit.census.accept(load.chunk(),proposals);
                if(!proposals.isEmpty())data.naturalPending(dimension,load.chunk(),true);
            }
            if(track&&data.naturalPending(dimension,load.chunk()))
                data.roofCoverage().watch(load.chunk(),policy.minDistance());
            // A newly available neighbor can complete a deferred probe. Only already
            // journaled chunks may be retried, never an old unexplored proposal.
            int reach=dimension.equals(SourceDimensions.OVERWORLD)?0:1;
            for(int dx=-reach;dx<=reach;dx++)for(int dz=-reach;dz<=reach;dz++) {
                var pending=ChunkPos.asLong(x+dx,z+dz);
                if(data.naturalPending(dimension,pending))
                    dimensionQueues.computeIfAbsent(dimension,d->new LinkedHashSet<>()).add(pending);
            }
        }
        if(overworld){
            CityRoofs.tick(level,data);
            priority.retries().resume(level.getGameTime(),source->{
                if(data.naturalPending(dimension,source))
                    dimensionQueues.computeIfAbsent(dimension,d->new LinkedHashSet<>()).add(source);
                else priority.retries().cancel(source);
            });
        }
        var queue=dimensionQueues.get(dimension);if(queue==null || queue.isEmpty())return true;
        // One candidate chunk per tick per dimension; no getChunk/force-load calls for abandoned work.
        var iterator=queue.iterator();long key=iterator.next();iterator.remove();
        if(overworld)priority.detach(key);
        boolean city=overworld&&(batch?track:SkylineHooks.active(level));
        var chunk=level.getChunkSource().getChunkNow(ChunkPos.getX(key),ChunkPos.getZ(key));
        if(chunk==null){
            if(overworld)priority.forget(key);
            if(city&&data.naturalPending(dimension,key))priority.retries().later(key,level.getGameTime());
            return true;
        }
        try {
            var catalog=TowerRouting.catalog(server);
            if(!catalog.enabled()){
                if(overworld)priority.retries().cancel(key);
                return true; // Keep pending metadata for a later load; never select an alternative pool.
            }
            if(policy.settlements()&&(!city||!TowerRouting.settlements(level)))return true;
            boolean deferred=false;
            SettlementSite.Survey district=null;
            dev.expedition.bridge.city.CityPlan.Sample sample=null;
            var audit=TowerRouting.audit(server);
            for(var candidate:plan.chunk(chunk.getPos().x,chunk.getPos().z)) {
                if(data.naturalAttempted(candidate.id()))continue;
                // A deterministic layout loser cannot become valid on a later
                // load. Avoid waiting for distant chunks or looking up LC data.
                if(!plan.survivesSpacing(candidate)){
                    data.recordNaturalAttempt(candidate.id());
                    if(audit!=null)audit.note(candidate,"SPACING");
                    continue;
                }
                if(!NaturalEntranceSite.probeReady(dimension,candidate.x(),candidate.z(),
                        (x,z)->level.getChunkSource().getChunkNow(x,z)!=null)) {
                    deferred=true;
                    continue;
                }
                if(city){
                    // A normal surface roll must never put a second entrance on
                    // a roof, or award one to a shorter or ruined building.
                    // A foreign reference vetoes the entire column. Resolve this before querying
                    // LC or waiting on a missing village start in the same chunk.
                    if(policy.settlements()&&SettlementSite.foreign(level,chunk)){
                        data.recordNaturalAttempt(candidate.id());
                        if(audit!=null){
                            audit.districts.observe(candidate,SettlementSite.Land.OTHER_STRUCTURE);
                            audit.note(candidate,"STRUCTURE");
                        }
                        continue;
                    }
                    if(sample==null)sample=CityFootprint.survey(level,candidate.chunkX(),candidate.chunkZ());
                    if(sample.column()==null){deferred=true;if(audit!=null)audit.note(candidate,"WAIT_CITY");continue;}
                    if(policy.settlements()){
                        if(district==null)district=SettlementSite.survey(level,chunk,sample.column());
                        if(audit!=null)audit.districts.observe(candidate,district.land());
                        if(district.waitFor()!=null){
                            priority.await(key,district.waitFor());
                            deferred=true;
                            if(audit!=null)audit.note(candidate,"WAIT_VILLAGE");
                            continue;
                        }
                        if(!district.possible()||district.land()==SettlementSite.Land.WILD&&!NaturalEntryPlan.wildernessTicket(candidate)){
                            data.recordNaturalAttempt(candidate.id());
                            if(audit!=null)audit.note(candidate,switch(district.land()){
                                case WILD->"WILDERNESS";
                                case BUILDING->"CITY";
                                default->"STRUCTURE";
                            });
                            continue;
                        }
                    }
                    if(!Skyline.ordinarySite(sample)){
                        data.recordNaturalAttempt(candidate.id());
                        if(audit!=null)audit.note(candidate,"CITY");
                        continue;
                    }
                    data.roofCoverage().watch(key,policy.minDistance());
                    var result=priority.check(candidate.x(),candidate.z(),policy.minDistance(),data.roofs(),data.roofCoverage()::seen);
                    if(result==RoofPriority.Result.WAIT){deferred=true;if(audit!=null)audit.note(candidate,"WAIT_ROOF");continue;}
                    if(result==RoofPriority.Result.RESERVED){
                        data.recordNaturalAttempt(candidate.id());
                        if(audit!=null)audit.note(candidate,"ROOF");
                        continue;
                    }
                }
                boolean nearby=data.nearby(dimension,candidate.x(),candidate.z(),policy.minDistance());
                if(nearby){
                    data.recordNaturalAttempt(candidate.id());
                    if(district==null)PortalCheckpoint.write(server,data);
                    if(audit!=null)audit.note(candidate,"NEARBY");
                    continue;
                }
                // One slot and content seed, even on uneven ground. Never work around an existing door,
                // protected structure or roof. Additional probes are restricted to the new overworld catalog.
                var probe=district==null?null:new SettlementSite.Probe(level,chunk,district);
                var chosen=candidate;
                var site=district==null?NaturalEntranceSite.findForDimension(level,candidate.x(),candidate.z(),dimension)
                        :Optional.ofNullable(probe.locate(candidate));
                boolean waiting=false;
                if(site.isEmpty() && overworld && catalog.routesPumpkin() && (district!=null||chunk.getAllReferences().isEmpty())
                        &&(probe==null||probe.alternatives())){
                    var options=new ArrayList<>(plan.surfaceOptions(candidate));
                    if(district!=null)options.addAll(!district.settled()?plan.wildernessPads(candidate):
                            district.land()==SettlementSite.Land.VILLAGE?plan.settlementPads(candidate):plan.cityPads(candidate));
                    for(var alternative:options){
                        if(alternative==candidate)continue;
                        if(probe!=null){
                            var step=probe.next(candidate,alternative);
                            if(step==SettlementSite.Step.STOP)break;
                            if(step==SettlementSite.Step.SKIP)continue;
                        }
                        if(data.nearby(dimension,alternative.x(),alternative.z(),policy.minDistance())){
                            if(probe!=null)probe.note(SettlementSite.Rejection.NEARBY);
                            continue;
                        }
                        var spot=district==null?NaturalEntranceSite.findForDimension(level,alternative.x(),alternative.z(),dimension)
                                :Optional.ofNullable(probe.locate(alternative));
                        if(spot.isEmpty())continue;
                        if(city){
                            var clearance=priority.check(alternative.x(),alternative.z(),policy.minDistance(),data.roofs(),data.roofCoverage()::seen);
                            if(clearance==RoofPriority.Result.WAIT){waiting=true;break;}
                            if(clearance!=RoofPriority.Result.CLEAR){
                                if(probe!=null)probe.note(SettlementSite.Rejection.RESERVED);
                                continue;
                            }
                        }
                        site=spot;chosen=alternative;break;
                    }
                }
                if(probe!=null&&audit!=null){
                    if(waiting)probe.note(SettlementSite.Rejection.WAIT);
                    else if(site.isPresent())probe.note(SettlementSite.Rejection.OK);
                    audit.districts.probes(candidate,probe.evidence());
                }
                if(waiting){deferred=true;if(audit!=null)audit.note(candidate,"WAIT_ROOF");continue;}
                data.recordNaturalAttempt(candidate.id());
                // Empty v2 attempts dirty the save like SPACING/CITY. No ledger fsync on a
                // refusal. Keep the preflight journal and the pre-block checkpoint on success.
                if(district==null||site.isPresent())PortalCheckpoint.write(server,data);
                if(site.isEmpty()){
                    if(audit!=null)audit.note(candidate,district!=null||chunk.getAllReferences().isEmpty()?"TERRAIN":"STRUCTURE");
                    continue;
                }
                if(audit!=null)audit.note(candidate,"WRITING");
                NaturalEntranceFactory.place(level,site.get(),chosen);
                if(audit!=null)audit.note(candidate,chosen==candidate?"PLACED":"SHIFTED");
            }
            if(overworld){
                if(sample!=null&&sample.column()==null)priority.retries().later(key,level.getGameTime());
                else priority.retries().cancel(key);
            }
            if(!deferred){
                if(overworld)priority.forget(key);
                data.naturalPending(dimension,key,false);
            }
        } catch(Exception failure) {
            if(overworld){priority.forget(key);priority.retries().cancel(key);}
            // Consumed attempt and any allocated identity stay intact; never replay a partially written entrance.
            ExpeditionBridge.LOGGER.error("Natural entrance chunk {} in {} failed; retained attempt journal, no automatic rebuild",chunk.getPos(),dimension,failure);
        }
        return true;
    }
    @SubscribeEvent public void stopped(ServerStoppedEvent event){
        observed.remove(event.getServer());queues.remove(event.getServer());
        plans.keySet().removeIf(key->key.server()==event.getServer());
        priorities.remove(event.getServer());
        TowerRouting.stopped(event.getServer());
        CityRoofs.stopped(event.getServer());
    }
}
