package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.diagnostics.WdaBuildReport;
import dev.expedition.bridge.domain.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import static dev.expedition.bridge.content.wda.AviaryGallery.Part;

/** One construction transaction. No on-load hooks and no rewards or repair on revisits. */
final class AviaryRun {
    final AviarySlices slices=new AviarySlices();
    private final AviaryLayout layout;
    private final PortalRecord portal;
    private final ServerLevel world;
    private final InteriorBlockProbe probe;
    private final Set<BlockPos> shelves,pedestals=new HashSet<>(),crystals=new HashSet<>();
    private final Set<BlockPos> books=new HashSet<>(),stone=new HashSet<>();
    private final Block archive,rock;
    private int guardians,stands,turtles;
    private final Set<BlockPos> paintings=new HashSet<>();
    private int phase,fixture;
    private Iterator<Map.Entry<BlockPos,Part>> cells;
    AviaryRun(AviaryLayout layout,PortalRecord portal,ServerLevel world){
        this.layout=layout;this.portal=portal;this.world=world;probe=new InteriorBlockProbe(world);
        shelves=Set.copyOf(layout.shelves.subList(0,AviarySite.shelves(portal.effectiveTier())));
        for(var p:layout.crystals)pedestals.add(p.below());
        archive=block("archive_shelf");rock=block("aviary_obsidian");
        cells=AviaryGallery.PLAN.cells.entrySet().iterator();
    }
    private static Block block(String path){
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("expedition_bridge:"+path)).orElseThrow();
    }
    BlockState convert(BlockPos pos,BlockState state){
        if(state.is(Blocks.BOOKSHELF)){
            books.add(pos.immutable());
            if(!shelves.contains(pos))return archive.defaultBlockState();
        }
        if(state.is(Blocks.OBSIDIAN)){
            stone.add(pos.immutable());
            if(!pedestals.contains(pos))return rock.defaultBlockState();
        }
        return state;
    }
    BlockPos anchor(net.minecraft.world.entity.decoration.Painting canvas){
        var anchor=layout.paintingAnchors.get(canvas.getPos());
        if(anchor==null)throw new IllegalStateException("Unknown aviary painting "+canvas.getPos());
        canvas.setPos(anchor.getX(),anchor.getY(),anchor.getZ());
        return anchor;
    }
    boolean keep(Entity entity){
        if(entity.getType()==EntityType.TURTLE)return portal.effectiveTier()==1;
        if(entity.getType()==EntityType.END_CRYSTAL){
            var p=entity.blockPosition();
            // Two records are duplicates at negative local coordinates in adjacent templates.
            if(!layout.crystals.contains(p))throw new IllegalStateException("Unexpected crystal "+p);
            return !crystals.contains(p);
        }
        return entity.getType()==EntityType.ARMOR_STAND||entity.getType()==EntityType.PAINTING;
    }
    void placed(Entity entity){
        if(entity.getType()==EntityType.END_CRYSTAL){
            if(!crystals.add(entity.blockPosition()))throw new IllegalStateException("Duplicate aviary crystal");
        }else if(entity instanceof net.minecraft.world.entity.decoration.Painting canvas){
            if(!paintings.add(canvas.getPos()))throw new IllegalStateException("Repeated aviary painting");
        }
        else if(entity.getType()==EntityType.ARMOR_STAND)stands++;
        else if(entity.getType()==EntityType.TURTLE)turtles++;
    }
    void originals(){
        slices.finish();
        if(!crystals.equals(layout.crystals)||stands!=8||paintings.size()!=16||turtles!=(portal.effectiveTier()==1?1:0)
                ||books.size()!=1572||stone.size()!=955||!books.containsAll(shelves)||!stone.containsAll(pedestals))
            throw new IllegalStateException("Incomplete aviary stock "+books.size()+"/"+stone.size()+
                    " residents "+crystals.size()+"/"+stands+"/"+paintings+"/"+turtles);
    }
    private void require(BlockPos p,boolean ok){
        if(!ok)throw new IllegalStateException("Unsafe or changed aviary feature at "+p+" phase "+phase);
    }
    private void fixture(AviaryLayout.Fixture f){
        var p=f.pos();var state=world.getBlockState(p);
        if(AviarySite.table(f.kind())){
            require(p,state.is(f.kind().equals(AviarySite.BARREL)?Blocks.BARREL:Blocks.CHEST)
                    &&world.getBlockEntity(p) instanceof RandomizableContainerBlockEntity box
                    &&f.kind().equals(box.saveWithoutMetadata().getString("LootTable")));
        }else if(layout.cages.containsKey(p)){
            require(p,world.getBlockEntity(p) instanceof SpawnerBlockEntity);
            var cage=(SpawnerBlockEntity)world.getBlockEntity(p);
            var spawn=cage.saveWithId().getCompound("SpawnData");
            var mob=spawn.getCompound("entity");
            boolean passenger=layout.cages.get(p).endsWith("guardian_3");
            var riders=mob.getList("Passengers",10);
            require(p,f.kind().equals(mob.getString("id"))&&!spawn.contains("custom_spawn_rules")
                    &&(passenger?riders.size()==1&&riders.getCompound(0).getString("id").equals("minecraft:guardian"):riders.isEmpty()));
            if(f.kind().equals("minecraft:creeper"))require(p,mob.getBoolean("powered"));
            var mark=new CompoundTag();
            mark.putUUID("Portal",portal.id());mark.putLong("Source",p.asLong());
            mark.putString("Initial",f.kind());mark.putBoolean("Guardian",passenger);
            if(phase==0){
                if(passenger)guardians++;
                cage.getPersistentData().put(FleetCages.KEY,mark);cage.setChanged();
            }else require(p,mark.equals(cage.getPersistentData().get(FleetCages.KEY)));
        }else{
            require(p,BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("minecraft:"+f.kind()));
            if(f.count()>0){
                require(p,world.getBlockEntity(p) instanceof DropperBlockEntity);
                var contents=world.getBlockEntity(p).saveWithoutMetadata().getList("Items",10);
                require(p,contents.size()==f.count());
                for(int i=0;i<contents.size();i++){
                    var stack=contents.getCompound(i);
                    require(p,stack.getString("id").equals("minecraft:lingering_potion")&&stack.getByte("Count")==1
                            &&stack.getCompound("tag").getString("Potion").equals(f.potion()));
                }
            }
        }
    }
    private BlockState block(Part part){
        return switch(part){
            case FLOOR -> Blocks.DARK_OAK_PLANKS.defaultBlockState();
            case EDGE,WALL -> Blocks.PURPLE_TERRACOTTA.defaultBlockState();
            case LIGHT -> Blocks.SHROOMLIGHT.defaultBlockState();
            case RAIL -> Blocks.PURPLE_STAINED_GLASS.defaultBlockState();
            case LADDER -> Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,layout.rotation.rotate(Direction.SOUTH));
            default -> throw new IllegalArgumentException("Not a construction site");
        };
    }
    private void cell(Map.Entry<BlockPos,Part> entry){
        var p=layout.at(entry.getKey());var part=entry.getValue();
        var live=world.getBlockState(p);
        if(part==Part.SUPPORT){
            require(p,live.isFaceSturdy(world,p,Direction.UP)&&live.getFluidState().isEmpty()
                    &&!live.hasBlockEntity()&&!live.is(Blocks.MAGMA_BLOCK));
        }else if(part==Part.CLEAR||phase==0)require(p,live.isAir()&&live.getFluidState().isEmpty());
        else{
            var expected=block(part);
            if(phase==1)require(p,live.isAir()&&expected.canSurvive(world,p)
                    &&world.setBlock(p,expected,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE));
            else require(p,live==expected&&live.canSurvive(world,p));
        }
    }
    // Pass 0 checks all planned cells without writing the gallery. Pass 1 places support before rungs.
    // Pass 2 re-reads after scheduled water release, before any exit is committed.
    boolean step(boolean verify,long nanos){
        if(phase>=3||verify!=(phase==2))throw new IllegalStateException("Aviary phase mismatch");
        long start=System.nanoTime();
        for(int i=0;i<128&&(i==0||System.nanoTime()-start<nanos);i++){
            if(phase!=1&&fixture<layout.fixtures.size()){fixture(layout.fixtures.get(fixture++));continue;}
            if(cells.hasNext()){cell(cells.next());continue;}
            if(phase!=0){
                for(var p:AviaryGallery.DOORS){
                    var door=layout.at(p);
                    require(door,InteriorSiteSearch.clearPlatform(new BoardingRouteSearch.Cell(door.getX(),door.getY(),door.getZ()),probe));
                }
                for(var p:shelves)require(p,world.getBlockState(p).is(Blocks.BOOKSHELF));
                for(var p:pedestals)require(p,world.getBlockState(p).is(Blocks.OBSIDIAN));
            }
            phase++;fixture=0;
            cells=AviaryGallery.PLAN.cells.entrySet().iterator();
            if(phase>=2)return true;
        }
        return false;
    }
    List<PortalRecord.Site> sites(){
        return AviaryGallery.DOORS.stream().map(layout::at).map(p->new PortalRecord.Site(world.dimension().location().toString(),
                p.getX(),p.getY(),p.getZ())).toList();
    }
    void report(WdaBuildReport report){
        if(phase!=3)throw new IllegalStateException("Unverified aviary");
        var view=new JsonObject();
        view.add("plannedExits",new Gson().toJsonTree(sites()));
        slices.describe(view);
        view.addProperty("rotation",layout.rotation.name());
        view.addProperty("rise",AviaryGallery.PLAN.rise);
        view.addProperty("landings",AviaryGallery.LEVELS.size());
        view.addProperty("paintings",paintings.size());view.addProperty("armorStands",stands);
        view.addProperty("originalShelves",books.size());view.addProperty("originalObsidian",stone.size());
        view.addProperty("contacts",AviaryGallery.PLAN.landings.size());
        view.addProperty("checkedCells",AviaryGallery.PLAN.cells.size());
        view.addProperty("crystals",crystals.size());view.addProperty("cages",layout.cages.size());
        view.addProperty("riders",guardians);view.addProperty("turtles",turtles);
        view.addProperty("shelves",shelves.size());view.addProperty("obsidian",pedestals.size());
        view.addProperty("stock36",AviarySite.stock36(portal.effectiveTier()));
        report.aviary(view);
    }
}
