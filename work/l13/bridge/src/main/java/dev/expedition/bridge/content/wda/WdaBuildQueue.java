package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.content.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.*;
import dev.expedition.bridge.diagnostics.WdaBuildReport;
import dev.expedition.bridge.diagnostics.WdaBuildReportWriter;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.api.util.Location;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.pocket.VirtualLocation;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Internal content stage used by FirstVisitService. Completion alone does not activate the portal. */
public final class WdaBuildQueue {
    public static final WdaBuildQueue INSTANCE=new WdaBuildQueue();
    public record ContentResult(PortalRecord.Destination destination,IslandPlan island,List<PortalRecord.Site> interiorSites,long islandBlocks,long placementChunks,long slowestStepNanos) {
        public ContentResult {interiorSites=List.copyOf(interiorSites);}
    }
    private record Pending(WdaBuildJob job,CompletableFuture<ContentResult> result,WdaBuildReport report,WdaTickPacer pacer) {}
    private final Map<MinecraftServer,Pending> pending=new IdentityHashMap<>();
    // Only the vanilla concurrent template cache is populated on a worker. No callbacks
    // capture a server, world or reservation. END polls and owns every state transition.
    private record Warming(PortalRecord portal, ResourceLocation structure, WdaStructurePlanner.Environment environment,
                           WdaBuildReport report, CompletableFuture<ContentResult> result,
                           net.minecraft.server.packs.resources.ResourceManager resources, CompletableFuture<Void> read) {}
    private final Map<MinecraftServer,Warming> warming=new IdentityHashMap<>();
    private WdaBuildQueue() {}
    public boolean busy(MinecraftServer server){return pending.containsKey(server)||warming.containsKey(server);}
    public BuildProgress progress(MinecraftServer server,UUID portal) {
        var item=pending.get(server);
        return item!=null && item.job.portal.id().equals(portal) ? item.job.progress() : BuildProgress.START;
    }
    public JsonObject activeReport(MinecraftServer server,UUID portal) {
        if(!server.isSameThread())throw new IllegalStateException("Build observation off server thread");
        var cold=warming.get(server);
        if(cold!=null && (portal==null||cold.portal.id().equals(portal)))return cold.report.snapshot(System.nanoTime());
        var item=pending.get(server);
        return item==null || (portal!=null && !item.job.portal.id().equals(portal))?null:item.report.snapshot(System.nanoTime());
    }
    // The active job is scoped to one marked pilot and one reserved cuboid. No chunk access here.
    public boolean deferOpening(net.minecraft.world.level.Level level,BlockPos pos) {
        if(!deferInventory(level,pos,WdaBuildReport.Delay.OPEN))return false;
        pending.get(level.getServer()).job.recordSignal(pos);
        return true;
    }
    public boolean deferInventory(net.minecraft.world.level.Level level,BlockPos pos,WdaBuildReport.Delay reason) {
        if(!(level instanceof ServerLevel world) || !world.getServer().isSameThread())return false;
        var item=pending.get(world.getServer());
        if(item==null || !item.job.deferInventory(world,pos))return false;
        item.report.deferred(reason);
        return true;
    }
    public boolean deferFluidTick(ServerLevel world,BlockPos pos,net.minecraft.world.level.material.FluidState state) {
        var item=pending.get(world.getServer());
        return item!=null && item.job.world==world && item.job.deferFluidTick(pos,state);
    }

    // A persisted choice may predate the current role or registry rules. Validate only
    // the selected tier, before planning and before touching the non-rollback DD directory.
    static void validateBeforeAllocation(DungeonCatalog.Choice choice,String target) {
        if(choice==null || !choice.content().provider().usesStructurePipeline() || !choice.content().target().equals(target))
            throw new IllegalArgumentException("Missing or mismatched pinned structure selection");
        if(KayraSite.target(target)&&choice.content().environment().entryMode().interior()&&!KayraSite.selected(choice.content()))
            throw new IllegalArgumentException("Unverified keep entry");
        SkySite.validateSelection(choice.content());
        var cfg=choice.encounter();
        if(cfg!=null) {
            DungeonCatalogLoader.validateBudgetEntities(cfg);
            if(!cfg.mechanics().isEmpty()) {
                if(choice.snapshot()==null)throw new IllegalArgumentException("Missing pinned mechanic registry");
                DungeonCatalogLoader.validateBudgetMechanics(cfg,choice.snapshot());
            }
        }
    }

