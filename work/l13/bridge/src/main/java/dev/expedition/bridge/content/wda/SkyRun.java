package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.diagnostics.WdaBuildReport;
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

/** Construction-only state. Never repairs a player-modified deck or reissues cargo on entry. */
final class SkyRun {
    private final SkyLayout layout;
    private final PortalRecord portal;
    private final ServerLevel world;
    private final InteriorBlockProbe probe;
    private final int tier;
    private final Set<BlockPos> crew=new HashSet<>(),spawned=new HashSet<>();
    private final Map<BlockPos,String> originals=new LinkedHashMap<>();
    private final Map<BlockPos,Block> trim=new HashMap<>();
    private final Set<BlockPos> observed=new HashSet<>();
    private final List<Runnable> fixtures=new ArrayList<>();
    private int phase,fixture,index,protectedWrites;
    SkyRun(SkyLayout layout,PortalRecord portal,ServerLevel world){
        this.layout=layout;this.portal=portal;this.world=world;
        tier=portal.effectiveTier();probe=new InteriorBlockProbe(world);
        crew.addAll(layout.actors.subList(0,layout.ship.actors(tier)));
        layout.boxes.values().forEach(b->fixtures.add(()->box(b)));
        layout.cages.forEach(c->fixtures.add(()->cage(c)));
        layout.stock.forEach((name,positions)->{
            boolean limited=Set.of("gold_block","coal_block","bone_block").contains(name);
            int keep=limited?layout.ship.keep(name,tier):positions.size();
            for(int i=0;i<positions.size();i++){
                var p=positions.get(i);
                originals.put(p,name);
                if(i>=keep)trim.put(p,BuiltInRegistries.BLOCK.getOptional(
                        ResourceLocation.parse("expedition_bridge:sky_"+name)).orElseThrow());
                if(limited||name.equals("ladder")||name.equals("bookshelf"))fixtures.add(()->{
                    var actual=world.getBlockState(p);
                    check(p,trim.containsKey(p)?actual.is(trim.get(p)):name.equals(id(actual)));
                });
            }
        });
    }
    private static String id(BlockState state){return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();}
    private void check(BlockPos p,boolean valid){
        if(!valid)throw new IllegalStateException("Invalid "+layout.ship.name+" fixture at "+p+" phase "+phase);
    }
    // Two original Challenger chests sit on cage sockets. A child connector's final air
    // must not erase an already placed container. Never applies beyond native placement.
    boolean preserve(BlockPos p,BlockState state){
        if(!state.isAir()||!layout.protectedBoxes.contains(p)||!world.getBlockState(p).is(Blocks.CHEST))return false;
        box(layout.boxes.get(p));protectedWrites++;
        return true;
    }
    BlockState convert(BlockPos p,BlockState state){
        String expected=originals.get(p);
        if(expected==null||!expected.equals(id(state)))return state;
        observed.add(p.immutable());
        var substitute=trim.get(p);
        if(substitute==null)return state;
        return substitute.defaultBlockState().trySetValue(RotatedPillarBlock.AXIS,
                state.hasProperty(RotatedPillarBlock.AXIS)?state.getValue(RotatedPillarBlock.AXIS):Direction.Axis.Y);
    }
    boolean keep(Entity entity){
        var p=entity.blockPosition();
        check(p,entity.getType()==EntityType.WITHER_SKELETON&&layout.actors.contains(p));
        if(!crew.contains(p))return false;
        ((Mob)entity).setPersistenceRequired();
        return true;
    }
    void placed(Entity entity){
        var p=entity.blockPosition();check(p,crew.contains(p)&&spawned.add(p));
    }
    void originals(){
        if(!observed.equals(originals.keySet())||!spawned.equals(crew))
            throw new IllegalStateException("Incomplete airship stock or theater cast");
    }
    private void box(SkyLayout.Box site){
        var p=site.pos();var state=world.getBlockState(p);
        check(p,state.is(site.block().equals("chest")?Blocks.CHEST:Blocks.BARREL)
                &&(site.half().isEmpty()||state.getValue(ChestBlock.TYPE).getSerializedName().equals(site.half()))
                &&world.getBlockEntity(p) instanceof RandomizableContainerBlockEntity be
                &&site.table().equals(be.saveWithoutMetadata().getString("LootTable")));
    }
    private void cage(SkyLayout.Cage site){
        var p=site.pos();
        check(p,world.getBlockEntity(p) instanceof SpawnerBlockEntity);
        var be=(SpawnerBlockEntity)world.getBlockEntity(p);
        var data=be.saveWithId().getCompound("SpawnData");
        var mob=data.getCompound("entity");
        var riders=mob.getList("Passengers",10);
        check(p,!data.contains("custom_spawn_rules")&&mob.getString("id").equals(site.mob())
                &&(site.rider().isEmpty()?riders.isEmpty():riders.size()==1&&site.rider().equals(riders.getCompound(0).getString("id")))
                &&(!site.mob().equals("minecraft:hoglin")||mob.getBoolean("IsImmuneToZombification")));
        var mark=new CompoundTag();
        mark.putUUID("Portal",portal.id());mark.putLong("Source",p.asLong());
        mark.putString("Initial",site.mob());mark.putString("SkyRider",site.rider());
        if(phase==0){be.getPersistentData().put(FleetCages.KEY,mark);be.setChanged();}
        else check(p,mark.equals(be.getPersistentData().get(FleetCages.KEY)));
    }
    private BlockState piece(String role){
        return switch(role){
            case "floor" -> Blocks.SPRUCE_PLANKS.defaultBlockState();
            case "back" -> Blocks.DARK_OAK_PLANKS.defaultBlockState();
            case "wall" -> Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();
            case "light" -> Blocks.SHROOMLIGHT.defaultBlockState();
            case "up_east","up_west" -> Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(StairBlock.FACING,
                    layout.rotation.rotate(role.endsWith("east")?Direction.EAST:Direction.WEST));
            case "ladder_east","ladder_west" -> Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,
                    layout.rotation.rotate(role.endsWith("east")?Direction.EAST:Direction.WEST));
            default -> throw new IllegalArgumentException("Unknown airship part "+role);
        };
    }
    private void cell(SkyLayout.Cell c){
        var pos=c.pos();
        var state=world.getBlockState(pos);
        if(c.role().equals("support")){
            check(pos,state.isFaceSturdy(world,pos,Direction.UP)&&state.getFluidState().isEmpty()
                    &&!state.hasBlockEntity()&&!state.is(Blocks.MAGMA_BLOCK));
        }else if(c.role().equals("air")||phase==0)check(pos,state.isAir()&&state.getFluidState().isEmpty());
        else{
            var block=piece(c.role());
            if(phase==1)check(pos,state.isAir()&&block.canSurvive(world,pos)
                    &&world.setBlock(pos,block,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE));
            else check(pos,state==block&&block.canSurvive(world,pos));
        }
    }
    boolean step(boolean verify,long nanos){
        if(phase>=3||verify!=(phase==2))throw new IllegalStateException("Unexpected sky route phase");
        long start=System.nanoTime();
        for(int i=0;i<128&&(i==0||System.nanoTime()-start<nanos);i++){
            if(phase!=1&&fixture<fixtures.size()){fixtures.get(fixture++).run();continue;}
            if(index<layout.cells.size()){cell(layout.cells.get(index++));continue;}
            if(phase>0)for(var p:layout.doors)check(p,InteriorSiteSearch.clearPlatform(
                    new BoardingRouteSearch.Cell(p.getX(),p.getY(),p.getZ()),probe));
            phase++;index=fixture=0;
            if(phase>=2)return true;
        }
        return false;
    }
    List<PortalRecord.Site> sites(){
        return layout.doors.stream().map(p->new PortalRecord.Site(world.dimension().location().toString(),
                p.getX(),p.getY(),p.getZ())).toList();
    }
    void report(WdaBuildReport report){
        if(phase!=3)throw new IllegalStateException("Unverified airship");
        var view=new JsonObject();
        view.addProperty("ship",layout.ship.name);view.addProperty("root",layout.root);
        view.addProperty("rotation",layout.rotation.name());
        view.addProperty("cages",layout.cages.size());view.addProperty("actors",spawned.size());
        view.addProperty("boxes",layout.boxes.size());view.addProperty("checkedCells",layout.cells.size());
        view.addProperty("overlapSkips",protectedWrites);view.addProperty("stock36",layout.ship.stock36(tier));
        view.add("plannedExits",new Gson().toJsonTree(sites()));
        report.airship(view);
    }
}
