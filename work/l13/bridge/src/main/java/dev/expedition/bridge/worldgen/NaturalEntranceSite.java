package dev.expedition.bridge.worldgen;

import dev.expedition.bridge.domain.SourceDimensions;
import net.minecraft.core.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.Optional;
import java.util.function.Function;

/** Conservative terrain-only check per dimension. Never clears vegetation or edits a landing platform. */
public final class NaturalEntranceSite {
    private NaturalEntranceSite(){}
    /** The main end island is roughly a 1000-block disc around the origin; entrances belong on outer islands. */
    public static final int END_MAIN_ISLAND_RADIUS=1024;
    /** Nether platforms must reach open ground this many blocks in at least one cardinal direction. */
    public static final int NETHER_OPEN_GROUND_HORIZON=8;

    // A missing neighbor is not a failed placement. Wait for a real load event; never
    // ask the generator for a chunk merely to check a route or an end gateway.
    static boolean probeReady(String dimension,int x,int z,java.util.function.BiPredicate<Integer,Integer> loaded) {
        int radius=switch(dimension) {
            case SourceDimensions.NETHER -> NETHER_OPEN_GROUND_HORIZON+1;
            case SourceDimensions.END -> 5;
            default -> 1;
        };
        for(int cx=(x-radius)>>4;cx<=(x+radius)>>4;cx++)
            for(int cz=(z-radius)>>4;cz<=(z+radius)>>4;cz++)
                if(!loaded.test(cx,cz))return false;
        return true;
    }

    /** Overworld-only entry preserved for the main-world layout and its callers. */
    public static Optional<BlockPos> find(ServerLevel level,int x,int z) {
        return findForDimension(level,x,z,SourceDimensions.OVERWORLD);
    }

    public static Optional<BlockPos> findForDimension(ServerLevel level,int x,int z,String dimension) {
        if(!level.dimension().location().toString().equals(dimension))return Optional.empty();
        var chunk=level.getChunkSource().getChunkNow(Math.floorDiv(x,16),Math.floorDiv(z,16));
        if(chunk==null)return Optional.empty();
        if(SourceDimensions.NETHER.equals(dimension)) {
            // Find a real cavity below the roof. Do cheap checks first, before probing the platform.
            var y=NetherTerrain.floor(level.getMinBuildHeight(),NetherTerrain.ceiling(level),level.getSeaLevel()+32,4,feet->{
                var p=new BlockPos(x,feet,z);
                return chunk.getBlockState(p).isAir() && !chunk.getBlockState(p.below()).isAir()
                        && safeForDimension(level,p,dimension);
            });
            return y.isPresent()?Optional.of(new BlockPos(x,y.getAsInt(),z)):Optional.empty();
        }
        int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
        var pos=new BlockPos(x,y,z);return safeForDimension(level,pos,dimension)?Optional.of(pos):Optional.empty();
    }

