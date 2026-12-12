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

    /** Overworld-only entry preserved for the main-world layout and its callers. */
    public static Optional<BlockPos> find(ServerLevel level,int x,int z) {
        return findForDimension(level,x,z,SourceDimensions.OVERWORLD);
    }

    public static Optional<BlockPos> findForDimension(ServerLevel level,int x,int z,String dimension) {
        if(level.getChunkSource().getChunkNow(Math.floorDiv(x,16),Math.floorDiv(z,16))==null)return Optional.empty();
        int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
        var pos=new BlockPos(x,y,z);return safeForDimension(level,pos,dimension)?Optional.of(pos):Optional.empty();
    }

    public static boolean safeForDimension(ServerLevel level,BlockPos pos,String dimension) {
        if(!SourceDimensions.isManagedEntrance(dimension) || !safe(level,pos))return false;
        return switch(dimension) {
            case SourceDimensions.NETHER -> netherClearAt(level,pos);
            case SourceDimensions.END -> endClearAt(level,pos);
            default -> true;
        };
    }

    public static boolean safe(ServerLevel level,BlockPos pos) {
        if(pos.getY()<=level.getMinBuildHeight() || pos.getY()+2>=level.getMaxBuildHeight())return false;
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
            var p=pos.offset(dx,0,dz);
            if(!level.getWorldBorder().isWithinBounds(p) || level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)==null)return false;
            var floor=level.getBlockState(p.below());
            if(!floor.isFaceSturdy(level,p.below(),Direction.UP) || !floor.isCollisionShapeFullBlock(level,p.below())
                    || !floor.getFluidState().isEmpty() || floor.getBlock() instanceof FallingBlock || floor.is(BlockTags.LEAVES)
                    || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS) || floor.is(Blocks.POWDER_SNOW)
                    || floor.is(Blocks.CAMPFIRE) || floor.is(Blocks.SOUL_CAMPFIRE))return false;
            for(int dy=0;dy<3;dy++)if(!level.getBlockState(p.above(dy)).isAir())return false;
        }
        // Existing structure references in this already-loaded chunk make the site ineligible, avoiding entrances on roofs or machinery.
        return level.structureManager().getAllStructuresAt(pos).isEmpty();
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
                NaturalEntranceSite::isLava,pos);
    }

    /** Pure decision core; {@code solid}, {@code available} and {@code lava} adapt it to a live level or a test fixture. */
    static <T> boolean netherClearAt(Function<BlockPos,T> block,java.util.function.Predicate<BlockPos> solid,
                                     java.util.function.Predicate<BlockPos> available,java.util.function.Predicate<T> lava,BlockPos pos) {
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
                if(!available.test(at) || !solid.test(at.below()) || lava.test(block.apply(at)) || lava.test(block.apply(at.above()))){open=false;break;}
            }
            if(open)return true;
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
        if(Math.abs(pos.getX())<=END_MAIN_ISLAND_RADIUS && Math.abs(pos.getZ())<=END_MAIN_ISLAND_RADIUS)return false;
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++) {
            var column=pos.offset(dx,0,dz);
            if(!available.test(column) || !solid.test(column.below()))return false;
        }
        for(int dx=-5;dx<=5;dx++)for(int dz=-5;dz<=5;dz++)for(int dy=-1;dy<=3;dy++)
            if(gateway.test(block.apply(pos.offset(dx,dy,dz))))return false;
        return true;
    }

    private static boolean solidFloor(BlockState state) {
        return state!=null && !(state.getBlock() instanceof FallingBlock) && !state.is(BlockTags.LEAVES)
                && state.getFluidState().isEmpty() && !isLava(state);
    }

    private static boolean isLava(BlockState state) {
        return state!=null && state.getBlock()==Blocks.LAVA;
    }
}
