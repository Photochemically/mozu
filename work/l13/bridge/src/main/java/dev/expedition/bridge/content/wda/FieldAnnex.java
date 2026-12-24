package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.phys.AABB;
import java.io.*;
import java.util.*;

/** Runs once after the native routes, before the portal becomes usable. No player revisits enter here. */
final class FieldAnnex {
    private final ServerLevel world;
    private final PortalRecord portal;
    private final WdaStructurePlan plan;
    private final IslandPlan island;
    private final int x0,z0,width,depth,y;
    private final GrassSurvey ground;
    private final GemLedger.Account budget;
    private final List<BlockBounds> occupied=new ArrayList<>();
    private final List<String> placed=new ArrayList<>();
    private final List<String> unfunded=new ArrayList<>();
    private final List<String> exhausted=new ArrayList<>();
    private final List<String> obstructed=new ArrayList<>();
    private final List<FieldTrace.Plot> verified=new ArrayList<>();
    private final UUID run;
    private UUID residentId;
    private FieldTrace.Point claimedStation;
    private Set<BlockPos> stationBlocks=Set.of();
    private boolean inspecting,sealed;
    private final FieldWindow chunks;
    private final BlockBounds area;
    private final List<IslandCursor.Chunk> tiles;
    private final Map<String,Integer> rejected=new TreeMap<>();
    private int cursor,next,clearColumns;
    private String lastBlockage;
    private GrassSurvey.Result result;
    private GrassSurvey.Window window;
    private boolean houseDone;
    private BlockPos houseOrigin;
    private FieldTemplates.Site house;
    private int waiting;

    void report(dev.expedition.bridge.diagnostics.WdaBuildReport report) {
        if(!inspecting)return;
        report.field(portal.selection().field(),house==null?null:house.id(),houseDone,
                result,placed,budget!=null,unfunded,exhausted);
        report.fieldSurvey(chunks.requests(),chunks.cold(),chunks.waits(),clearColumns,rejected,lastBlockage);
        if(sealed)report.fieldTrace(portal.fieldTrace(),obstructed,window);
    }

    FieldAnnex(ServerLevel world,PortalRecord portal,WdaStructurePlan plan,GemLedger.Account budget,UUID run,
               TerrainChunkWindow.Access access){
        chunks=new FieldWindow(access);
        this.run=run;
        this.budget=budget;
        if(budget!=null)budget.beginField(portal);
        this.world=world;this.portal=portal;this.plan=plan;this.island=plan.island();y=island.firstFreeY();
        var b=island.building();
        // The career annex needs a wider apron. Ignore all additional land for rolls.
        int edge=Math.min(island.padding(),8)+island.rim()-1;
        x0=b.minX()-edge;z0=b.minZ()-edge;
        width=b.width()+2*edge;depth=b.depth()+2*edge;
        ground=new GrassSurvey(width,depth);
        area=new BlockBounds(x0,y,z0,x0+width-1,y,z0+depth-1);
        tiles=FieldWindow.tiles(area);
        if(portal.selection().hasHouse()){
            house=FieldTemplates.house(portal.selection().field(),portal.seed());
            houseOrigin=new BlockPos(b.maxX()+4,y-house.buried(),b.minZ()-11);
        }else houseDone=true;
    }