    public enum Check {
        OK("可放置"), DIMENSION("入口来源维度不匹配"), HEIGHT("高度超出可放置范围"),
        MAIN_ISLAND("末地主岛及中心半径 1024 格内不允许放门，请前往外岛"),
        ROOF("过于接近下界基岩顶，请选更低的开放地面"),
        UNLOADED("选址所需的相邻区块尚未加载，请靠近并稍后重试"),
        BORDER("位置过于接近世界边界"), FLOOR("需要连续、安全、完整的 3×3 地面"),
        SPACE("门周围 3×3 范围需要连续三格高的空气"),
        STRUCTURE("该区块已有结构引用，请避开建筑和设备"),
        NETHER_ROUTE("下界需要远离熔岩的 5×5 平台和至少一条通向开阔地的 8 格通路"),
        END_PLATFORM("末地需要完整的 5×5 平台，请远离岛缘和折跃门");
        public final String message;
        Check(String message){this.message=message;}
    }
    static boolean mainIsland(BlockPos pos){
        return (long)pos.getX()*pos.getX()+(long)pos.getZ()*pos.getZ()<=(long)END_MAIN_ISLAND_RADIUS*END_MAIN_ISLAND_RADIUS;
    }
    public static boolean safeForDimension(ServerLevel level,BlockPos pos,String dimension) {
        return check(level,pos,dimension)==Check.OK;
    }
    public static Check check(ServerLevel level,BlockPos pos,String dimension) {
        if(!SourceDimensions.isManagedEntrance(dimension) || !level.dimension().location().toString().equals(dimension))
            return Check.DIMENSION;
        if(SourceDimensions.END.equals(dimension) && mainIsland(pos))return Check.MAIN_ISLAND;
        if(SourceDimensions.NETHER.equals(dimension) && pos.getY()+3>=NetherTerrain.ceiling(level))return Check.ROOF;
        if(!probeReady(dimension,pos.getX(),pos.getZ(),(x,z)->level.getChunkSource().getChunkNow(x,z)!=null))
            return Check.UNLOADED;
        var basic=baseCheck(level,pos);
        if(basic!=Check.OK)return basic;
        if(SourceDimensions.NETHER.equals(dimension) && !netherClearAt(level,pos))return Check.NETHER_ROUTE;
        if(SourceDimensions.END.equals(dimension) && !endClearAt(level,pos))return Check.END_PLATFORM;
        return Check.OK;
    }
    public static boolean safe(ServerLevel level,BlockPos pos) {return baseCheck(level,pos)==Check.OK;}

    private static Check baseCheck(ServerLevel level,BlockPos pos) {
        var status=terrain(level,pos);
        if(status!=Check.OK)return status;
        return level.structureManager().getAllStructuresAt(pos).isEmpty()?Check.OK:Check.STRUCTURE;
    }

