package dev.expedition.bridge.city;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import static dev.expedition.bridge.city.CityRoom.*;

/** No container or loot access. No block-entity creation. Local collision
 * tests use an empty reader, never a reader that can request neighbours. */
final class CityBlocks implements View {
    private final ServerLevel level;
    private final BlockPos origin;
    // A View lives only for one synchronous flood fill. Reuse each loaded
    // chunk during that walk, never a light value, threat or ownership result.
    private final Map<Long,LevelChunk> chunks=new java.util.HashMap<>();
    CityBlocks(ServerLevel level,BlockPos origin){this.level=level;this.origin=origin;}
    private LevelChunk loaded(BlockPos p) {
        if(level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p))return null;
        long key=net.minecraft.world.level.ChunkPos.asLong(p);
        var chunk=chunks.get(key);
        if(chunk==null){
            chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
            if(chunk!=null)chunks.put(key,chunk);
        }
        return chunk!=null&&chunk.isLightCorrect()?chunk:null;
    }
    boolean deck(CityPressure.Point at){
        var p=new BlockPos(at.x(),at.y(),at.z());
        var chunk=loaded(p);
        if(chunk==null)return false;
        var state=chunk.getBlockState(p);
        return !spawner(state)&&!wet(state)&&solid(state,p);
    }
    private static boolean solid(BlockState state,BlockPos pos){
        return state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,pos);
    }
    private static int faces(BlockState state,BlockPos pos) {
        // Vanilla glass panes, dyed panes and iron bars all extend IronBarsBlock.
        if(state.getBlock() instanceof IronBarsBlock)
            return axes(false,state.getValue(BlockStateProperties.EAST),state.getValue(BlockStateProperties.WEST),
                    state.getValue(BlockStateProperties.NORTH),state.getValue(BlockStateProperties.SOUTH));
        return solid(state,pos)?3:0;
    }
    private static boolean clear(BlockState state,BlockPos pos) {
        return state.getCollisionShape(EmptyBlockGetter.INSTANCE,pos).isEmpty();
    }
    private static boolean spawner(BlockState state) {
        return state.is(Blocks.SPAWNER)||state.getBlock() instanceof SpawnerBlock;
    }
    private static boolean sealedDoor(BlockState low,BlockState high) {
        return low.getBlock() instanceof DoorBlock&&high.is(low.getBlock())
                &&low.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER
                &&high.getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER
                &&low.getValue(DoorBlock.FACING)==high.getValue(DoorBlock.FACING)
                &&!low.getValue(DoorBlock.OPEN)&&!high.getValue(DoorBlock.OPEN);
    }
    private static boolean wet(BlockState state){
        return !state.getFluidState().isEmpty()||state.is(Blocks.FIRE)||state.is(Blocks.SOUL_FIRE);
    }
    @Override public Tile read(int x,int z) {
        var p=new BlockPos(x,origin.getY(),z);
        var chunk=loaded(p);
        if(chunk==null||level.isOutsideBuildHeight(p.below())||level.isOutsideBuildHeight(p.above()))
            return Tile.edge(Kind.UNAVAILABLE);
        var low=chunk.getBlockState(p);var high=chunk.getBlockState(p.above());
        if(spawner(low)||spawner(high))return Tile.edge(Kind.SPAWNER);
        if(wet(low)||wet(high))return Tile.edge(Kind.WET);
        if(sealedDoor(low,high))return Tile.edge(Kind.CLOSED_DOOR);
        if(low.getBlock() instanceof DoorBlock||high.getBlock() instanceof DoorBlock)return Tile.edge(Kind.GAP);
        boolean work=low.is(Blocks.CRAFTING_TABLE)||low.is(Blocks.FURNACE)||low.is(Blocks.SMOKER)
                ||low.is(Blocks.BLAST_FURNACE)||low.is(Blocks.SMITHING_TABLE);
        int feet=faces(low,p);
        if(feet!=0&&partition(feet,faces(high,p.above())))return Tile.edge(work?Kind.WORK:Kind.WALL);
        if(!clear(high,p.above()))return Tile.edge(Kind.OBSTRUCTED);
        boolean bed=low.getBlock() instanceof BedBlock;
        if(bed) {
            var facing=low.getValue(BedBlock.FACING);
            var part=low.getValue(BedBlock.PART);
            var mate=p.relative(part==BedPart.FOOT?facing:facing.getOpposite());
            var other=loaded(mate);
            if(other==null)return Tile.edge(Kind.UNAVAILABLE);
            var state=other.getBlockState(mate);
            if(!state.is(low.getBlock())||state.getValue(BedBlock.PART)==part||state.getValue(BedBlock.FACING)!=facing)
                return Tile.edge(Kind.OBSTRUCTED);
        } else if(!work&&!clear(low,p))return Tile.edge(Kind.OBSTRUCTED);
        var floor=chunk.getBlockState(p.below());
        if(wet(floor)||floor.is(Blocks.MAGMA_BLOCK)
                ||!floor.isFaceSturdy(EmptyBlockGetter.INSTANCE,p.below(),Direction.UP))return Tile.edge(Kind.GAP);
        boolean hazard=spawner(floor);
        for(int h=2;h<=MAX_CEILING;h++){
            var top=p.above(h);
            if(level.isOutsideBuildHeight(top))break;
            var state=chunk.getBlockState(top);
            hazard|=spawner(state);
            if(wet(state))return Tile.edge(Kind.WET);
            if(solid(state,top))return new Tile(bed?Kind.BED:work?Kind.FURNITURE:Kind.FREE,
                    level.getBrightness(LightLayer.BLOCK,work?p.above():p),h,hazard);
        }
        return Tile.edge(Kind.NO_ROOF);
    }
    @Override public boolean enemyInside(Map<Cell,Integer> ceiling) {
        var bounds=new AABB(origin).inflate(RADIUS,0,RADIUS).expandTowards(0,MAX_CEILING,0);
        var threat=new java.util.ArrayList<Mob>(1);
        level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class),bounds,mob->{
            if(!mob.isAlive()||!CitySpawnGuard.hostile(mob))return false;
            var p=mob.blockPosition();int dy=p.getY()-origin.getY();
            var h=ceiling.get(new Cell(p.getX(),p.getZ()));
            return h!=null&&dy>=0&&dy<h;
        },threat,1);
        return !threat.isEmpty();
    }
}
