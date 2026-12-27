package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import java.util.*;
import dev.expedition.bridge.diagnostics.WdaBuildReport;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;

/** Temporary state of one keep. Never reconstruct cages, treasure, guards or stock on re-entry. */
final class KayraRun {
    final KayraLayout layout;
    final KayraSlices slices;
    private final ServerLevel world;
    private final net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template;
    private final PortalRecord portal;
    private final int tier;
    private final InteriorBlockProbe probe;
    private final Set<BlockPos> art=new HashSet<>();
    private final List<Runnable> fixtures=new ArrayList<>();
    private final Map<Block,Trim> trim=new IdentityHashMap<>();
    private int frogs,phase,fixture,index,chunks;
    private static final class Trim {
        final Block substitute;
        final Set<BlockPos> retained;
        final int expected;
        int seen,kept;
        Trim(Block substitute,Set<BlockPos> retained,int expected){
            this.substitute=substitute;this.retained=retained;this.expected=expected;
        }
    }
    KayraRun(KayraLayout layout,PortalRecord portal,ServerLevel world){
        this.layout=layout;this.world=world;this.portal=portal;
        tier=portal.effectiveTier();probe=new InteriorBlockProbe(world);
        slices=new KayraSlices(layout.fixtures,tier);
        template=world.getServer().getStructureManager().get(ResourceLocation.parse(KayraLayout.MAIN)).orElseThrow();
        slices.bind(layout.base,layout.rotation,((KayraSlices.Source)template).expedition$keepPalette());
        for(var e:KayraLayout.DATA.getAsJsonObject("stock").entrySet()){
            var name=e.getKey();
            var raw=e.getValue().getAsJsonObject();
            var original=block("minecraft:"+name);
            var replacement=block("expedition_bridge:"+switch(name){
                case "bookshelf" -> "archive_shelf";
                case "bone_block","coal_block","gold_block" -> "sky_"+name;
                default -> "keep_"+name;
            });
            var keep=new HashSet<BlockPos>();
            int max=KayraSite.keep(name,tier);
            for(var p:raw.getAsJsonArray("first").asList().subList(0,max)){
                var at=layout.at(KayraLayout.vec(p));
                keep.add(at);fixtures.add(()->check(at,world.getBlockState(at).is(original)));
            }
            trim.put(original,new Trim(replacement,keep,raw.get("count").getAsInt()));
        }
        layout.boxes.forEach(b->fixtures.add(()->{
            var p=b.pos();var state=world.getBlockState(p);
            check(p,state.is(Blocks.CHEST)&&b.half().equals(state.getValue(ChestBlock.TYPE).getSerializedName())
                    &&world.getBlockEntity(p) instanceof ChestBlockEntity be
                    &&b.table().equals(be.saveWithoutMetadata().getString("LootTable")));
        }));
        layout.fixtures.forEach((pos,expected)->fixtures.add(()->{
            var p=layout.at(pos);
            check(p,world.getBlockState(p).is(expected.barrel()?Blocks.BARREL:Blocks.DISPENSER)
                    &&world.getBlockEntity(p) instanceof RandomizableContainerBlockEntity);
        }));
        layout.cages.forEach(c->fixtures.add(()->cage(c)));
    }
    private static Block block(String id){
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow();
    }
    private void check(BlockPos p,boolean ok){
        if(!ok)throw new IllegalStateException("Invalid keep site at "+p+" phase "+phase);
    }
    BlockState convert(BlockPos p,BlockState state){
        var t=trim.get(state.getBlock());
        if(t==null)return state;
        t.seen++;
        if(t.retained.contains(p)){t.kept++;return state;}
        var result=t.substitute.defaultBlockState();
        return state.hasProperty(RotatedPillarBlock.AXIS)
                ?result.setValue(RotatedPillarBlock.AXIS,state.getValue(RotatedPillarBlock.AXIS)):result;
    }
    BlockPos anchor(Painting canvas){
        var anchor=Objects.requireNonNull(layout.paintings.get(canvas.getPos()),"Unrecognized keep painting");
        canvas.setPos(anchor.getX(),anchor.getY(),anchor.getZ());return anchor;
    }
    boolean keep(Entity e){
        if(e.getType()==EntityType.FROG)return tier==1;
        if(!(e instanceof Painting))throw new IllegalStateException("Unexpected keep inhabitant");
        return true;
    }
    void placed(Entity e){
        if(e instanceof Painting canvas)check(canvas.getPos(),art.add(canvas.getPos()));
        else frogs++;
    }
    void originals(){
        chunks=slices.verify();
        if(!art.equals(new HashSet<>(layout.paintings.values()))||frogs!=(tier==1?24:0))
            throw new IllegalStateException("Incomplete keep inhabitants");
        for(var t:trim.values())if(t.seen!=t.expected||t.kept!=t.retained.size())
            throw new IllegalStateException("Keep stock changed "+t.substitute+" "+t.seen+"/"+t.expected);
    }
    private void cage(KayraLayout.Cage c){
        var p=c.pos();
        check(p,world.getBlockEntity(p) instanceof SpawnerBlockEntity);
        var be=(SpawnerBlockEntity)world.getBlockEntity(p);
        var mob=be.saveWithId().getCompound("SpawnData").getCompound("entity");
        var riders=mob.getList("Passengers",10);
        check(p,mob.getString("id").equals(c.mob())&&(c.rider().isEmpty()?riders.isEmpty():
                riders.size()==1&&c.rider().equals(riders.getCompound(0).getString("id"))));
        var mark=new CompoundTag();
        mark.putUUID("Portal",portal.id());mark.putLong("Source",p.asLong());
        mark.putString("Initial",c.mob());mark.putString("KeepPassenger",c.rider());
        if(phase==0){be.getPersistentData().put(FleetCages.KEY,mark);be.setChanged();}
        else check(p,mark.equals(be.getPersistentData().get(FleetCages.KEY)));
    }
    private void cell(KayraLayout.Cell c){
        var p=c.pos();var state=world.getBlockState(p);
        if(c.role().equals("support")){
            check(p,state.isFaceSturdy(world,p,Direction.UP)&&state.getFluidState().isEmpty()&&!state.hasBlockEntity());
        }else if(c.role().equals("air")||phase==0)check(p,state.isAir()&&state.getFluidState().isEmpty());
        else{
            var block=switch(c.role()){
                case "wall" -> Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();
                case "back","floor" -> Blocks.DARK_OAK_PLANKS.defaultBlockState();
                case "light" -> Blocks.SHROOMLIGHT.defaultBlockState();
                case "ladder_north","ladder_south" -> Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,
                        layout.rotation.rotate(c.role().endsWith("north")?Direction.NORTH:Direction.SOUTH));
                default -> throw new IllegalArgumentException("Unknown keep route part");
            };
            if(phase==1)check(p,state.isAir()&&block.canSurvive(world,p)
                    &&world.setBlock(p,block,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE));
            else check(p,state==block&&block.canSurvive(world,p));
        }
    }
    boolean step(boolean verify,long nanos){
        if(phase>=3||verify!=(phase==2))throw new IllegalStateException("Unexpected keep route phase");
        long start=System.nanoTime();
        for(int n=0;n<128&&(n==0||System.nanoTime()-start<nanos);n++){
            if(phase!=1&&fixture<fixtures.size()){fixtures.get(fixture++).run();continue;}
            if(index<layout.cells.size()){cell(layout.cells.get(index++));continue;}
            if(phase>0)for(var p:layout.doors)check(p,InteriorSiteSearch.clearPlatform(
                    new BoardingRouteSearch.Cell(p.getX(),p.getY(),p.getZ()),probe));
            phase++;fixture=index=0;
            if(phase>=2)return true;
        }
        return false;
    }
    List<PortalRecord.Site> sites(){
        return layout.doors.stream().map(p->new PortalRecord.Site(world.dimension().location().toString(),
                p.getX(),p.getY(),p.getZ())).toList();
    }
    boolean prefix(IslandPlacementRegion region,net.minecraft.world.level.levelgen.structure.BoundingBox clip,
                   BlockPos pivot,net.minecraft.util.RandomSource random,net.minecraft.world.level.ChunkPos chunk){
        if(world.getServer().getStructureManager().get(ResourceLocation.parse(KayraLayout.MAIN)).orElseThrow()!=template)
            throw new IllegalStateException("Keep changed during placement");
        return slices.prefix(chunk.toLong(),()->{
            // A single fixed palette, no block entities, fluids or jigsaw/structure
            // markers in this prefix. Keep the ordinary piece call for the entire tail.
            var settings=new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings()
                    .setBoundingBox(clip).setRotation(layout.rotation).setKnownShape(true).setIgnoreEntities(true);
            return template.placeInWorld(region,layout.base,pivot,settings,random,18);
        });
    }
    void report(WdaBuildReport report){
        if(phase!=3)throw new IllegalStateException("Unverified keep");
        var view=new JsonObject();
        view.addProperty("rotation",layout.rotation.name());view.addProperty("height",world.getHeight());
        slices.describe(view);
        view.addProperty("paletteBlocks",KayraSlices.SIZE);view.addProperty("slices",chunks);
        view.addProperty("cages",layout.cages.size());view.addProperty("paintings",art.size());
        view.addProperty("frogs",frogs);view.addProperty("checkedCells",layout.cells.size());
        view.addProperty("boxes",layout.boxes.size());view.addProperty("stock36",KayraSite.stock36(tier));
        view.addProperty("potions",KayraSite.potions(tier));view.addProperty("guardSectors",layout.groups.size());
        view.add("plannedExits",new Gson().toJsonTree(sites()));report.kayra(view);
    }
}