    private BlockBounds box(FieldTemplates.Site site,BlockPos start){
        return new BlockBounds(start.getX(),start.getY(),start.getZ(),start.getX()+site.width()-1,
                start.getY()+site.height()-1,start.getZ()+site.depth()-1);
    }
    boolean closeToFeature(BlockPos pos){
        for(var b:occupied)if(pos.getX()>=b.minX()-3 && pos.getX()<=b.maxX()+3
                && pos.getZ()>=b.minZ()-3 && pos.getZ()<=b.maxZ()+3)return true;
        return false;
    }
    boolean step(List<PortalRecord.Site> doors,long started,long nanos) {
        if(sealed)return true;
        inspecting=true;
        if(!houseDone){
            if(!ready(house,houseOrigin))return false;
            if(waiting==0){
                place(house,houseOrigin);
                waiting=1;
                return false; // POI updates may be queued until the server thread resumes.
            }
            if(!resident()){
                if(++waiting>40)throw new IllegalStateException("No claimable career station in "+house.id());
                return false;
            }
            houseDone=true;
            release();
            return false;
        }
        if(cursor<tiles.size()){
            int batchStart=(cursor/FieldWindow.LIMIT)*FieldWindow.LIMIT;
            int end=Math.min(tiles.size(),batchStart+FieldWindow.LIMIT);
            if(!chunks.ready(tiles.subList(batchStart,end),world.getServer().getTickCount()))return false;
            do {
                var tile=tiles.get(cursor);
                var chunk=loaded(tile.x(),tile.z());
                FieldWindow.scan(area,tile,(x,z)->{
                    var column=island.column(x,z);
                    if(column==null)return;
                    String reason=column.bottom()>y-4?"shallow":obstruction(chunk,x,z);
                    if(reason==null)clearColumns++;
                    else rejected.merge(reason,1,Integer::sum);
                    ground.sample(x-x0,z-z0,reason==null);
                });
                cursor++;
            }while(cursor<end && System.nanoTime()-started<nanos);
            if(cursor==end)release();
            return false;
        }
        if(result==null){
            var b=island.building();
            ground.protectWalk(b.minX()-x0,b.minZ()-z0,b.width(),b.depth());
            // Preserve full original footprints including paths, hidden basements and machinery.
            for(var piece:plan.start().getPieces()){
                var box=piece.getBoundingBox();
                ground.exclude(box.minX()-x0,box.minZ()-z0,box.getXSpan(),box.getZSpan(),1);
            }
            for(var site:occupied)ground.exclude(site.minX()-x0,site.minZ()-z0,site.width(),site.depth(),4);
            for(var door:doors)ground.exclude(door.x()-x0,door.z()-z0,1,1,6);
            int tier=portal.effectiveTier();
            var options=FieldTemplates.graves(tier,budget!=null);
            if(budget!=null){
                for(var site:options)if(!budget.permits(site.name()))unfunded.add(site.name());
                options=options.stream().filter(site->!unfunded.contains(site.name())).toList();
            }
            window=ground.window(x0,y,z0);
            result=ground.plan(tier,portal.seed(),options);
            ExpeditionBridge.LOGGER.info("Field {} usable {}/{} chance {}/10000, career {}, memorials {}",
                    portal.id(),result.usable(),result.ground(),result.chancePerTenThousand(),
                    house==null?"-":house.id(),result.plots());
            return false;
        }
        if(next<result.plots().size()){
            var plot=result.plots().get(next);
            var site=FieldTemplates.ALL.get(plot.site().name());
            if(budget==null || budget.permits(site.id())){
                var start=new BlockPos(x0+plot.x(),y-site.buried(),z0+plot.z());
                if(!ready(site,start))return false;
                place(site,start);
            }else exhausted.add(site.id());
            release();
            next++;
            return false;
        }
        portal.bindFieldTrace(new FieldTrace(portal.id(),portal.destination().nativePocketId(),portal.seed(),
                run,verified,residentId,claimedStation));
        sealed=true;
        return true;
    }
    void release(){chunks.close();}
    private boolean ready(FieldTemplates.Site site,BlockPos start){
        var b=box(site,start);
        // Outside sites already have a verdict. Do not request those chunks; let
        // conflict reject the house or skip an optional grave without writing.
        return !portal.destination().bounds().contains(b)
                || chunks.ready(FieldWindow.tiles(b),world.getServer().getTickCount());
    }
    private LevelChunk loaded(int cx,int cz){
        var chunk=world.getChunkSource().getChunkNow(cx,cz);
        if(chunk==null)throw new IllegalStateException("Lost held field chunk "+cx+","+cz);
        return chunk;
    }
    private String obstruction(LevelChunk chunk,int x,int z){
        // Level.getHeight returns minBuildHeight for an absent chunk. ChunkAccess returns
        // the highest occupied block instead of the first free Y.
        if(chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15)!=y-1)return "height";
        var surface=new BlockPos(x,y-1,z);
        if(!chunk.getBlockState(surface).is(Blocks.GRASS_BLOCK))return "grass";
        if(!chunk.getBlockState(surface.below()).is(Blocks.DIRT))return "upperDirt";
        if(!chunk.getBlockState(surface.below(2)).is(Blocks.DIRT))return "lowerDirt";
        return null;
    }
    private String conflict(BlockBounds b){
        if(!portal.destination().bounds().contains(b))return "outside reservation";
        if(occupied.stream().anyMatch(b::intersects))return "occupied plot";
        var living=world.getEntitiesOfClass(LivingEntity.class,new AABB(b.minX(),b.minY(),b.minZ(),
                b.maxX()+1,b.maxY()+1,b.maxZ()+1));
        if(!living.isEmpty())return "living entity at "+living.get(0).blockPosition();
        for(int x=b.minX();x<=b.maxX();x++)for(int z=b.minZ();z<=b.maxZ();z++){
            var chunk=loaded(x>>4,z>>4);
            var reason=obstruction(chunk,x,z);
            if(reason!=null){
                var p=new BlockPos(x,y-1,z);
                return reason+" at "+p+" top="+chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15)
                        +" layers="+chunk.getBlockState(p)+"/"+chunk.getBlockState(p.below())+"/"+chunk.getBlockState(p.below(2));
            }
        }
        return null;
    }
    private void place(FieldTemplates.Site site,BlockPos start){
        var b=box(site,start);
        var reason=conflict(b);
        if(reason!=null){
            lastBlockage=site.id()+" "+reason;
            if(site.house())throw new IllegalStateException("Blocked required house at "+start+": "+lastBlockage);
            obstructed.add(site.id());
            ExpeditionBridge.LOGGER.info("Skipped memorial in {}: {}",portal.id(),lastBlockage);
            return;
        }
        try {
            byte[] bytes=BicResources.read(world.getServer(),site.resource(),site.hash());
            var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            var template=world.getServer().getStructureManager().readStructure(nbt);
            if(!template.getSize().equals(new Vec3i(site.width(),site.height(),site.depth())))
                throw new IllegalStateException("Template size drift "+site.id());
            var settings=new StructurePlaceSettings().setIgnoreEntities(false)
                    .addProcessor(BlockIgnoreProcessor.STRUCTURE_BLOCK).addProcessor(JigsawReplacementProcessor.INSTANCE);
            long seed=portal.seed()^site.id().hashCode();
            settings.setRandom(RandomSource.create(seed));
            if(!template.placeInWorld(world,start,start,settings,RandomSource.create(seed),2))
                throw new IllegalStateException("Failed complete field placement "+site.id());
            verifyPlacement(site,start,nbt);
            var plot=new FieldTrace.Plot(site.id(),point(start));
            var stations=new HashSet<BlockPos>();
            for(var mark:FieldMarkers.read(nbt,plot)){
                if(mark.role()!=FieldMarkers.Role.STATION&&mark.role()!=FieldMarkers.Role.MEMORIAL)continue;
                var pos=FieldInspection.pos(mark.at());
                if(!FieldInspection.matches(mark,world.getBlockState(pos)))
                    throw new IllegalStateException("Missing career or memorial landmark in "+site.id()+" at "+pos);
                if(mark.role()==FieldMarkers.Role.STATION)stations.add(pos);
            }
            if(site.house())stationBlocks=Set.copyOf(stations);
            verified.add(plot);
            occupied.add(b);
            if(!site.house()){
                if(budget!=null)budget.memorial(site.id());
                placed.add(site.id());
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
    }

    // The structure API can report success even if individual block entities were refused.
    // Never open a loot table for verification. Only graves have fixed pre-filled slots.
    private void verifyPlacement(FieldTemplates.Site site,BlockPos start,CompoundTag root){
        int beds=0,crates=0,stock=0;
        for(var raw:root.getList("blocks",Tag.TAG_COMPOUND)){
            var block=(CompoundTag)raw;
            if(!block.contains("nbt",Tag.TAG_COMPOUND))continue;
            var tag=block.getCompound("nbt");
            var loc=block.getList("pos",Tag.TAG_INT);
            var at=start.offset(loc.getInt(0),loc.getInt(1),loc.getInt(2));
            if(site.house()){
                if(tag.getString("id").equals("minecraft:bed") && world.getBlockState(at).getBlock() instanceof BedBlock)beds++;
                if(tag.getString("id").equals("immersiveengineering:woodencrate")
                        && world.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity crate){
                    if(budget!=null){
                        var saved=crate.saveWithoutMetadata();
                        var table=saved.getString("LootTable");
                        var key=new TechSupplies.Site(at.getX(),at.getY(),at.getZ(),table);
                        if(!EngineerLoot.ROOT.equals(table) || !GemFill.careerCrate(crate)
                                || !budget.stamp(portal,key,saved.getLong("LootTableSeed"),crate.getPersistentData()))
                            throw new IllegalStateException("Unverified career crate at "+at);
                        crate.setChanged();
                        world.getChunkAt(at).setUnsaved(true);
                    }
                    crates++;
                }
                continue;
            }
            var items=tag.getList("Items",Tag.TAG_COMPOUND);
            if(items.isEmpty())continue;
            if(!(world.getBlockEntity(at) instanceof net.minecraft.world.Container chest) || tag.contains("LootTable"))
                throw new IllegalStateException("Missing fixed stock at "+at);
            for(var entry:items){
                var item=(CompoundTag)entry;
                int slot=item.getByte("Slot")&255;
                if(slot>=chest.getContainerSize())throw new IllegalStateException("Invalid grave slot");
                var actual=chest.getItem(slot);
                if(actual.getCount()!=item.getByte("Count")
                        || !BuiltInRegistries.ITEM.getKey(actual.getItem()).toString().equals(item.getString("id")))
                    throw new IllegalStateException("Changed grave stock in "+site.id()+" at "+at+" slot "+slot);
            }
            stock++;
        }
        if(site.house()?beds!=2||crates!=2:stock==0)throw new IllegalStateException("Incomplete field site "+site.id());
    }

    private static FieldTrace.Point point(BlockPos p){return new FieldTrace.Point(p.getX(),p.getY(),p.getZ());}
    private boolean resident(){
        var job=BuiltInRegistries.VILLAGER_PROFESSION.getOptional(ResourceLocation.parse(
                "immersiveengineering:"+portal.selection().field())).orElseThrow();
        var b=box(house,houseOrigin);
        var poi=world.getPoiManager();
        var claimed=poi.take(job.heldJobSite(),(type,p)->stationBlocks.contains(p),houseOrigin,20);
        if(claimed.isEmpty())return false;
        var station=claimed.get();
        boolean added=false;
        try {
            Villager villager=Objects.requireNonNull(EntityType.VILLAGER.create(world));
            villager.setVillagerData(new VillagerData(VillagerType.PLAINS,job,1));
            villager.setPersistenceRequired();
            villager.addTag(FieldOffers.RESIDENT);
            var brain=villager.getBrain();
            brain.setMemory(MemoryModuleType.JOB_SITE,GlobalPos.of(world.dimension(),station));
            villager.refreshBrain(world);
            for(var p:BlockPos.withinManhattan(station,4,1,4)){
                if(!b.contains(p.getX(),p.getY(),p.getZ()) || !world.getBlockState(p).isAir()
                        || !world.getBlockState(p.above()).isAir()
                        || !world.getBlockState(p.below()).isFaceSturdy(world,p.below(),Direction.UP))continue;
                villager.moveTo(p.getX()+0.5,p.getY(),p.getZ()+0.5,0,0);
                if(!world.noCollision(villager,villager.getBoundingBox()))continue;
                if(!world.addFreshEntity(villager))throw new IllegalStateException("Career resident rejected");
                added=true;
                residentId=villager.getUUID();
                claimedStation=point(station);
                return true;
            }
            throw new IllegalStateException("No safe career resident footing");
        }finally{if(!added)poi.release(station);}
    }
}
