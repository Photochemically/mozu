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

    public static boolean safeForDimension(ServerLevel level,BlockPos pos,String dimension) {
        if(!SourceDimensions.isManagedEntrance(dimension) || !level.dimension().location().toString().equals(dimension)
                || !safe(level,pos))return false;
        return switch(dimension) {
            case SourceDimensions.NETHER -> pos.getY()+3<NetherTerrain.ceiling(level) && netherClearAt(level,pos);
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
        if((long)pos.getX()*pos.getX()+(long)pos.getZ()*pos.getZ()<=(long)END_MAIN_ISLAND_RADIUS*END_MAIN_ISLAND_RADIUS)return false;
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
