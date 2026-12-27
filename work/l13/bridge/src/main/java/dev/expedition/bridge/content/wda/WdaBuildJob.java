package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.Comparator;

/** Cooperative server-thread job. Native piece calls have soft deadlines. */
final class WdaBuildJob {
    enum Stage { ISLAND, WATER, STRUCTURE, BOARDING, INTERIOR_SITES, DIVE_SITES, PERIMETER_ROUTE, PLAGUE_CONTENT, INDEX, FLUID_RELEASE, CONTENT_READY }
    final PortalRecord portal;
    final WdaStructurePlan plan;
    final ServerLevel world;
    // Radius zero requests FULL without ticking the pocket. Separate type, explicit removal, finite TTL.
    private static final TicketType<ChunkPos> TERRAIN_TICKET = TicketType.create(
            "expedition_bridge_terrain", Comparator.comparingLong((ChunkPos p)->p.toLong()), TerrainChunkWindow.TICKET_TIMEOUT);
    private final TerrainChunkWindow terrain,basin,placement,references;
    private long firstPlacement,totalPlacement,peakPlacement,peakOrdinal,chunkWork,peakSlice,pauses;
    private NativeChunk nativeChunk;
    private final IslandCursor island;
    private final IslandCursor water;
    private final ConstructionFluidBuffer fluidTicks;
    private final TechSupplyPilot supplies;
    private final WdaLootRepair lootRepair;
    private final List<WishingWellLayout.Cloud> wellClouds = new ArrayList<>();
    private final List<TreeHouseLayout.Spawn> treeInhabitants = new ArrayList<>();
    private final List<BanditLayout.Spawn> banditInhabitants = new ArrayList<>();
    private final List<MonasteryLayout.Spawn> monasteryInhabitants = new ArrayList<>();
    private final List<ColiseumLayout.Spawn> coliseumInhabitants = new ArrayList<>();
    private final List<BicLayout.Spawn> bicInhabitants = new ArrayList<>();
    private final List<FortLayout.Spawn> fortInhabitants = new ArrayList<>();
    private final List<BlockPos> villageTurtles = new ArrayList<>();
    private WdaBoardingJob boarding;
    private WdaInteriorSitesJob interior;
    private FoundryRoute foundry;
    private final AviaryRun aviary;
    private final KayraRun kayra;
    private final SkyRun sky;
    private MiningRoute mining;
    private PlagueContentCheck plagueCheck;
    private TyphonDiveSitesJob dive;
    private BooleanSupplier perimeterStep;
    private final int minChunkX,maxChunkX,minChunkZ,maxChunkZ;
    private int chunkX,chunkZ;
    private Stage stage=Stage.ISLAND;
    private final StructureIndexGrid indexGrid;
    private final Set<StructureIndexGrid.Anchor> indexed=new HashSet<>();
    private final Predicate<Entity> keepEntity;
    private final Set<BicLayout.Spawn> fleetCrew;
    private boolean fleetChecked;
    private final Predicate<String> keepType;
    private final List<String> replacementRoster;
    private final boolean replaceHostiles;
    private final EncounterBudget.Config budgetConfig;
    private final List<BlockPos> replacedSpawns=new ArrayList<>();
    private int filteredEntities;
    private int keptHostiles,encounterPositions;
    private boolean fixedSites;
    private final boolean explicitSites;
    private final boolean lateEncounters;
    private List<BoardingRouteSearch.Cell> placedFeet=List.of();
    private int spawnedReplacements;
    private EncounterBudget.Plan encounterPlan,placedPlan;
    private long blocks,chunkPlacements,indexedChunks,maxUnitNanos;