    static Check terrain(ServerLevel level,BlockPos pos) {
        if(pos.getY()<=level.getMinBuildHeight() || pos.getY()+2>=level.getMaxBuildHeight())return Check.HEIGHT;
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
            var p=pos.offset(dx,0,dz);
            if(!level.getWorldBorder().isWithinBounds(p))return Check.BORDER;
            if(level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)==null)return Check.UNLOADED;
            var floor=level.getBlockState(p.below());
            if(!floor.isFaceSturdy(level,p.below(),Direction.UP) || !floor.isCollisionShapeFullBlock(level,p.below())
                    || !floor.getFluidState().isEmpty() || floor.getBlock() instanceof FallingBlock || floor.is(BlockTags.LEAVES)
                    || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS) || floor.is(Blocks.POWDER_SNOW)
                    || floor.is(Blocks.CAMPFIRE) || floor.is(Blocks.SOUL_CAMPFIRE))return Check.FLOOR;
            for(int dy=0;dy<3;dy++)if(!level.getBlockState(p.above(dy)).isAir())return Check.SPACE;
        }
        return Check.OK;
    }

    /**
     * Nether placement: a 5x5 solid platform, no lava in or below the gate footprint, and at least
     * one cardinal direction with {@link #NETHER_OPEN_GROUND_HORIZON} solid steps towards open ground.
     * Lone blocks in lava seas, thin pillars and isolated platforms all fail this check.
     */
    private static boolean netherClearAt(ServerLevel level,BlockPos pos) {
        return netherClearAt(level::getBlockState,
                p->{var s=level.getBlockState(p);return solidFloor(s) && s.isFaceSturdy(level,p,Direction.UP) && s.isCollisionShapeFullBlock(level,p);},
                p->level.getWorldBorder().isWithinBounds(p) && level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)!=null,
                NaturalEntranceSite::isLava,BlockState::isAir,pos);
    }

    /** Pure decision core; {@code solid}, {@code available} and {@code lava} adapt it to a live level or a test fixture. */
    static <T> boolean netherClearAt(Function<BlockPos,T> block,java.util.function.Predicate<BlockPos> solid,
                                     java.util.function.Predicate<BlockPos> available,java.util.function.Predicate<T> lava,java.util.function.Predicate<T> clear,BlockPos pos) {
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++) {
            var column=pos.offset(dx,0,dz);
            if(!available.test(column) || !solid.test(column.below()))return false;
            for(int dy=0;dy<4;dy++)if(lava.test(block.apply(column.above(dy))))return false;
            if(lava.test(block.apply(column.below(2))))return false;
        }
        for(var d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
            boolean open=true;
            for(int step=1;step<=NETHER_OPEN_GROUND_HORIZON;step++) {
                var at=pos.offset(d[0]*step,0,d[1]*step);
                if(!available.test(at) || !solid.test(at.below())
                        || !clear.test(block.apply(at)) || !clear.test(block.apply(at.above()))
                        || lava.test(block.apply(at.below(2)))){open=false;break;}
            }
            // A single-file spur ending over a lava sea is not a route to open ground.
            if(open) {
                var end=pos.offset(d[0]*NETHER_OPEN_GROUND_HORIZON,0,d[1]*NETHER_OPEN_GROUND_HORIZON);
                for(int dx=-1;dx<=1 && open;dx++)for(int dz=-1;dz<=1;dz++) {
                    var at=end.offset(dx,0,dz);
                    if(!available.test(at) || !solid.test(at.below()) || !clear.test(block.apply(at))
                            || !clear.test(block.apply(at.above())) || lava.test(block.apply(at.below(2)))) {
                        open=false;break;
                    }
                }
                if(open)return true;
            }
        }
        return false;
    }

    /**
     * End placement: outer islands only, a 5x5 solid platform away from the island rim, and no
     * end gateways in a five-cell radius of the gate (the existing hazard table covers the footprint itself).
     */
    private static boolean endClearAt(ServerLevel level,BlockPos pos) {
        return endClearAt(level::getBlockState,
                p->{var s=level.getBlockState(p);return solidFloor(s) && s.isFaceSturdy(level,p,Direction.UP) && s.isCollisionShapeFullBlock(level,p);},
                p->level.getWorldBorder().isWithinBounds(p) && level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)!=null,
                s->s.getBlock()==Blocks.END_GATEWAY,pos);
    }

    static <T> boolean endClearAt(Function<BlockPos,T> block,java.util.function.Predicate<BlockPos> solid,
                                   java.util.function.Predicate<BlockPos> available,java.util.function.Predicate<T> gateway,BlockPos pos) {
        if(mainIsland(pos))return false;
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++) {
            var column=pos.offset(dx,0,dz);
            if(!available.test(column) || !solid.test(column.below()))return false;
        }
        return awayFromGateway(block,available,gateway,pos);
    }

    public static boolean awayFromGateway(ServerLevel world,BlockPos pos) {
        return awayFromGateway(world::getBlockState,p->world.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)!=null,
                s->s.is(Blocks.END_GATEWAY),pos);
    }

    private static <T> boolean awayFromGateway(Function<BlockPos,T> block,java.util.function.Predicate<BlockPos> available,
                                               java.util.function.Predicate<T> gateway,BlockPos pos) {
        for(int dx=-5;dx<=5;dx++)for(int dz=-5;dz<=5;dz++) {
            var column=pos.offset(dx,0,dz);
            if(!available.test(column))return false;
            for(int dy=-1;dy<=3;dy++)if(gateway.test(block.apply(column.above(dy))))return false;
        }
        return true;
    }

    private static boolean solidFloor(BlockState state) {
        return state!=null && !(state.getBlock() instanceof FallingBlock) && !state.is(BlockTags.LEAVES)
                && state.getFluidState().isEmpty() && !isLava(state) && !state.is(Blocks.BEDROCK)
                && !state.is(Blocks.MAGMA_BLOCK) && !state.is(Blocks.CACTUS) && !state.is(Blocks.POWDER_SNOW)
                && !(state.getBlock() instanceof CampfireBlock);
    }

    private static boolean isLava(BlockState state) {
        return state!=null && state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
    }
}