    /**
     * Completes after terrain/structure/index creation, NOT after gameplay activation.
     * Caller must install/validate protected entrances/exits and persist native pocket/chunk data before READY.
     * A crash or abandoned finalization leaves GENERATING, which existing recovery quarantines without replay.
     */
    public CompletableFuture<ContentResult> enqueue(MinecraftServer server,PortalRecord portal,ResourceLocation structure,
                                                   WdaStructurePlanner.Environment environment) throws IOException {
        if(!server.isSameThread())throw new IllegalStateException("Generation enqueue off server thread");
        if(busy(server))throw new IllegalStateException("Another dungeon is generating; retry without changing this entrance");
        var data=ExpeditionSavedData.get(server);
        if(data.get(portal.id())!=portal || portal.phase()!=PortalRecord.Phase.NEW || portal.kind()==PortalKind.GOLD)
            throw new IllegalArgumentException("Requires a registered, ungenerated exploration entrance");
        var report=new WdaBuildReport(portal.id(),structure.toString(),portal.seed(),System.nanoTime());
        var result=new CompletableFuture<ContentResult>();
        try {
            report.begin("PREPARATION",System.nanoTime(),0);
            portal.pinMechanics(DungeonCatalogLoader.current().mechanics());
            validateBeforeAllocation(portal.selection(),structure.toString());
            if(ReleaseSites.requiresSettlement(portal.selection().content()))
                TechSupplyPilot.requireTierStock(server,structure.toString());
            portal.preparationStarted(structure.toString());PortalCheckpoint.write(server,data);
            report.end(System.nanoTime());
            var spec=portal.selection().content();
            boolean keep=KayraSite.selected(spec);
            if(keep||AviarySite.selected(spec)){
                report.begin("TEMPLATE_WAIT",System.nanoTime(),0);
                var resources=server.getResourceManager();
                if(keep)KayraLayout.validate(resources);
                else AviaryLayout.validate(resources);
                var keys=keep?List.of(ResourceLocation.parse(KayraLayout.MAIN)):AviaryLayout.bodyTemplates();
                var manager=server.getStructureManager();
                var read=TemplateWarmup.submit(keys,key->manager.get(key).orElseThrow(
                        ()->new IllegalStateException("Missing native template "+key)),net.minecraft.Util.backgroundExecutor());
                warming.put(server,new Warming(portal,structure,environment,report,result,resources,read));
                return result;
            }
        } catch(IOException|RuntimeException failure) {
            report.end(System.nanoTime());fail(server,portal,failure,false);finishReport(server,portal,report);
            throw failure;
        }
        return planAndReserve(server,portal,structure,environment,report,result);
    }