    private final FieldAnnex annex;
    private final ResidentPlacement residents;
    private FieldPositions fieldPositions;
    private boolean fieldsComplete;
    WdaBuildJob(ServerLevel world,PortalRecord portal,WdaStructurePlan plan,java.util.UUID run) {
        this.world=world;this.portal=portal;this.plan=plan;island=IslandCursor.foundation(plan.island());
        var chunkAccess=new TerrainChunkWindow.Access() {
            public void request(IslandCursor.Chunk chunk) {
                var pos=new ChunkPos(chunk.x(),chunk.z());
                world.getChunkSource().addRegionTicket(TERRAIN_TICKET,pos,0,pos);
            }
            public boolean loaded(IslandCursor.Chunk chunk) {
                return world.getChunkSource().getChunkNow(chunk.x(),chunk.z())!=null;
            }
            public void release(IslandCursor.Chunk chunk) {
                var pos=new ChunkPos(chunk.x(),chunk.z());
                world.getChunkSource().removeRegionTicket(TERRAIN_TICKET,pos,0,pos);
            }
        };
        terrain=new TerrainChunkWindow(plan.island(),chunkAccess);
        var selection=portal.selection();
        if(selection==null)throw new IllegalStateException("WDA build requires a pinned selection");
        var spec=selection.content();var tier=selection.tier();
        var fleet=FleetSite.selected(spec);
        fleetCrew=DarkSite.selected(spec)?Set.copyOf(((DarkTowerLayout)plan.perimeterLayout()).crew(tier)):
                fleet==null?null:Set.copyOf(plan.perimeterLayout() instanceof ShipLayout ship?
                ship.crew(tier):((LookoutLayout)plan.perimeterLayout()).crew(tier));
        supplies=TechSupplyPilot.begin(world,portal,plan.id().toString());
        kayra=plan.kayra()==null?null:new KayraRun(plan.kayra(),portal,world);
        sky=plan.sky()==null?null:new SkyRun(plan.sky(),portal,world);
        aviary=plan.aviary()==null?null:new AviaryRun(plan.aviary(),portal,world);
        if((kayra!=null||sky!=null||aviary!=null||plan.foundry()!=null||plan.mining()!=null) && (supplies==null||supplies.stock==null))
            throw new IllegalStateException("Missing tier settlement");
        lootRepair=WdaLootRepair.begin(world,portal,plan);
        // Encounter rosters and budgets are pinned with the selection: re-entry and reload never re-roll them.
        keepType=id->EncounterPolicy.keepsTemplateEntity(spec,tier,id);
        replaceHostiles=EncounterPolicy.replacesDroppedEntities(spec,tier);
        replacementRoster=EncounterPolicy.replacementRoster(spec,tier);
        if(replaceHostiles && replacementRoster.isEmpty())
            throw new IllegalStateException("Hostile replacement needs a pinned roster");
        budgetConfig=selection.encounter();
        annex=!selection.field().isEmpty() && plan.island().surface()==IslandPlan.Surface.GRASS
                ?new FieldAnnex(world,portal,plan,supplies==null?null:supplies.fieldAccount(),run,chunkAccess):null;
        residents=annex!=null&&ResidentTrace.applies(selection)?new ResidentPlacement(portal,run):null;
        explicitSites=budgetConfig!=null && spec.encounterSites().configured();
        lateEncounters=plan.plague()!=null || explicitSites || ExternalSiteBatch.candidate(spec) || fieldSquad();
        if(budgetConfig!=null) {
            EncounterPolicy.validateBudget(budgetConfig);
            if(explicitSites || dev.expedition.bridge.domain.SpecialMobCompat.in(budgetConfig))
                dev.expedition.bridge.domain.EncounterScale.validatePool(tier,budgetConfig);
        }
        keepEntity=entity->{
            if(kayra!=null)return kayra.keep(entity);
            if(sky!=null)return sky.keep(entity);
            if(aviary!=null)return aviary.keep(entity);
            var id=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
            if(fleetCrew!=null){
                if(!fleetCrew.contains(new BicLayout.Spawn(entity.blockPosition(),id))){
                    filteredEntities++;
                    return false;
                }
                if(!(entity instanceof net.minecraft.world.entity.Mob mob))
                    throw new IllegalStateException("Invalid fleet inhabitant");
                mob.setPersistenceRequired();
                keptHostiles++;
                return true;
            }
            if(plan.perimeterLayout() instanceof HoundLayout mound && HoundLayout.RESIDENT.equals(id)
                    && !mound.keep(entity.blockPosition(),HoundLayout.residents(spec,tier))){
                filteredEntities++;
                return false;
            }
            if(plan.perimeterLayout() instanceof FirewellLayout well && FirewellLayout.RESIDENT.equals(id)
                    && !well.keep(entity.blockPosition(),FirewellLayout.residents(spec,tier))) {
                filteredEntities++;
                return false;
            }
            if(keepType.test(id)) {
                // Kept hostile template mobs are existing threats: the budget folds them in before any draw.
                if(budgetConfig!=null && (entity instanceof Enemy || plan.perimeterLayout() instanceof HoundLayout
                        && HoundLayout.RESIDENT.equals(id) || plan.perimeterLayout() instanceof FirewellLayout
                        && FirewellLayout.RESIDENT.equals(id) || plan.perimeterLayout() instanceof CaravanLayout
                        && id.equals("born_in_chaos_v1:zombie_clown_not_despawn")))keptHostiles++;
                return true;
            }
            filteredEntities++;
            if(replaceHostiles||budgetConfig!=null)replacedSpawns.add(entity.blockPosition().immutable());
            if(residents!=null)residents.filtered(entity);
            return false;
        };
        water=new IslandCursor(plan.island(),true);
        fluidTicks=new ConstructionFluidBuffer(portal.destination().bounds(),plan.island().waterDepth()>0 || kayra!=null || sky!=null || aviary!=null || plan.mining()!=null || plan.foundry()!=null || plan.well()!=null || plan.plague()!=null || plan.perimeterLayout() instanceof ShirazLayout || WindmillLayout.TARGET.equals(plan.id().toString())
                || plan.perimeterLayout() instanceof MonasteryLayout || plan.perimeterLayout() instanceof BanditLayout || plan.perimeterLayout() instanceof VillageLayout || plan.perimeterLayout() instanceof BathhouseLayout || plan.perimeterLayout() instanceof WishingWellLayout,
                kayra!=null || plan.foundry()!=null || plan.well()!=null || plan.perimeterLayout() instanceof ShirazLayout || plan.perimeterLayout() instanceof FirewellLayout);
        var b=plan.island().building();
        minChunkX=Math.floorDiv(b.minX(),16);maxChunkX=Math.floorDiv(b.maxX(),16);
        minChunkZ=Math.floorDiv(b.minZ(),16);maxChunkZ=Math.floorDiv(b.maxZ(),16);
        indexGrid=new StructureIndexGrid(minChunkX,minChunkZ,maxChunkX,maxChunkZ);
        basin=new TerrainChunkWindow(plan.island(),chunkAccess,true);
        placement=new TerrainChunkWindow(indexGrid,chunkAccess);
        references=new TerrainChunkWindow(indexGrid,chunkAccess);
        rewind();
    }
    Stage stage() { return stage; }
    private long structureChunks() { return ((long)maxChunkX-minChunkX+1)*((long)maxChunkZ-minChunkZ+1); }
    BuildProgress progress() {
        return switch(stage) {
            case ISLAND -> BuildProgress.terrain(island,plan.island().waterDepth()>0,false);
            case WATER -> BuildProgress.terrain(water,true,true);
            case STRUCTURE -> BuildProgress.structure(plan.island().hasTerrain(),chunkPlacements,structureChunks());
            case BOARDING, INTERIOR_SITES, DIVE_SITES, PERIMETER_ROUTE, PLAGUE_CONTENT -> BuildProgress.ROUTES;
            case INDEX -> supplies!=null && supplies.materials!=null
                    ?supplies.materials.progress(indexedChunks,structureChunks())
                    :BuildProgress.index(indexedChunks,structureChunks());
            case FLUID_RELEASE -> BuildProgress.FLUID;
            case CONTENT_READY -> BuildProgress.SAVING;
        };
    }
    // Never batch native structure placement, fluid release or a transition between stages.
    boolean canBatch() {
        if(stage==Stage.ISLAND)return terrain.canBatch();
        if(stage==Stage.WATER)return basin.canBatch();
        if(stage==Stage.PERIMETER_ROUTE||stage==Stage.INTERIOR_SITES&&(kayra!=null||sky!=null||aviary!=null||foundry!=null||mining!=null))return true;
        if(stage!=Stage.INDEX || !references.canBatch() || indexedChunks>=structureChunks())return false;
        var source=world.getChunkSource();
        var anchor=indexGrid.anchorFor(chunkX,chunkZ);
        return source.getChunkNow(chunkX,chunkZ)!=null
                && (indexed.contains(anchor) || source.getChunkNow(anchor.x(),anchor.z())!=null);
    }
    void releaseTerrain() {
        // A broken release must not prevent cleanup of the other windows.
        try(terrain;basin;placement;references) { if(annex!=null)annex.release(); }
    }
    long blocks() { return blocks; }
    long chunkPlacements() { return chunkPlacements; }
    long maxUnitNanos() { return maxUnitNanos; }
    void describeProgress(dev.expedition.bridge.diagnostics.WdaBuildReport report) {
        report.terrainWindow(terrain.waitTicks(),terrain.fallback());
        report.chunkWindow("ISLAND",terrain.requests(),terrain.waitTicks(),terrain.syncSteps(),terrain.resumedSteps());
        report.chunkWindow("WATER",basin.requests(),basin.waitTicks(),basin.syncSteps(),basin.resumedSteps());
        report.chunkWindow("STRUCTURE",placement.requests(),placement.waitTicks(),placement.syncSteps(),placement.resumedSteps());
        report.chunkWindow("INDEX",references.requests(),references.waitTicks(),references.syncSteps(),references.resumedSteps());
        if(stage==Stage.STRUCTURE||stage==Stage.CONTENT_READY)report.nativeSlices(pauses,peakSlice);
        if(chunkPlacements>0&&(stage==Stage.STRUCTURE||stage==Stage.CONTENT_READY))
            report.placementProfile(chunkPlacements,firstPlacement,totalPlacement,peakPlacement,peakOrdinal);
        if(kayra!=null&&stage==Stage.CONTENT_READY)kayra.report(report);
        if(sky!=null&&stage==Stage.CONTENT_READY)sky.report(report);
        if(aviary!=null&&stage==Stage.CONTENT_READY)aviary.report(report);
        if(mining!=null&&stage==Stage.CONTENT_READY)mining.report(report);
        if(foundry!=null&&stage==Stage.CONTENT_READY)foundry.report(report);
        if(fleetChecked){
            var site=FleetSite.selected(portal.selection().content());
            boolean dark=DarkSite.selected(portal);
            int stock=dark?DarkSite.stock36(portal.effectiveTier()):site.stock36();
            report.fleet(portal.effectiveTier(),bicInhabitants.size(),
                    plan.perimeterLayout() instanceof ShipLayout ship?ship.cages().size():dark?8:3,
                    dark?9:site.count(),supplies!=null && supplies.stock!=null?stock:-1,
                    boarding==null?null:boarding.route());
            fleetChecked=false;
        }
        if(annex!=null)annex.report(report);
        if(portal.residentTrace()!=null)report.residents(portal.residentTrace());
        if(encounterPlan!=null) {
            report.encounter(budgetConfig,encounterPlan,keptHostiles,encounterPositions,
                    placedPlan==null ? encounterPlan.placed(budgetConfig,0,(a,b)->false,(a,b)->false) : placedPlan);
            if(explicitSites)report.explicitSites(portal.selection().content().encounterSites().sectors().size(),placedFeet);
            if(fieldSquad()&&fieldPositions!=null){
                report.garrison(fieldPositions.probes(),fieldPositions.surveyed(),placedFeet,kayra!=null);
                report.fieldCells(fieldPositions.clearCells(),fieldPositions.passages(),
                        fieldPositions.reserveStage(),fieldPositions.yardSites());
            }
            placedPlan=null;
            encounterPlan=null; // The batch is synchronous. Preserve one immutable summary in the report.
        }
        report.progress(stage.name(),blocks,chunkPlacements,
                structureChunks(),indexedChunks,fluidTicks.remaining());
    }
    List<PortalRecord.Site> interiorSites(){return kayra!=null?kayra.sites():sky!=null?sky.sites():aviary!=null?aviary.sites():mining!=null?mining.sites():foundry!=null?foundry.sites():dive!=null?dive.sites():interior==null?List.of():interior.sites();}
    private final Set<BlockPos> delayedSignals=new java.util.LinkedHashSet<>();
    void recordSignal(BlockPos pos){delayedSignals.add(pos.immutable());}
    void restoreSignals() {
        if(portal.phase()!=PortalRecord.Phase.READY)return;
        for(var pos:delayedSignals) {
            // Do not load a boundary neighbour solely to notify a comparator.
            if(!world.hasChunksAt(pos.offset(-2,0,-2),pos.offset(2,0,2)))continue;
            var block=world.getBlockState(pos).getBlock();
            if(block==Blocks.CHEST || block==Blocks.BARREL || block==Blocks.TRAPPED_CHEST)
                world.updateNeighbourForOutputSignal(pos,block);
        }
        delayedSignals.clear();
    }
    boolean deferInventory(ServerLevel level,BlockPos pos) {
        return supplies!=null && level==world && portal.destination()!=null && portal.phase()==PortalRecord.Phase.GENERATING
                && portal.destination().bounds().contains(pos.getX(),pos.getY(),pos.getZ());
    }

