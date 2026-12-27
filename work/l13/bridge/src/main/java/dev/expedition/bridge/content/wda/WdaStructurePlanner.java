package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import org.dimdev.dimdoors.world.ModDimensions;
import java.util.*;

/** Calls the registered original generator, including WDA's custom keep/lighthouse implementations. */
public final class WdaStructurePlanner {
    private long graphStart,graphEnd;
    void describe(dev.expedition.bridge.diagnostics.WdaBuildReport report,long start,long end){
        report.nativePlanning(graphStart-start,graphEnd-graphStart,end-graphEnd);
    }
    /** Environment inputs are explicit catalog choices, not inferred from tier or silently fixed balance defaults. */
    public record Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface,int waterDepth,boolean boarding,DungeonSpec.EntryMode entryMode) {
        public Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface) {
            this(firstFreeY,padding,rim,foundationDepth,surface,0,false,DungeonSpec.EntryMode.PERIMETER);
        }
        public Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface,int waterDepth) {
            this(firstFreeY,padding,rim,foundationDepth,surface,waterDepth,false,DungeonSpec.EntryMode.PERIMETER);
        }
        public Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface,int waterDepth,boolean boarding) {
            this(firstFreeY,padding,rim,foundationDepth,surface,waterDepth,boarding,DungeonSpec.EntryMode.PERIMETER);
        }
        public Environment {new DungeonSpec.Environment(firstFreeY,padding,rim,foundationDepth,surface,waterDepth,boarding,entryMode);}
    }

    /** Read-only planning evidence, not proof of placement, traversal, loot or combat correctness. */
    public record Inspection(String structure,long seed,int pieces,int terrainMatchingPieces,BlockBounds building,
                             BlockBounds complete,int requiredHeight,int availableHeight,boolean heightFits,
                             long terrainBoxVolumeUpperBound,long islandChunkFootprint) {}

    public WdaStructurePlan prepare(MinecraftServer server,ResourceLocation id,long seed,Environment environment) {
        return prepare(server,id,seed,environment,null);
    }
    WdaStructurePlan prepare(MinecraftServer server,ResourceLocation id,long seed,Environment environment,
                             dev.expedition.bridge.domain.FleetSite fleet) {
        var plan=plan(server,id,seed,environment,fleet);var target=server.getLevel(ModDimensions.DUNGEON);
        ReservationGeometry.plan(plan.island().completeBounds(),16,target.getMinBuildHeight(),target.getMaxBuildHeight());
        return plan;
    }

    public Inspection inspect(MinecraftServer server,ResourceLocation id,long seed,Environment environment) {
        var plan=plan(server,id,seed,environment);var island=plan.island();var bounds=island.completeBounds();
        var target=server.getLevel(ModDimensions.DUNGEON);int required=bounds.expand(16).height(),available=target.getHeight();
        var terrain=island.terrainBounds();
        long volume=island.hasTerrain()?Math.multiplyExact(Math.multiplyExact((long)terrain.width(),terrain.depth()),terrain.height()):0;
        long chunks=Math.multiplyExact((long)Math.floorDiv(bounds.maxX(),16)-Math.floorDiv(bounds.minX(),16)+1,
                (long)Math.floorDiv(bounds.maxZ(),16)-Math.floorDiv(bounds.minZ(),16)+1);
        int matching=(int)plan.start().getPieces().stream().map(p->(PoolElementStructurePiece)p)
                .filter(p->p.getElement().getProjection()==StructureTemplatePool.Projection.TERRAIN_MATCHING).count();
        return new Inspection(id.toString(),seed,plan.start().getPieces().size(),matching,island.building(),bounds,
                required,available,required<=available,volume,chunks);
    }

    private WdaStructurePlan plan(MinecraftServer server,ResourceLocation id,long seed,Environment environment) {
        return plan(server,id,seed,environment,null);
    }
    private WdaStructurePlan plan(MinecraftServer server,ResourceLocation id,long seed,Environment environment,
                                  dev.expedition.bridge.domain.FleetSite fleet) {
        boolean ship=fleet!=null && fleet!=dev.expedition.bridge.domain.FleetSite.LOOKOUT;
        boolean keep=KayraSite.target(id.toString())&&environment.entryMode()==DungeonSpec.EntryMode.START_ROOM;
        var sky=SkySite.find(id.toString());
        if(sky!=null)SkyLayout.validate(server.getResourceManager(),sky);
        boolean aviary=AviarySite.target(id.toString());
        if(aviary)AviaryLayout.validate(server.getResourceManager());
        boolean mining=MiningSite.target(id.toString());
        if(mining)MiningLayout.validate(server.getResourceManager());
        boolean foundry=FoundrySite.target(id.toString());
        if(foundry)FoundryLayout.validate(server.getResourceManager());
        if(ship)ShipLayout.validate(server.getResourceManager(),fleet);
        if(!server.isSameThread())throw new IllegalStateException("Structure planning off server thread");
        // Match catalog bounds even when a diagnostic command supplies values directly.
        new DungeonSpec.Environment(environment.firstFreeY(),environment.padding(),environment.rim(),environment.foundationDepth(),environment.surface(),environment.waterDepth(),environment.boarding(),environment.entryMode());
        var bic=BicPilot.forTarget(id.toString());
        var apo=ApoTowerPilot.forTarget(id.toString());
        if(bic==null && apo==null && !id.getNamespace().equals("dungeons_arise"))throw new IllegalArgumentException("Unsupported structure "+id);
        if(bic!=null)BicResources.forPilot(bic).validate(server);
        BlimpLadderLayout.validateMode(id.toString(),environment.entryMode());
        MushroomMineLayout.validateMode(id.toString(),environment.entryMode());
        ScorchedWellLayout.validateMode(id.toString(),environment.entryMode());
        TyphonDiveLayout.validateMode(id.toString(),environment.entryMode());
        boolean village = id.toString().equals(VillageLayout.TARGET);
        boolean bandit = id.toString().equals(BanditLayout.TARGET);
        boolean monastery = id.toString().equals(MonasteryLayout.TARGET);
        boolean hind = id.toString().equals(HindLayout.TARGET);
        boolean infested = id.toString().equals(InfestedLayout.TARGET);
        boolean shiraz = id.toString().equals(ShirazLayout.TARGET);
        boolean thornborn = id.toString().equals(ThornbornLayout.TARGET);
        boolean plague = id.toString().equals(PlagueLayout.TARGET);
        if(plague) PlagueLayout.validateEnvironment(environment);
        boolean coliseum = id.toString().equals(ColiseumLayout.TARGET);
        boolean towers = id.toString().equals(BanditTowersLayout.TARGET);
        boolean fort = id.toString().equals(FortLayout.TARGET);
        boolean pub = id.toString().equals(PubLayout.TARGET);
        boolean temple = id.toString().equals(TempleLayout.TARGET);
        boolean treeHouse = id.toString().equals(TreeHouseLayout.TARGET);
        boolean giantMushroom = id.toString().equals(GiantMushroomLayout.TARGET);
        boolean wishingWell = id.toString().equals(WishingWellLayout.TARGET);
        boolean fishingHut = id.toString().equals(FishingHutLayout.TARGET);
        boolean isLighthouse = id.toString().equals(LighthouseLayout.TARGET);
        if (isLighthouse) LighthouseLayout.validateEnvironment(environment.surface(), environment.entryMode(), environment.boarding());
        var world=server.overworld();var target=server.getLevel(ModDimensions.DUNGEON);
        if(target==null)throw new IllegalStateException("Dungeon dimension unavailable");
        if(keep){
            // The original single-element pool names the empty list. Do not bypass
            // any data-pack override while splitting off ordinary dry blocks.
            if(!server.registryAccess().registryOrThrow(Registries.PROCESSOR_LIST)
                    .getOrThrow(net.minecraft.resources.ResourceKey.create(Registries.PROCESSOR_LIST,ResourceLocation.parse("minecraft:empty")))
                    .list().isEmpty())throw new IllegalArgumentException("Modified keep processors");
            KayraSite.height(target.getHeight());
            KayraLayout.validate(server.getResourceManager());
        }
        var registries=server.registryAccess();
        var gaps=WdaKnownResourceGaps.missing(id.toString(),
                pool->registries.registryOrThrow(Registries.TEMPLATE_POOL).containsKey(ResourceLocation.parse(pool)),
                template->{var key=ResourceLocation.parse(template);return server.getResourceManager()
                        .getResource(ResourceLocation.fromNamespaceAndPath(key.getNamespace(),"structures/"+key.getPath()+".nbt")).isPresent();});
        if(!gaps.isEmpty())throw new IllegalArgumentException("Known upstream resource gaps remain; explicit repair required, no partial building: "+gaps);
        Structure structure=registries.registryOrThrow(Registries.STRUCTURE).get(id);
        if(structure==null)throw new IllegalArgumentException("Unknown structure "+id);
        var type=registries.registryOrThrow(Registries.STRUCTURE_TYPE).getKey(structure.type());
        if(type==null || !(type.toString().equals("minecraft:jigsaw") || type.toString().equals("dungeons_arise:generic_structures")))
            throw new IllegalArgumentException("Unsupported structure generator "+type);
        boolean aerial=environment.surface()==IslandPlan.Surface.VOID;
        if ((mining || foundry || bic!=null || apo!=null || id.toString().equals(BathhouseLayout.TARGET) || fishingHut || wishingWell || giantMushroom || treeHouse || temple || pub || village || bandit || towers || coliseum || monastery || hind || infested || plague || shiraz || thornborn || fort) && !type.toString().equals("minecraft:jigsaw"))
            throw new IllegalArgumentException("Expected the original jigsaw generator for " + id);
        if(keep&&!type.toString().equals("dungeons_arise:generic_structures"))
            throw new IllegalArgumentException("Changed keep generator");
        if (isLighthouse && !type.toString().equals("dungeons_arise:generic_structures")) {
            throw new IllegalArgumentException("Lighthouse requires the native custom height check");
        }
        String wellPool = "";
        if(aerial || wishingWell || foundry || mining) {
            var encoded=Structure.DIRECT_CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE,registries),structure)
                    .getOrThrow(false,message->{throw new IllegalArgumentException(message);});
            if(!(encoded instanceof CompoundTag tag))throw new IllegalArgumentException("Uninspectable structure definition");
            if(foundry && (!"dungeons_arise:underworld/foundry/foundry_start".equals(tag.getString("start_pool"))
                    ||tag.getInt("size")!=6||tag.getInt("max_distance_from_center")!=106||tag.contains("project_start_to_heightmap")
                    ||tag.getBoolean("use_expansion_hack")))throw new IllegalArgumentException("Changed foundry generator");
            if(sky!=null&&(!SkyLayout.pool(sky).equals(tag.getString("start_pool"))
                    ||tag.getInt("size")!=7||tag.getInt("max_distance_from_center")!=114||tag.getBoolean("use_expansion_hack")))
                throw new IllegalArgumentException("Changed airship generator");
            if(aviary&&(!"dungeons_arise:eerie/aviary/aviary_start".equals(tag.getString("start_pool"))
                    ||tag.getInt("size")!=7||tag.getInt("max_distance_from_center")!=114||tag.getBoolean("use_expansion_hack")))
                throw new IllegalArgumentException("Changed aviary generator");
            if(mining && (!"dungeons_arise:underworld/mining_system/mining_system_main".equals(tag.getString("start_pool"))
                    ||tag.getInt("size")!=7||tag.getInt("max_distance_from_center")!=104||tag.contains("project_start_to_heightmap")
                    ||tag.getBoolean("use_expansion_hack")))throw new IllegalArgumentException("Changed mine generator");
            if (wishingWell) wellPool = tag.getString("start_pool");
            if (aerial) AerialContentPolicy.validate(id.toString(),type.toString(),tag.contains("project_start_to_heightmap"));
        }
        var source=world.getChunkSource();
        var terrain=new PlanningTerrain(source.getGenerator().getBiomeSource(),environment.firstFreeY(),
                world.getMinBuildHeight(),world.getHeight(),environment.waterDepth(),aerial);
        graphStart=System.nanoTime();
        var start=structure.generate(registries,terrain,terrain.getBiomeSource(),source.randomState(),
                server.getStructureManager(),seed,new ChunkPos(0,0),0,world,biome->true);
        graphEnd=System.nanoTime();
        if(!start.isValid())throw new IllegalStateException("Native generator returned no building for "+id);
        BlockBounds complete=WdaStructurePlan.bounds(start.getBoundingBox());
        boolean windmill = id.toString().equals(WindmillLayout.TARGET);
        boolean merchantCamp = id.toString().equals(MerchantCampLayout.TARGET);
        boolean illagerCamp = id.toString().equals(IllagerCampLayout.TARGET);
        boolean groundHouse = id.toString().equals(GroundHouseLayout.PRAIRIE) || id.toString().equals(GroundHouseLayout.MUSHROOM);
        var bath = id.toString().equals(BathhouseLayout.TARGET) ? new BathhousePlanner(registries) : null;
        var banditPlanner = bandit ? new BanditPlanner() : null;
        var monasteryPlanner = monastery ? new MonasteryPlanner() : null;
        var hindPlanner = hind ? new HindPlanner() : null;
        var infestedPlanner = infested ? new InfestedPlanner() : null;
        var shirazPlanner = shiraz ? new ShirazPlanner() : null;
        var thornbornPlanner = thornborn ? new ThornbornPlanner() : null;
        var plaguePlanner = plague ? new PlaguePlanner() : null;
        var coliseumPlanner = coliseum ? new ColiseumPlanner() : null;
        var towersPlanner = towers ? new BanditTowersPlanner() : null;
        var fortPlanner = fort ? new FortPlanner() : null;
        var villagePlanner = village ? new VillagePlanner(registries) : null;
        var pubPlanner = pub ? new PubPlanner(registries) : null;
        var expectedPerimeterElement = fishingHut ? LegacySinglePoolElement.class : SinglePoolElement.class;
        var perimeterPieces = new ArrayList<WdaTemplatePiece>();
        var audited=new IdentityHashMap<StructurePoolElement,CompoundTag>();
        for(var piece:start.getPieces()) {
            if(!(piece instanceof PoolElementStructurePiece pool)
                    || (pool.getElement().getClass()!=SinglePoolElement.class && pool.getElement().getClass()!=LegacySinglePoolElement.class))
                throw new IllegalStateException("Unsupported piece; refusing partial placement: "+piece.getClass().getName());
            if(apo!=null) {
                ApoTowerResources.validateElement(apo,registries,pool.getElement());
                perimeterPieces.add(new WdaTemplatePiece(apo.target,pool.getPosition(),pool.getRotation(),
                        WdaStructurePlan.bounds(pool.getBoundingBox()),false));
                continue;
            }
            if(bic!=null) {
                BicResources.forPilot(bic).validateElement(registries,pool.getElement());
                perimeterPieces.add(new WdaTemplatePiece(bic.template,pool.getPosition(),pool.getRotation(),
                        WdaStructurePlan.bounds(pool.getBoundingBox()),false));
                continue;
            }
            // Repeated keep cage instances share the same immutable pool element.
            // The location, rotation, frame and socket checks below still run for every piece.
            var tag=keep?audited.computeIfAbsent(pool.getElement(),e->validateElement(server,registries,e))
                    :validateElement(server,registries,pool.getElement());
            if (keep || sky!=null || aviary || mining || foundry || ship || windmill || merchantCamp || illagerCamp || groundHouse || fishingHut || wishingWell || giantMushroom || treeHouse || temple || pub || village || bandit || towers || coliseum || monastery || hind || infested || plague || shiraz || thornborn || fort || bath != null) {
                if (bath != null) bath.read(server, pool, tag);
                else if (pubPlanner != null) pubPlanner.read(server,pool,tag);
                else if (villagePlanner != null) villagePlanner.validate(pool,tag);
                else if (pool.getElement().getClass() != (sky!=null&&SkyLayout.legacy(tag.getString("location"))?LegacySinglePoolElement.class:expectedPerimeterElement) || !tag.getString("processors").equals("minecraft:empty")
                        || !registries.registryOrThrow(Registries.PROCESSOR_LIST).get(ResourceLocation.parse("minecraft:empty")).list().isEmpty())
                    throw new IllegalArgumentException("Expected original unprocessed single pieces for " + id);
                if (banditPlanner != null) banditPlanner.read(server,pool,tag);
                if (monasteryPlanner != null) monasteryPlanner.read(server,pool,tag,perimeterPieces.size());
                if (hindPlanner != null) hindPlanner.read(server,pool,tag);
                if (infestedPlanner != null) infestedPlanner.read(server,pool,tag,perimeterPieces.size());
                if (shirazPlanner != null) shirazPlanner.read(server,pool,tag,perimeterPieces.size());
                if (thornbornPlanner != null) thornbornPlanner.read(server,pool,tag,perimeterPieces.size());
                if (plaguePlanner != null) plaguePlanner.read(server,pool,tag,perimeterPieces.size());
                if (coliseumPlanner != null) coliseumPlanner.read(server,pool,tag);
                if (towersPlanner != null) towersPlanner.read(server,pool,tag,perimeterPieces.size());
                if (fortPlanner != null) fortPlanner.read(server,pool,tag,perimeterPieces.size());
                perimeterPieces.add(new WdaTemplatePiece(tag.getString("location"), pool.getPosition(), pool.getRotation(),
                        WdaStructurePlan.bounds(pool.getBoundingBox()), pool.getElement().getProjection() == StructureTemplatePool.Projection.TERRAIN_MATCHING));
            }
            if(aerial && pool.getElement().getProjection()!=StructureTemplatePool.Projection.RIGID)
                throw new IllegalArgumentException("Terrain-matching aerial piece requires separate adaptation; no flattening or omission");
            // Terrain matching's native GravityProcessor replaces Y with heightmap - 1 + template local Y.
            // Keep original bounds for native semantics, but reserve the entire actual placement envelope too.
            if(pool.getElement().getProjection()==StructureTemplatePool.Projection.TERRAIN_MATCHING) {
                var box=piece.getBoundingBox();
                int height=pool.getElement().getSize(server.getStructureManager(),pool.getRotation()).getY();
                complete=IslandPlan.union(complete,new BlockBounds(box.minX(),environment.firstFreeY()-1,box.minZ(),
                        box.maxX(),Math.addExact(environment.firstFreeY(),height)-2,box.maxZ()));
            }
        }
        if (windmill) WindmillLayout.validate(perimeterPieces, environment);
        PerimeterLayout perimeterLayout = null;
        if(ship)perimeterLayout=ShipLayout.inspect(fleet,perimeterPieces,environment);
        if (apo!=null) perimeterLayout=ApoTowerResources.pins(apo).prepare(apo,
                ApoTowerLayout.root(apo,perimeterPieces,environment),target,seed);
        if (bic!=null) perimeterLayout = switch(bic) {
            case HOUNDS -> HoundLayout.inspect(perimeterPieces,environment);
            case FIREWELL -> FirewellLayout.inspect(perimeterPieces,environment);
            case PUMPKIN -> PumpkinLayout.inspect(perimeterPieces,environment);
            case CARAVAN -> CaravanLayout.inspect(perimeterPieces,environment);
            case DARK_TOWER -> DarkTowerLayout.inspect(perimeterPieces,environment);
            case LOOKOUT -> LookoutLayout.inspect(perimeterPieces,environment);
        };
        if (perimeterLayout instanceof HoundLayout hounds) complete=IslandPlan.union(complete,hounds.shelter());
        if (perimeterLayout instanceof PumpkinLayout pumpkin) complete=IslandPlan.union(complete,pumpkin.arena());
        if (merchantCamp) perimeterLayout = MerchantCampLayout.inspect(perimeterPieces, environment);
        if (illagerCamp) perimeterLayout = IllagerCampLayout.inspect(perimeterPieces, environment);
        if (groundHouse) perimeterLayout = GroundHouseLayout.inspect(id.toString(), perimeterPieces, environment);
        if (banditPlanner != null) perimeterLayout = BanditLayout.inspect(perimeterPieces,environment,banditPlanner.features);
        if (monasteryPlanner != null) perimeterLayout = MonasteryLayout.inspect(perimeterPieces,environment,monasteryPlanner.sockets,monasteryPlanner.features);
        if (hindPlanner != null) perimeterLayout = HindLayout.inspect(perimeterPieces,environment,hindPlanner.features);
        if (infestedPlanner != null) perimeterLayout = InfestedLayout.inspect(perimeterPieces,environment,infestedPlanner.sockets,infestedPlanner.features);
        if (shirazPlanner != null) perimeterLayout = ShirazLayout.inspect(perimeterPieces,environment,shirazPlanner.sockets,shirazPlanner.features);
        if (thornbornPlanner != null) perimeterLayout = ThornbornLayout.inspect(perimeterPieces,environment,thornbornPlanner.sockets,thornbornPlanner.features);
        if (coliseumPlanner != null) perimeterLayout = ColiseumLayout.inspect(perimeterPieces,environment,coliseumPlanner.devices);
        if (towersPlanner != null) perimeterLayout = BanditTowersLayout.inspect(perimeterPieces,environment,towersPlanner.sockets,towersPlanner.features);
        if (fortPlanner != null) perimeterLayout = FortLayout.inspect(perimeterPieces,environment,fortPlanner.sockets,fortPlanner.features);
        if (village) perimeterLayout = VillageLayout.inspect(perimeterPieces,environment);
        if (pubPlanner != null) perimeterLayout = PubLayout.inspect(perimeterPieces,environment,pubPlanner.loot);
        if (temple) perimeterLayout = TempleLayout.inspect(perimeterPieces, environment);
        if (treeHouse) perimeterLayout = TreeHouseLayout.inspect(perimeterPieces, environment);
        if (giantMushroom) perimeterLayout = GiantMushroomLayout.inspect(perimeterPieces, environment);
        if (wishingWell) perimeterLayout = WishingWellLayout.inspect(wellPool, perimeterPieces, environment,
                WishingWellLayout.sources(server, perimeterPieces.get(0).id()));
        if (fishingHut) perimeterLayout = FishingHutLayout.inspect(perimeterPieces, environment);
        if (bath != null) perimeterLayout = BathhouseLayout.inspect(perimeterPieces, environment, bath.sockets, bath.waterSources);
        var ladder=environment.entryMode()==DungeonSpec.EntryMode.START_LADDER?BlimpLadderPlanner.prepare(server,start,complete):null;
        var mine=environment.entryMode()==DungeonSpec.EntryMode.START_MINE?MushroomMinePlanner.prepare(server,start,complete):null;
        var well=environment.entryMode()==DungeonSpec.EntryMode.START_WELL?ScorchedWellPlanner.prepare(server,start):null;
        var lighthouse = isLighthouse ? LighthousePlanner.prepare(server, start, environment.firstFreeY(), complete) : null;
        // Special rigid graphs retain every native coordinate; derive only their audited background ground height.
        var forge=foundry?FoundryLayout.inspect(perimeterPieces,environment):null;
        var citadel=keep?KayraLayout.inspect(perimeterPieces,environment):null;
        var airship=sky==null?null:SkyLayout.inspect(sky,perimeterPieces,environment);
        var gallery=aviary?AviaryLayout.inspect(perimeterPieces,environment):null;
        var tracks=mining?MiningLayout.inspect(perimeterPieces,environment):null;
        int groundY=(foundry||mining)?FoundrySite.roof(complete):well!=null?well.groundY():mine!=null?mine.groundY():ladder!=null?ladder.foot().y():environment.firstFreeY();
        if (lighthouse != null) groundY = lighthouse.groundY();
        if (perimeterLayout instanceof MonasteryLayout monasteryLayout) groundY = monasteryLayout.groundY();
        if (perimeterLayout instanceof InfestedLayout infestedLayout) groundY = infestedLayout.groundY();
        if (perimeterLayout instanceof ShirazLayout palace) groundY = palace.groundY();
        if (perimeterLayout instanceof ThornbornLayout thornbornLayout) groundY = thornbornLayout.groundY();
        if (perimeterLayout instanceof ColiseumLayout arena) groundY = arena.groundY();
        if (perimeterLayout instanceof BanditTowersLayout towerLayout) groundY = towerLayout.groundY();
        if (perimeterLayout instanceof TreeHouseLayout tree) groundY = tree.groundY();
        if (perimeterLayout instanceof PubLayout pubLayout) groundY = pubLayout.groundY();
        var island=new IslandPlan(complete,groundY,environment.padding(),environment.rim(),
                environment.foundationDepth(),environment.surface(),environment.waterDepth());
        var dive=environment.entryMode()==DungeonSpec.EntryMode.SHORE_DIVE?TyphonDivePlanner.prepare(server,start,island):null;
        var plagueLayout=plaguePlanner==null?null:PlagueLayout.inspect(perimeterPieces,environment,complete,plaguePlanner.sockets,plaguePlanner.features);
        List<InteriorRoom> rooms=new ArrayList<>();
        if(foundry||mining){
            InteriorRoom.requireRockCover(island);
        } else if(plagueLayout!=null) {
            InteriorRoom.requireRockCover(island);
            rooms.addAll(plagueLayout.rooms());
        } else if(environment.entryMode().interior() && dive==null && !aviary && sky==null && !keep) {
            if(!aerial && ladder==null && mine==null && well==null)InteriorRoom.requireRockCover(island);
            int index=0;
            for(var piece:start.getPieces()) {
                var pool=(PoolElementStructurePiece)piece;var bounds=WdaStructurePlan.bounds(piece.getBoundingBox());
                List<BoardingRouteSearch.Cell> passages=new ArrayList<>();
                if(pool.getElement().getProjection()==StructureTemplatePool.Projection.RIGID && bounds.width()>=5 && bounds.depth()>=5 && bounds.height()>=4) {
                    // Reading joints neither places templates nor consumes the generator's random stream.
                    for(var joint:pool.getElement().getShuffledJigsawBlocks(server.getStructureManager(),pool.getPosition(),pool.getRotation(),RandomSource.create(seed ^ index))) {
                        if(joint.nbt()!=null && (aerial || mine!=null || joint.nbt().getString("final_state").equals("minecraft:air"))
                                && JigsawBlock.getFrontFacing(joint.state()).getAxis().isHorizontal()) {
                            var p=joint.pos();passages.add(new BoardingRouteSearch.Cell(p.getX(),p.getY(),p.getZ()));
                        }
                    }
                }
                if(index++==0 && passages.isEmpty() && ladder==null && mine==null && well==null)throw new IllegalArgumentException("Starting piece has no audited horizontal passage; no substitute start room");
                if(!passages.isEmpty())rooms.add(new InteriorRoom(bounds,passages));
            }
        }
        var gateBridges=aerial && AerialContentPolicy.needsGateBridge(id.toString())?MechanicalBridgePlanner.prepare(server,start):null;
        return new WdaStructurePlan(id,start,island,environment.boarding(),environment.entryMode(),rooms,gateBridges,ladder,mine,well,dive,lighthouse,perimeterLayout,plagueLayout,
                WdaLootRepair.sites(id.toString(),perimeterPieces)).foundry(forge).mining(tracks).aviary(gallery).sky(airship).kayra(citadel);
    }

    private CompoundTag validateElement(MinecraftServer server,RegistryAccess registries,StructurePoolElement element) {
        var encoded=StructurePoolElement.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE,registries),element)
                .getOrThrow(false,message->{throw new IllegalArgumentException(message);});
        if(!(encoded instanceof CompoundTag tag) || !tag.contains("processors",Tag.TAG_STRING))
            throw new IllegalArgumentException("Inline/unknown processor lists require an explicit bounds audit");
        if(!tag.contains("location",Tag.TAG_STRING))throw new IllegalArgumentException("Inline structure template requires explicit audit");
        var location=ResourceLocation.parse(tag.getString("location"));
        var template=server.getStructureManager().get(location);
        // Vanilla getOrCreate can cache an empty template for missing assets during planning. Never silently accept it.
        if(template.isEmpty() || template.get().getSize().getX()<=0 || template.get().getSize().getY()<=0 || template.get().getSize().getZ()<=0)
            throw new IllegalArgumentException("Missing or empty native structure template; refusing partial building: "+location);
        var processors=registries.registryOrThrow(Registries.PROCESSOR_LIST).get(ResourceLocation.parse(tag.getString("processors")));
        if(processors==null)throw new IllegalArgumentException("Unresolved structure processors");
        for(var processor:processors.list())if(!(processor instanceof RuleProcessor))
            throw new IllegalArgumentException("Unaudited positional processor: "+processor.getClass().getName());
        return tag;
    }
}