    private CompletableFuture<ContentResult> planAndReserve(MinecraftServer server,PortalRecord portal,ResourceLocation structure,
            WdaStructurePlanner.Environment environment,WdaBuildReport report,CompletableFuture<ContentResult> result) throws IOException {
        boolean allocationCommitted=false;
        try {
            var data=ExpeditionSavedData.get(server);
            if(!server.isSameThread() || data.get(portal.id())!=portal || portal.phase()!=PortalRecord.Phase.PREPARING
                    || portal.destination()!=null)throw new IllegalStateException("Lost preparation owner");
            report.begin("PLANNING",System.nanoTime(),0);
            long planningStarted=System.nanoTime();
            if(portal.selection().hasHouse()){
                var e=environment;
                environment=new WdaStructurePlanner.Environment(e.firstFreeY(),Math.max(15,e.padding()),e.rim(),
                        e.foundationDepth(),e.surface(),e.waterDepth(),e.boarding(),e.entryMode());
            }
            var planner=new WdaStructurePlanner();
            var plan=planner.prepare(server,structure,portal.seed(),environment,
                    dev.expedition.bridge.domain.FleetSite.selected(portal.selection().content()));
            planner.describe(report,planningStarted,System.nanoTime());
            report.end(System.nanoTime());report.begin("ALLOCATION",System.nanoTime(),0);
            ExpeditionBridge.LOGGER.info("WDA native planning for {}: {} pieces, {} ms, full bounds {}",
                    portal.id(),plan.start().getPieces().size(),(System.nanoTime()-planningStarted)/1_000_000.0,plan.island().completeBounds());
            var world=Objects.requireNonNull(server.getLevel(ModDimensions.DUNGEON));
            var e=portal.entrance();
            // The DD virtual grid is per source world; the pocket anchor must live in the entrance's own dimension.
            var sourceWorld=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(e.dimension())));
            if(sourceWorld==null)throw new IllegalArgumentException("Entrance dimension unavailable: "+e.dimension());
            var virtual=VirtualLocation.fromLocation(new Location(sourceWorld,new BlockPos(e.x(),e.y(),e.z())));
            virtual=new VirtualLocation(virtual.getWorld(),virtual.getX(),virtual.getZ(),virtual.getDepth()+1);
            // From here on the allocator mutates DD registry state: any failure must quarantine, not retry.
            allocationCommitted=true;
            var reservation=new NativePocketAllocator().reserve(world,plan.island().completeBounds(),16,virtual);
            if(!reservation.pocket().addAddon(new PocketIdentity(portal.id())))throw new IllegalStateException("Pocket identity refused");
            plan.relocateTo(reservation.content());
            var island=plan.island();String dimension=world.dimension().location().toString();
            var destination=new PortalRecord.Destination(dimension,reservation.pocket().getId(),reservation.allocation(),
                    new PortalRecord.Site(dimension,island.entryX(),island.entryY(),island.entryZ()));
            portal.reserve(structure.toString(),destination);PortalCheckpoint.write(server,data);
            writeManifest(server,portal,plan);
            portal.generationStarted();PortalCheckpoint.write(server,data);
            var job=new WdaBuildJob(world,portal,plan,report.runId());
            report.planned(plan.start().getPieces().size(),plan.island().building(),reservation.allocation());
            report.end(System.nanoTime());job.describeProgress(report);
            pending.put(server,new Pending(job,result,report,new WdaTickPacer()));
            return result;
        } catch(IOException|RuntimeException failure) {
            report.end(System.nanoTime());fail(server,portal,failure,allocationCommitted);finishReport(server,portal,report);
            throw failure;
        }
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        var server=event.getServer();
        var cold=warming.get(server);
        if(cold!=null){
            if(event.phase!=TickEvent.Phase.END || !cold.read.isDone())return;
            warming.remove(server);
            cold.report.end(System.nanoTime());
            try {
                cold.read.join();
                if(server.getResourceManager()!=cold.resources)throw new IllegalStateException("Resource reload during template preparation");
                validateBeforeAllocation(cold.portal.selection(),cold.structure.toString());
            } catch(RuntimeException failure){abortWarm(server,cold,failure);return;}
            try {planAndReserve(server,cold.portal,cold.structure,cold.environment,cold.report,cold.result);}
            catch(IOException|RuntimeException failure){cold.result.completeExceptionally(failure);}
            return;
        }
        var item=pending.get(server);if(item==null)return;
        if(event.phase==TickEvent.Phase.START) {
            item.pacer.start(System.nanoTime());
            return;
        }
        try {
            var initial=item.job.stage();
            var batch=item.pacer.run(System::nanoTime,event::haveTime,item.job.stage()==WdaBuildJob.Stage.ISLAND,()->{
                var stage=item.job.stage();
                item.report.begin(stage.name(),System.nanoTime(),WdaTickPacer.STEP_NANOS);
                try { item.job.step(8192,WdaTickPacer.STEP_NANOS); }
                finally { item.report.end(System.nanoTime());item.job.describeProgress(item.report); }
                return stage==item.job.stage() && item.job.canBatch();
            });
            item.report.queueTick(batch.steps(),batch.nanos(),item.pacer.extraSteps(),initial.name(),item.pacer.stop().name());
            item.report.serverWindow(initial.name(),item.pacer.serverBeforeBatch(),batch.nanos(),item.pacer.recoveredSteps());
            if(item.job.stage()==WdaBuildJob.Stage.CONTENT_READY) {
                pending.remove(server);
                var job=item.job;
                ExpeditionBridge.LOGGER.info("WDA content staged for {}: {} terrain blocks, {} placement chunks, slowest step {} ms; portal finalization still required",
                        job.portal.id(),job.blocks(),job.chunkPlacements(),job.maxUnitNanos()/1_000_000.0);
                item.report.begin("FINALIZATION",System.nanoTime(),0);
                // Existing synchronous completion installs exits, saves and activates the instance.
                item.result.complete(new ContentResult(job.portal.destination(),job.plan.island(),job.interiorSites(),job.blocks(),job.chunkPlacements(),job.maxUnitNanos()));
                item.report.end(System.nanoTime());finishReport(server,job.portal,item.report);
                try {job.restoreSignals();}
                catch(RuntimeException problem) {
                    ExpeditionBridge.LOGGER.warn("Comparator recheck failed after completing {}",job.portal.id(),problem);
                }
            }
        } catch(RuntimeException failure) {
            pending.remove(server);
            releaseAfterFailure(item,failure);
            fail(server,item.job.portal,failure,true);item.result.completeExceptionally(failure);
            finishReport(server,item.job.portal,item.report);
        }
    }
    private void abortWarm(MinecraftServer server,Warming cold,RuntimeException failure){
        cold.report.end(System.nanoTime());
        fail(server,cold.portal,failure,false);
        cold.result.completeExceptionally(failure);
        finishReport(server,cold.portal,cold.report);
    }
    @SubscribeEvent public void stopping(ServerStoppingEvent event) {
        var cold=warming.remove(event.getServer());
        if(cold!=null){
            cold.read.cancel(false);
            abortWarm(event.getServer(),cold,new IllegalStateException("Stopped before template allocation"));
        }
        var item=pending.remove(event.getServer());if(item==null)return;
        var failure=new IllegalStateException("Server stopped during generation; reserved content retained, automatic replay disabled");
        releaseAfterFailure(item,failure);
        fail(event.getServer(),item.job.portal,failure,true);item.result.completeExceptionally(failure);
        finishReport(event.getServer(),item.job.portal,item.report);
    }
    private static void releaseAfterFailure(Pending item,RuntimeException failure) {
        try { item.job.releaseTerrain(); }
        catch(RuntimeException cleanup) { if(cleanup!=failure)failure.addSuppressed(cleanup); }
    }
    private void finishReport(MinecraftServer server,PortalRecord portal,WdaBuildReport report) {
        try {
            report.finish(portal.phase().name(),portal.failure(),System.nanoTime());
            var file=WdaBuildReportWriter.write(server.getWorldPath(LevelResource.ROOT).resolve("expedition_reports"),report,System.nanoTime());
            ExpeditionBridge.LOGGER.info("WDA build diagnostic saved for {}: {}; not an acceptance verdict",portal.id(),file);
        } catch(IOException|RuntimeException diagnosticFailure) {
            // Reports are not saved gameplay state. An unavailable report directory cannot undo READY or cause a replay.
            ExpeditionBridge.LOGGER.warn("Cannot save WDA build diagnostic for {}; gameplay state unchanged",portal.id(),diagnosticFailure);
        }
    }
    private void fail(MinecraftServer server,PortalRecord portal,Exception failure,boolean allocationCommitted) {
        if(portal.phase()!=PortalRecord.Phase.FAILED) {
            if(!allocationCommitted && portal.destination()==null
                    && (portal.phase()==PortalRecord.Phase.NEW || portal.phase()==PortalRecord.Phase.PREPARING))
                portal.retryableFailure(failure.toString());
            else portal.quarantine(failure.toString());
        }
        PortalCheckpoint.afterFailure(server,ExpeditionSavedData.get(server),failure);
        if(portal.phase()==PortalRecord.Phase.FAILED)
            ExpeditionBridge.LOGGER.error("WDA generation quarantined for {}; no automatic regeneration",portal.id(),failure);
        else
            ExpeditionBridge.LOGGER.warn("WDA generation failed before allocation for {}; retry {} of {}; pinned content, seed and travel outcomes retained",
                    portal.id(),portal.generationAttempts(),PortalRecord.MAX_GENERATION_ATTEMPTS,failure);
    }
    private void writeManifest(MinecraftServer server,PortalRecord portal,WdaStructurePlan plan) throws IOException {
        var dir=server.getWorldPath(LevelResource.ROOT).resolve("data/expedition_bridge_generation");Files.createDirectories(dir);
        var target=dir.resolve(portal.id()+"-"+portal.destination().nativePocketId()+".nbt");
        if(Files.exists(target))throw new IOException("Generation manifest already exists; refusing duplicate building generation");
        var tag=new CompoundTag();tag.putInt("Schema",1);tag.putUUID("Portal",portal.id());tag.putLong("Seed",portal.seed());
        tag.put("PortalRecord",PortalNbt.write(portal));
        tag.put("StructureStart",plan.start().createTag(StructurePieceSerializationContext.fromLevel(server.getLevel(ModDimensions.DUNGEON)),plan.start().getChunkPos()));
        var island=plan.island();var b=island.building();
        tag.putIntArray("BuildingBounds",new int[]{b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()});
        tag.putInt("StructureIndexVersion",1);
        tag.putInt("FirstFreeY",island.firstFreeY());tag.putInt("Padding",island.padding());tag.putInt("Rim",island.rim());
        tag.putInt("FoundationDepth",island.foundationDepth());tag.putString("Surface",island.surface().name());
        tag.putInt("WaterDepth",island.waterDepth());
        tag.putBoolean("Boarding",plan.boarding());
        tag.putString("EntryMode",plan.entryMode().name());
        var temporary=Files.createTempFile(dir,"generation-",".tmp");
        try { NbtIo.writeCompressed(tag,temporary.toFile());Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE); }
        finally { Files.deleteIfExists(temporary); }
    }
}