    boolean deferFluidTick(BlockPos pos,FluidState fluid) {
        return fluidTicks.defer(pos.getX(),pos.getY(),pos.getZ(),kind(fluid));
    }
    private static ConstructionFluidBuffer.Kind kind(FluidState fluid){return fluid.is(FluidTags.WATER)?ConstructionFluidBuffer.Kind.WATER:fluid.is(FluidTags.LAVA)?ConstructionFluidBuffer.Kind.LAVA:ConstructionFluidBuffer.Kind.OTHER;}

    private void recordWellEntity(Entity entity) {
        if (!(entity instanceof AreaEffectCloud cloud)) throw new IllegalStateException("Unexpected wishing well entity");
        wellClouds.add(WishingWellProbe.describe(cloud));
    }

    private void recordTreeEntity(Entity entity) {
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        treeInhabitants.add(new TreeHouseLayout.Spawn(entity.blockPosition(),type));
    }

    private void recordBanditEntity(Entity entity) {
        var type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        banditInhabitants.add(new BanditLayout.Spawn(entity.blockPosition(),type));
    }

    private void recordVillageEntity(Entity entity) {
        if (entity.getType()!=net.minecraft.world.entity.EntityType.TURTLE) throw new IllegalStateException("Unexpected original village inhabitant");
        villageTurtles.add(entity.blockPosition());
    }

    private void recordMonasteryEntity(Entity entity) {
        var type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        monasteryInhabitants.add(new MonasteryLayout.Spawn(entity.blockPosition(),type));
    }

    private void recordColiseumEntity(Entity entity) {
        var type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        coliseumInhabitants.add(new ColiseumLayout.Spawn(entity.blockPosition(),type));
    }

    private void recordBicEntity(Entity entity) {
        var type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        var spawn=new BicLayout.Spawn(entity.blockPosition(),type);
        // Match the original placement for accounting even when a low ceiling needs a vertical correction.
        if(plan.perimeterLayout() instanceof ShipLayout ship)ship.settleOfficer(world,spawn,entity);
        if(supplies!=null && supplies.stock!=null && entity instanceof net.minecraft.world.entity.decoration.ItemFrame frame)
            supplies.stock.frame(frame);
        if(plan.perimeterLayout() instanceof CaravanLayout && entity instanceof net.minecraft.world.entity.Mob clown
                && type.equals(dev.expedition.bridge.portal.CaravanSurge.CLOWN))
            dev.expedition.bridge.portal.CaravanSurge.bind(clown,portal,true,1);
        if(plan.perimeterLayout() instanceof DarkTowerLayout tower && tower.boss().equals(spawn)) {
            if(!(entity instanceof net.minecraft.world.entity.Mob boss))
                throw new IllegalStateException("Dark tower boss is not a mob");
            dev.expedition.bridge.portal.BossDefeatEvents.bindTower(boss,portal);
        }
        if((plan.perimeterLayout() instanceof HoundLayout || plan.perimeterLayout() instanceof FirewellLayout)
                && (!(entity instanceof net.minecraft.world.entity.Mob resident) || !resident.isPersistenceRequired()))
            throw new IllegalStateException("BiC resident lost persistence");
        bicInhabitants.add(spawn);
    }

    private void recordFortEntity(Entity entity) {
        var type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        fortInhabitants.add(new FortLayout.Spawn(entity.blockPosition(),type));
    }

    void step(int maxBlocks,long budgetNanos) {
        if(!world.getServer().isSameThread())throw new IllegalStateException("World writes off server thread");
        if(maxBlocks<=0 || budgetNanos<=0)throw new IllegalArgumentException("Invalid generation budget");
        long started=System.nanoTime();
        try {
            if(stage==Stage.ISLAND || stage==Stage.WATER) {
                if(kayra!=null&&!kayra.slices.ready()){
                    kayra.slices.advance(4096,started+budgetNanos/4);
                    if(!island.hasNext()&&!kayra.slices.ready())return;
                }
                var cursor=stage==Stage.ISLAND?island:water;
                var window=stage==Stage.ISLAND?terrain:basin;
                var chunk=cursor.hasNext()?cursor.peekChunk():null;
                if(chunk!=null && !window.ready(chunk,world.getServer().getTickCount()))return;
                // Only cache the read side for this one pinned chunk and step. All writes still go
                // through ServerLevel, including light, block protection and client notifications.
                var pinned=chunk!=null?world.getChunkSource().getChunkNow(chunk.x(),chunk.z()):null;
                int written=0;
                while(written<maxBlocks && (written==0 || System.nanoTime()-started<budgetNanos) && cursor.hasNext()) {
                    // Stop before the next chunk. A cold target must never be synchronously loaded
                    // by a speculative extra step. Even fallback visits at most one chunk per tick.
                    if(!chunk.equals(cursor.peekChunk()))break;
                    var c=cursor.next();var pos=new BlockPos(c.x(),c.y(),c.z());
                    var state=material(cursor.material(c));
                    var existing=pinned==null?world.getBlockState(pos):pinned.getBlockState(pos);
                    // Earlier water sources may fill later cells through fluid ticks. Never replace another fluid/block.
                    if(stage==Stage.WATER && existing.getBlock()==Blocks.WATER) {
                        if(!existing.equals(state) && !world.setBlock(pos,state,2|16))
                            throw new IllegalStateException("Failed to finish basin source at "+pos);
                        written++;continue;
                    }
                    if(!existing.isAir())
                        throw new IllegalStateException("Allocated terrain is occupied; refusing overwrite at "+pos);
                    if(!world.setBlock(pos,state,2|16))
                        throw new IllegalStateException("Failed to place island terrain at "+pos);
                    written++;blocks++;
                }
                if(!cursor.hasNext() && (kayra==null||kayra.slices.ready())) {
                    window.close();
                    stage=stage==Stage.ISLAND && plan.island().waterDepth()>0?Stage.WATER:Stage.STRUCTURE;
                    rewind();
                }
                return;
            }
            if(stage==Stage.STRUCTURE) {
                if(!placement.ready(new IslandCursor.Chunk(chunkX,chunkZ),world.getServer().getTickCount()))return;
                var chunk=new ChunkPos(chunkX,chunkZ);
                var clip=new BoundingBox(chunk.getMinBlockX(),world.getMinBuildHeight(),chunk.getMinBlockZ(),
                        chunk.getMaxBlockX(),world.getMaxBuildHeight()-1,chunk.getMaxBlockZ());
                var placementChunk=world.getChunk(chunkX,chunkZ);
                long placementStart=System.nanoTime();
                if(nativeChunk==null){
                    var region=new IslandPlacementRegion(world,placementChunk,portal.destination().bounds(),
                            clip,plan.island().levels(),portal.seed(),!plan.island().hasTerrain(),
                            kayra!=null?kayra::placed:sky!=null?sky::placed:aviary!=null?aviary::placed:plan.perimeterLayout() instanceof WishingWellLayout ? this::recordWellEntity
                                    : plan.perimeterLayout() instanceof TreeHouseLayout ? this::recordTreeEntity
                                    : plan.perimeterLayout() instanceof VillageLayout ? this::recordVillageEntity
                                    : plan.perimeterLayout() instanceof BanditLayout ? this::recordBanditEntity
                                    : plan.perimeterLayout() instanceof MonasteryLayout ? this::recordMonasteryEntity
                                    : plan.perimeterLayout() instanceof ColiseumLayout ? this::recordColiseumEntity
                                    : plan.perimeterLayout() instanceof BicLayout || fleetCrew!=null ? this::recordBicEntity
                                    : plan.perimeterLayout() instanceof FortLayout ? this::recordFortEntity : null,
                            keepEntity);
                    region.observeContainers(supplies,lootRepair);
                    region.residents(residents);
                    region.pubFrames=ResidentTrace.PUB.equals(portal.structureId());
                    if(kayra!=null)region.kayra(kayra);
                    if(sky!=null)region.sky(sky);
                    if(aviary!=null)region.aviary(aviary);
                    if(plan.mining()!=null)region.mineTracks();
                    if(kayra!=null||aviary!=null||sky!=null||foundry!=null||mining!=null||plan.perimeterLayout() instanceof ThornbornLayout)
                        nativeChunk=new NativeChunk(placementChunk,region,clip,plan.start(),portal.seed(),kayra);
                    else if(plan.perimeterLayout() instanceof ApoTowerLayout tower)
                        tower.place(region,clip,RandomSource.create(portal.seed() ^ chunk.toLong()));
                    else plan.start().placeInChunk(region,world.structureManager(),world.getChunkSource().getGenerator(),
                            RandomSource.create(portal.seed() ^ chunk.toLong()),clip,chunk);
                    if(plan.perimeterLayout() instanceof HoundLayout hounds)hounds.place(region,clip);
                }
                // Re-check the ticket and chunk identity on each continuation. Do not
                // scan inventories, increment the chunk count or advance prematurely.
                if(nativeChunk!=null){
                    if(!nativeChunk.advance(world,placementChunk,placementStart+12_000_000L)){
                        long slice=System.nanoTime()-placementStart;
                        peakSlice=Math.max(peakSlice,slice);
                        chunkWork+=slice;
                        pauses++;
                        return;
                    }
                    nativeChunk=null;
                }
                if(supplies!=null)supplies.observe(placementChunk);
                chunkPlacements++;
                long spent=System.nanoTime()-placementStart;
                peakSlice=Math.max(peakSlice,spent);
                spent+=chunkWork;
                chunkWork=0;
                totalPlacement+=spent;
                if(chunkPlacements==1)firstPlacement=spent;
                if(peakOrdinal==0||spent>peakPlacement){peakPlacement=spent;peakOrdinal=chunkPlacements;}
                if(!advance()) {
                    placement.close();
                    if(supplies!=null)supplies.plan();
                    if(filteredEntities>0)dev.expedition.bridge.ExpeditionBridge.LOGGER.info(
                            "Instance {} tier {}: encounter roster removed {} friendly/neutral template entities",
                            portal.id(),portal.selection().tier(),filteredEntities);
                    // Check explicit feet only after the actual inhabitants and access route passed inspection.
                    if(!lateEncounters)spawnReplacements();
                    // A remote pocket can accept entities before they become visible to a spatial query.
                    if (plan.perimeterLayout() instanceof WishingWellLayout well && !well.matchesClouds(wellClouds))
                        throw new IllegalStateException("Original wishing well effect chamber changed");
                    if (plan.perimeterLayout() instanceof TreeHouseLayout tree && !tree.matchesEntities(treeInhabitants,keepType))
                        throw new IllegalStateException("Original tree house inhabitants missing or misplaced");
                    if (plan.perimeterLayout() instanceof BanditLayout bandit && !bandit.matchesEntities(banditInhabitants,keepType))
                        throw new IllegalStateException("Original bandit inhabitants missing or misplaced");
                    if (plan.perimeterLayout() instanceof MonasteryLayout monastery && !monastery.matchesEntities(monasteryInhabitants,keepType))
                        throw new IllegalStateException("Original monastery inhabitants were not placed exactly");
                    if (plan.perimeterLayout() instanceof ColiseumLayout arena && !arena.matchesEntities(coliseumInhabitants,keepType))
                        throw new IllegalStateException("Original coliseum inhabitants were not placed exactly");
                    if(fleetCrew!=null && (bicInhabitants.size()!=fleetCrew.size() || !fleetCrew.equals(new HashSet<>(bicInhabitants))))
                        throw new IllegalStateException("Missing, repeated or shifted fleet crew");
                    if (fleetCrew==null && plan.perimeterLayout() instanceof BicLayout bic && !(bic instanceof CaravanLayout caravan
                            ? caravan.matchesEntities(bicInhabitants,keepType) : bic instanceof FirewellLayout well
                        ? well.matches(bicInhabitants,FirewellLayout.residents(portal.selection().content(),portal.effectiveTier()))
                        : bic instanceof HoundLayout mound
                        ? mound.matches(bicInhabitants,HoundLayout.residents(portal.selection().content(),portal.effectiveTier()))
                        : bic.matchesEntities(bicInhabitants)))
                        throw new IllegalStateException("Original BiC inhabitants or item frame missing or misplaced");
                    if (plan.perimeterLayout() instanceof FortLayout fort && !fort.matchesEntities(fortInhabitants,keepType))
                        throw new IllegalStateException("Original fort inhabitants missing or misplaced");
                    if (plan.perimeterLayout() instanceof VillageLayout village && !village.matchesTurtles(villageTurtles,keepType))
                        throw new IllegalStateException("Original village turtles missing or misplaced");
                    stage = Stage.INDEX;
                    if(kayra!=null){
                        kayra.originals();stage=Stage.INTERIOR_SITES;
                    }else if(sky!=null){
                        sky.originals();
                        stage=Stage.INTERIOR_SITES;
                    }else if(aviary!=null){
                        aviary.originals();
                        stage=Stage.INTERIOR_SITES;
                    }else if(plan.mining()!=null){
                        stage=Stage.INTERIOR_SITES;
                        mining=new MiningRoute(plan.mining(),portal,world);
                    } else if(plan.foundry()!=null){
                        stage=Stage.INTERIOR_SITES;
                        foundry=new FoundryRoute(plan.foundry(),world,portal,plan.island());
                    } else if (plan.plague() != null) {
                        stage=Stage.PLAGUE_CONTENT;
                        plagueCheck=new PlagueContentCheck(plan.plague(),world);
                    } else if (plan.lighthouse() != null) {
                        stage = Stage.PERIMETER_ROUTE;
                        perimeterStep = new LighthouseRoute(plan.lighthouse(), plan.island(),
                                portal.selection().content().exits(), new LighthouseProbe(world))::step;
                    } else if (WindmillLayout.TARGET.equals(plan.id().toString())) {
                        stage = Stage.PERIMETER_ROUTE;
                        perimeterStep = new WindmillRoute(WindmillLayout.fromRoot(plan.start()), plan.island(),
                                portal.selection().content().exits(), new WindmillProbe(world))::step;
                    } else if (plan.perimeterLayout() != null) {
                        stage = Stage.PERIMETER_ROUTE;
                        perimeterStep = plan.perimeterLayout().survey(world, plan.island(), portal.selection().content().exits());
                    } else if (plan.boarding()) {
                        stage = Stage.BOARDING;
                        boarding = new WdaBoardingJob(world,portal,plan.island());
                    } else if(plan.dive()!=null) {
                        stage=Stage.DIVE_SITES;
                        dive=new TyphonDiveSitesJob(world,plan.dive(),plan.island(),portal.selection().content().exits());
                    } else if(plan.entryMode().interior()) {
                        stage=Stage.INTERIOR_SITES;
                        interior=new WdaInteriorSitesJob(world,plan.interiorRooms(),portal.selection().content().exits(),
                                plan.entryMode()==DungeonSpec.EntryMode.START_DECK || plan.ladder()!=null || plan.mine()!=null,plan.gateBridges(),plan.ladder(),plan.mine(),plan.well());
                    }
                    rewind();
                }
                return;
            }
            if(stage==Stage.BOARDING) {
                if(boarding.step(256,budgetNanos)){stage=Stage.INDEX;rewind();}
                return;
            }
            if(stage==Stage.PLAGUE_CONTENT) {
                for(int n=0;n<256 && (n==0 || System.nanoTime()-started<budgetNanos);n++) {
                    if(plagueCheck.step()) {
                        interior=new WdaInteriorSitesJob(plan.interiorRooms(),portal.selection().content().exits(),new InteriorBlockProbe(world),world.dimension().location().toString());
                        stage=Stage.INTERIOR_SITES;break;
                    }
                }
                return;
            }
            if(stage==Stage.INTERIOR_SITES) {
                if(kayra!=null?kayra.step(false,budgetNanos):sky!=null?sky.step(false,budgetNanos):aviary!=null?aviary.step(false,budgetNanos):mining!=null?mining.step(false,budgetNanos):foundry!=null?foundry.step(128,budgetNanos):interior.step(256,budgetNanos)){stage=Stage.INDEX;rewind();}
                return;
            }
            if(stage==Stage.DIVE_SITES) {
                if(dive.step(256,budgetNanos)){stage=Stage.INDEX;rewind();}
                return;
            }
            if (stage == Stage.PERIMETER_ROUTE) {
                for (int n = 0; n < 256 && (n == 0 || System.nanoTime() - started < budgetNanos); n++) {
                    if (perimeterStep.getAsBoolean()) {
                        if(plan.perimeterLayout() instanceof PumpkinLayout pumpkin)pumpkin.bind(portal);
                        else if(plan.perimeterLayout() instanceof BicLayout bic)TowerCages.bind(world,portal,bic);
                        if(fleetCrew!=null)FleetCages.bind(world,portal,plan.perimeterLayout());
                        if(fleetCrew!=null&&plan.perimeterLayout() instanceof DarkTowerLayout dark)
                            TowerBarrels.settleDark(world,dark,portal.effectiveTier());
                        if(plan.perimeterLayout() instanceof ShipLayout){
                            boarding=new WdaBoardingJob(world,portal,plan.island());
                            stage=Stage.BOARDING;
                            rewind();
                            break;
                        }
                        if(plan.perimeterLayout() instanceof ApoTowerLayout tower) {
                            tower.adaptTrap(world,portal.selection().content(),portal.effectiveTier());
                            ApoTowerFrames.attach(world,supplies!=null && supplies.stock!=null?supplies.stock.filter(tower.frames()):tower.frames(),
                                tower.origin(),tower.rotation(),portal.destination().bounds());
                        }
                        stage = Stage.INDEX;
                        rewind();
                        break;
                    }
                }
                return;
            }
            if(stage==Stage.INDEX && indexedChunks<structureChunks()) {
                var start=plan.start();var structure=start.getStructure();
                var index=indexGrid.anchorFor(chunkX,chunkZ);var anchorPos=new ChunkPos(index.x(),index.z());
                var needed=indexed.contains(index)?null:new IslandCursor.Chunk(index.x(),index.z());
                if(!references.ready(new IslandCursor.Chunk(chunkX,chunkZ),needed,world.getServer().getTickCount()))return;
                if(needed!=null) {
                    var anchor=world.getChunk(index.x(),index.z());
                    var existing=anchor.getStartForStructure(structure);
                    if(existing!=null && existing.isValid())throw new IllegalStateException("Structure start collision; refusing overwrite");
                    // Same complete graph, one local reference per chunk; never rerun placement for the replicas.
                    anchor.setStartForStructure(structure,new StructureStart(structure,anchorPos,0,new PiecesContainer(start.getPieces())));
                    anchor.setUnsaved(true);indexed.add(index);
                }
                // Without these references WDA's full/piece spawn overrides disappear after manual placement.
                var chunk=world.getChunk(chunkX,chunkZ);
                chunk.addReferenceForStructure(structure,anchorPos.toLong());chunk.setUnsaved(true);
                if(lootRepair!=null)lootRepair.index(chunk,portal.id());
                if(supplies!=null)supplies.index(chunk);
                indexedChunks++;
                if(!advance()) {
                    references.close();
                    if(kayra!=null||sky!=null||aviary!=null||mining!=null||foundry!=null||interior!=null||dive!=null)portal.resolveWdaStartRoomArrival(interiorSites().get(0));
                    var a=portal.destination().arrival();var feet=new BlockPos(a.x(),a.y(),a.z());
                    if(!world.getBlockState(feet).isAir() || !world.getBlockState(feet.above()).isAir()
                            || !world.getBlockState(feet.below()).isFaceSturdy(world,feet.below(),Direction.UP)
                            || !world.getFluidState(feet.below()).isEmpty())
                        throw new IllegalStateException("Planned entry is obstructed; cannot release dungeon to transit");
                    if(supplies!=null)supplies.prepareMaterials();
                } else return;
            }
            if(stage==Stage.INDEX) {
                if(supplies!=null && supplies.materials!=null && !supplies.materials.done()
                        && !supplies.materials.step(world,maxBlocks,started,budgetNanos))return;
                if(!fieldsComplete && (annex!=null||fieldSquad())){
                    var doors=fieldDoors();
                    if(annex!=null&&!annex.step(doors,started,budgetNanos))return;
                    if(fieldSquad()){
                        if(fieldPositions==null){
                            var seeds=kayra!=null?kayra.layout.groups:plan.plague()!=null?LargeEncounterSites.forPlague(plan.plague(),doors,this::clearSite,12)
                                    :LargeEncounterSites.forLayout(plan.perimeterLayout(),budgetConfig);
                            fieldPositions=new FieldPositions(seeds,replacedSpawns,budgetConfig.garrison().ranks().size(),plan.plague(),
                                    budgetConfig.garrison().dense(),kayra==null?null:kayra.layout);
                            if(residents!=null&&ResidentTrace.PUB.equals(portal.structureId()))
                                fieldPositions.pubReserve(residents.fixtures(),plan.island().firstFreeY(),keptHostiles,this::pubLawn);
                        }
                        java.util.function.Predicate<BlockPos> allowed=p->LargeEncounterSites.awayFromDoors(p,doors)
                                && (annex==null||!annex.closeToFeature(p)) && (kayra==null||kayra.layout.clearApproach(p));
                        if(!fieldPositions.step(started,budgetNanos,p->allowed.test(p)&&clearSite(p),
                                p->portal.destination().bounds().contains(p.getX(),p.getY(),p.getZ())
                                        && fieldOpen(p),
                                p->allowed.test(p)&&fieldPassage(p)))return;
                    }
                    fieldsComplete=true;
                }
                if(kayra!=null)supplies.fieldAccount().endow(new SiteEndowment(KayraSite.stock36(portal.effectiveTier()),List.of()));
                if(sky!=null)supplies.fieldAccount().endow(new SiteEndowment(plan.sky().ship.stock36(portal.effectiveTier()),List.of()));
                if(aviary!=null)supplies.fieldAccount().endow(new SiteEndowment(AviarySite.stock36(portal.effectiveTier()),List.of()));
                if(mining!=null)supplies.fieldAccount().endow(plan.mining().receipt.endow(portal.effectiveTier()));
                if(foundry!=null)supplies.fieldAccount().endow(FoundryReceipt.from(plan.foundry()).endow(portal.effectiveTier()));
                if(supplies!=null)supplies.finish(world);
                if(lootRepair!=null)lootRepair.finish(portal.id());
                if(lateEncounters)spawnReplacements();
                fleetChecked=fleetCrew!=null;
                fluidTicks.beginRelease();
                stage=Stage.FLUID_RELEASE;
                return;
            }
            if(stage==Stage.FLUID_RELEASE) {
                int released=0;
                while(released<maxBlocks && fluidTicks.remaining()>0 && (released==0 || System.nanoTime()-started<budgetNanos)) {
                    released+=fluidTicks.release(1,c->{
                        var pos=new BlockPos(c.x(),c.y(),c.z());var fluid=world.getFluidState(pos);
                        if(fluidTicks.manages(kind(fluid)))world.scheduleTick(pos,fluid.getType(),fluid.is(FluidTags.LAVA)?fluid.getType().getTickDelay(world):1);
                    });
                }
                if(fluidTicks.remaining()==0){
                    if(foundry!=null)foundry.verify();
                    if(kayra!=null&&!kayra.step(true,budgetNanos))return;
                    if(sky!=null&&!sky.step(true,budgetNanos))return;
                    if(aviary!=null&&!aviary.step(true,budgetNanos))return;
                    if(mining!=null&&!mining.step(true,budgetNanos))return;
                    if(residents!=null)residents.seal();
                    stage=Stage.CONTENT_READY;
                }
            }
        } finally { maxUnitNanos=Math.max(maxUnitNanos,System.nanoTime()-started); }
    }
    private BlockState material(IslandPlan.Material layer) {
        if(plan.perimeterLayout() instanceof HoundLayout && (layer==IslandPlan.Material.GRASS || layer==IslandPlan.Material.DIRT))
            return Blocks.SANDSTONE.defaultBlockState();
        return switch(layer) {
            case GRASS -> Blocks.GRASS_BLOCK.defaultBlockState();
            case DIRT -> Blocks.DIRT.defaultBlockState();
            case STONE -> Blocks.STONE.defaultBlockState();
            case WATER -> Blocks.WATER.defaultBlockState();
        };
    }
    /**
     * Spawns the pinned hostile replacements at inspected group sites or near dropped template NPCs, after the whole structure is placed. The entire batch is validated before any
     * world write: reservation bounds, solid footing, no fluids, real collision
     * body fit and no overlap between replacements. Only strict 1:1 rosters require every spot.
     * Budget squads can under-fill. A mid-batch registration failure rolls the already
     * spawned mobs back and records the reason. Nothing re-runs on re-entry, so counts can never
     * duplicate.
     */
    private boolean fieldSquad(){return budgetConfig!=null&&budgetConfig.garrison()!=null;}
    private List<PortalRecord.Site> fieldDoors(){
        if(!interiorSites().isEmpty())return interiorSites();
        var dim=portal.destination().dimension();
        return plan.island().perimeterSites(portal.selection().content().exits()).stream()
                .map(c->new PortalRecord.Site(dim,c.x(),c.y(),c.z())).toList();
    }
    private void spawnReplacements() {
        if(replacedSpawns.isEmpty() && budgetConfig==null)return;
        var bounds=portal.destination().bounds();
        var candidates=new ArrayList<net.minecraft.world.entity.Mob>();
        List<Integer> placedSlots=null;
        // 1) Whole-batch pre-validation: no world writes before every spot is verified.
        if(budgetConfig!=null) {
            var spec=portal.selection().content();
            var layout=this.plan.perimeterLayout();
            var sectors=kayra!=null?kayra.layout.groups:explicitSites ? LargeEncounterSites.explicit(layout,spec.encounterSites())
                    : layout instanceof PumpkinLayout shrine && PumpkinSite.selected(spec) ? shrine.guards()
                    : ExternalSiteBatch.candidate(spec) ? LargeEncounterSites.external(this.plan.island())
                    : LargeEncounterSites.forLayout(layout,budgetConfig);
            boolean asylum=this.plan.plague()!=null && budgetConfig.role("elite")!=null
                    && budgetConfig.sizeBonus()==EncounterScale.L.bonus();
            if(fieldSquad()){
                sectors=fieldPositions.sectors();
                if(sectors.isEmpty() && !replacedSpawns.isEmpty())
                    dev.expedition.bridge.ExpeditionBridge.LOGGER.warn(
                            "No safe garrison sites for {} after {} probes from {} filtered entities",
                            portal.id(),fieldPositions.probes(),replacedSpawns.size());
            }
            else if(asylum) {
                var doors=interiorSites();
                if(doors.isEmpty() || !doors.get(0).equals(portal.destination().arrival()))
                    throw new IllegalStateException("Asylum encounter requires the resolved interior arrival");
                sectors=LargeEncounterSites.forPlague(this.plan.plague(),doors,this::clearSite);
            }
            // A completely obstructed layout must not fall back to filtered NPC coordinates.
            fixedSites=fieldSquad() || explicitSites || asylum || !sectors.isEmpty();
            var positions=new ArrayList<>(replacedSpawns);
            encounterPositions=fixedSites?sectors.stream().mapToInt(area->area.feet().size()).sum():positions.size();
            if(!fixedSites)positions.sort(Comparator.comparingInt((BlockPos p)->p.getX()).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ));
            var environment=EncounterBudget.environmentKey(portal.selection().content());
            var plan=EncounterBudget.select(budgetConfig,portal.seed(),keptHostiles,encounterPositions,environment,
                    portal.selection().snapshot());
            encounterPlan=plan;
            boolean pairFixture=SymbiosisSites.fixture(portal.selection().content().id(),plan);
            if(fixedSites) {
                // A bad floor is bad for every rank. Body collisions, in contrast, are mob-specific.
                var clear=new java.util.HashMap<BlockPos,Boolean>();
                var exits=explicitSites ? this.plan.island().perimeterSites(spec.exits()) : List.<BoardingRouteSearch.Cell>of();
                placedSlots=LargeEncounterSites.place(sectors,plan.squadRoles(),(slot,pos)->
                        (asylum || clear.computeIfAbsent(pos,p->(!explicitSites
                                || LargeEncounterSites.clearOfFortContent(layout,p,exits)) && clearSite(p)))
                        && tryReplacementSpot(candidates,pos,plan.squad().get(slot),plan.squadRoles().get(slot)));
            } else for(var pos:positions) {
                int slot=candidates.size();
                if(slot==plan.squad().size() && !pairFixture)break;
                if(pairFixture)slot=0; // Only identical zombies, including surplus preflight sites.
                if(bounds.contains(pos.getX(),pos.getY(),pos.getZ()))
                    tryReplacementSpot(candidates,pos,plan.squad().get(slot),plan.squadRoles().get(slot));
            }
            if(pairFixture) {
                java.util.function.BiPredicate<net.minecraft.world.entity.Mob,net.minecraft.world.entity.Mob> close=
                        (a,b)->a.distanceToSqr(b)<=dev.expedition.bridge.portal.MechanicState.SYMBIOSIS_RADIUS_SQUARED;
                if(!SymbiosisSites.prefer(candidates,close)) {
                    // Isolated tents: validate a second footing near an existing one. Never
                    // place an extra mob, replace a block or skip the normal safety checks.
                    for(var anchor:List.copyOf(candidates)) {
                        if(tryReplacementSpot(candidates,anchor.blockPosition(),plan.squad().get(1),"melee"))break;
                    }
                    if(!SymbiosisSites.prefer(candidates,close))
                        dev.expedition.bridge.ExpeditionBridge.LOGGER.warn("No safe pair in symbiosis fixture {}, refunding",portal.id());
                }
                if(candidates.size()>plan.squad().size())candidates.subList(plan.squad().size(),candidates.size()).clear();
            }
            dev.expedition.bridge.ExpeditionBridge.LOGGER.info(
                    "Instance {} tier {}: encounter budget {} planned {} points ({} deducted for retained hostiles), roles {}, mechanics {}, {} of {} members placed in preflight",
                    portal.id(),portal.selection().tier(),plan.budget(),plan.usedBudget(),plan.pointsDeducted(),
                    plan.byRole(),plan.byMechanic(),candidates.size(),plan.squad().size());
        } else {
            for(var pos:replacedSpawns) {
                if(!bounds.contains(pos.getX(),pos.getY(),pos.getZ()))
                    throw new IllegalStateException("Replacement position outside reserved space at "+pos);
                int index=EncounterPolicy.replacementIndex(replacementRoster,portal.seed(),pos.getX(),pos.getY(),pos.getZ());
                if(!tryReplacementSpot(candidates,pos,replacementRoster.get(index),null))
                    throw new IllegalStateException("No safe replacement footing within two blocks of "+pos);
            }
        }
        // 2) All spots verified; spawn the batch with rollback on any mid-batch failure.
        if(placedSlots==null)placedSlots=java.util.stream.IntStream.range(0,candidates.size()).boxed().toList();
        var actual=encounterPlan==null ? null : encounterPlan.placedSlots(budgetConfig,placedSlots,
                (guard,ally)->candidates.get(guard).distanceToSqr(candidates.get(ally))
                        <=dev.expedition.bridge.portal.MechanicState.GUARD_RADIUS_SQUARED,
                (a,b)->candidates.get(a).distanceToSqr(candidates.get(b))
                        <=dev.expedition.bridge.portal.MechanicState.SYMBIOSIS_RADIUS_SQUARED);
        var spawned=new ArrayList<Entity>();
        try {
            for(int i=0;i<candidates.size();i++) {
                var mob=candidates.get(i);
                // Mechanics bind once at first generation; reloads and re-entries never re-apply.
                if(actual!=null) {
                    if(!actual.squadRoles().get(i).equals("boss") && portal.reinforcementLimit()>0)
                        dev.expedition.bridge.portal.ReinforcementEvents.bind(mob,portal);
                    int guard=actual.guards().get(i);
                    int partner=actual.symbionts().get(i);
                    dev.expedition.bridge.portal.MechanicState.bind(mob,portal.id(),actual,i,
                            guard<0 ? null : candidates.get(guard).getUUID(),
                            partner<0 ? null : candidates.get(partner).getUUID());
                    if(plan.perimeterLayout() instanceof CaravanLayout)
                        dev.expedition.bridge.portal.CaravanSurge.bind(mob,portal,false,
                                actual.registry().nativeCount(actual.squad().get(i))+actual.squadMechanics().get(i).size()+(guard<0?0:1));
                    // P1 special-mob families (SPECIAL_MOB_COMPAT.md): siamese skeletons,
                    // phantom creepers and mutant zombies bind a family identity before their
                    // native splits/copies/summons can fire.
                    dev.expedition.bridge.portal.SpecialMobFamily.bindRoot(mob,portal);
                }
                // Direct creation skips the vanilla equipment initialization.
                if(mob instanceof Skeleton skeleton) {
                    skeleton.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.BOW));
                    skeleton.setDropChance(EquipmentSlot.MAINHAND,0.0f);
                }
                mob.setPersistenceRequired();
                if(fieldSquad())dev.expedition.bridge.portal.FieldWatch.stage(mob,portal);
                if(!world.addFreshEntity(mob))throw new IllegalStateException("Server rejected hostile replacement at "+mob.blockPosition());
                spawned.add(mob);
            }
            // Guardian-side mirror of the settled links, after every squad member is bound.
            // The guardian follow goal and the read-only state view read this mirror.
            if(actual!=null) {
                for(int i=0;i<candidates.size();i++) {
                    int guard=actual.guards().get(i);
                    if(guard>=0)dev.expedition.bridge.portal.MechanicState.addGuardedUnit(
                            candidates.get(guard),candidates.get(i).getUUID());
                }
            }
        } catch(RuntimeException failure) {
            for(var mob:spawned)mob.discard();
            throw new IllegalStateException("Hostile replacement batch failed after "+spawned.size()+" of "
                    +candidates.size()+" placements; the "+spawned.size()+" already spawned were rolled back: "+failure.getMessage(),failure);
        }
        // Initialize only after the whole batch succeeded. Zero attempts is an observable state.
        if(actual!=null)for(var mob:candidates)
            dev.expedition.bridge.portal.SpecialMobFamily.registerOpening(mob,portal);
        if(explicitSites||fieldSquad())placedFeet=candidates.stream().map(Entity::blockPosition)
                .map(q->new BoardingRouteSearch.Cell(q.getX(),q.getY(),q.getZ())).toList();
        placedPlan=actual;
        spawnedReplacements=candidates.size();
        dev.expedition.bridge.ExpeditionBridge.LOGGER.info(
                "Instance {} tier {}: {} filtered template entities, {} persistent hostile encounters",
                portal.id(),portal.selection().tier(),replacedSpawns.size(),spawnedReplacements);
    }
    private boolean tryReplacementSpot(List<net.minecraft.world.entity.Mob> candidates,BlockPos pos,String selected,String role) {
        if(role==null) {
            if(!EncounterPolicy.reviewedReplacement(selected))
                throw new IllegalStateException("Unreviewed replacement in saved encounter roster: "+selected);
        } else if(!EncounterPolicy.reviewedRole(role,selected)) {
            throw new IllegalStateException("Unreviewed budget mob in saved encounter roster: "+selected);
        }
        var id=net.minecraft.resources.ResourceLocation.parse(selected);
        var type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(id);
        if(type==null)throw new IllegalStateException("Replacement roster entity is not registered: "+id);
        var created=type.create(world);
        if(!(created instanceof net.minecraft.world.entity.Mob mob))
            throw new IllegalStateException("Replacement roster entity is not a mob: "+id);
        if("boss".equals(role)) {
            // Final-death attribution for the persisted encounter completion; rewards stay with B4.
            dev.expedition.bridge.portal.BossDefeatEvents.bind(mob,portal,candidates.size(),selected);
        }
        long h=portal.seed() ^ (pos.getX()*0x9E3779B97F4A7C15L) ^ (pos.getY()*0xC2B2AE3D27D4EB4FL) ^ (pos.getZ()*0x165667B19E3779F9L);
        if(!findReplacementFooting(mob,pos,Math.floorMod(h,360),candidates))
            return false;
        candidates.add(mob);
        return true;
    }
    private boolean findReplacementFooting(net.minecraft.world.entity.Mob mob, BlockPos origin, float yaw,
                                           List<net.minecraft.world.entity.Mob> candidates) {
        var bounds=portal.destination().bounds();
        // Template entities can have fractional feet positions or lack full-block support.
        // Try the original cell first, then search a small deterministic neighborhood.
        for(var pos:fixedSites ? List.of(origin) : BlockPos.withinManhattan(origin,2,2,2)) {
            if(!bounds.contains(pos.getX(),pos.getY()-1,pos.getZ())
                    || !bounds.contains(pos.getX(),pos.getY()+1,pos.getZ()))continue;
            var footing=pos.below();
            if(!world.getBlockState(footing).isFaceSturdy(world,footing,Direction.UP))continue;
            mob.moveTo(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5,yaw,0.0f);
            var body=mob.getBoundingBox();
            var min=BlockPos.containing(body.minX,body.minY,body.minZ);
            var max=BlockPos.containing(Math.nextDown(body.maxX),Math.nextDown(body.maxY),Math.nextDown(body.maxZ));
            if(!bounds.contains(min.getX(),min.getY(),min.getZ())
                    || !bounds.contains(max.getX(),max.getY(),max.getZ())
                    || !world.noCollision(mob,body)
                    || ((explicitSites||fieldSquad()) && !world.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,body).isEmpty())
                    || candidates.stream().anyMatch(other->other.getBoundingBox().intersects(body)))continue;
            boolean dry=true;
            for(var cell:BlockPos.betweenClosed(min,max)) {
                if(!world.getFluidState(cell).isEmpty()) {
                    dry=false;
                    break;
                }
            }
            if(dry)return true;
        }
        return false;
    }
    private boolean pubLawn(BlockPos pos){
        var box=plan.island().building();
        int x=pos.getX(),z=pos.getZ();
        if(x<=box.minX()||x>=box.maxX()||z<=box.minZ()||z>=box.maxZ())return false;
        for(var p:BlockPos.betweenClosed(pos.offset(-1,0,-1),pos.offset(1,0,1))){
            if(!world.getBlockState(p.below()).is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)
                    ||!world.getBlockState(p).isAir()||!world.getBlockState(p.above()).isAir())return false;
        }
        return true;
    }
    // WDA seats use dry wall signs for armrests. They have no collision,
    // but are not air. Never consider the sign itself a valid spawn cell.
    private boolean fieldOpen(BlockPos pos){
        var state=world.getBlockState(pos);
        return state.isAir()||ResidentTrace.PUB.equals(portal.structureId())
                &&state.getBlock() instanceof net.minecraft.world.level.block.WallSignBlock
                &&state.getFluidState().isEmpty()&&state.getCollisionShape(world,pos).isEmpty();
    }
    private boolean fieldPassage(BlockPos pos) {
        var bounds=portal.destination().bounds();
        var entry=portal.destination().arrival();
        if(pos.distSqr(new BlockPos(entry.x(),entry.y(),entry.z()))<144
                || !bounds.contains(pos.getX(),pos.getY()-1,pos.getZ())
                || !bounds.contains(pos.getX(),pos.getY()+1,pos.getZ()))return false;
        var floor=world.getBlockState(pos.below());
        if(!floor.getFluidState().isEmpty() || dev.expedition.bridge.portal.SafeLanding.hazardous(floor)
                || !(floor.is(net.minecraft.world.level.block.Blocks.DIRT_PATH)
                    || floor.isFaceSturdy(world,pos.below(),Direction.UP)))return false;
        return fieldOpen(pos)&&fieldOpen(pos.above());
    }
    private boolean clearSite(BlockPos pos) {
        var entry=portal.destination().arrival();
        if(pos.distSqr(new BlockPos(entry.x(),entry.y(),entry.z()))<144)return false;
        return LargeEncounterSites.clearFootprint(pos,(cell,floor,body)->{
            if(!portal.destination().bounds().contains(cell.getX(),cell.getY(),cell.getZ()))return false;
            var block=world.getBlockState(cell);
            if(!block.getFluidState().isEmpty() || dev.expedition.bridge.portal.SafeLanding.hazardous(block))return false;
            if(floor)return block.isFaceSturdy(world,cell,Direction.UP);
            return !body || block.isAir();
        });
    }
    private void rewind() { chunkX=minChunkX;chunkZ=minChunkZ; }
    private boolean advance() {
        if(++chunkX>maxChunkX){chunkX=minChunkX;chunkZ++;}
        return chunkZ<=maxChunkZ;
    }
}
