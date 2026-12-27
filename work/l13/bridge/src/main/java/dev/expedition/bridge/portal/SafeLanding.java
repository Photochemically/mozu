package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.worldgen.NetherTerrain;
import dev.expedition.bridge.worldgen.NaturalEntranceSite;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.Pose;
import java.util.*;
import java.util.function.Function;
import org.dimdev.dimdoors.world.ModDimensions;

/** Checks current blocks immediately before travel. No terrain edits and no persistent chunk tickets. */
public final class SafeLanding {
    private SafeLanding() {}

    /** Managed-exit dispatch: every anchor lands in its own recorded source dimension. */
    public static Optional<PortalRecord.Site> source(ServerPlayer player,PortalRecord.Site anchor,long seed) {
        return switch(anchor.dimension()) {
            case SourceDimensions.OVERWORLD -> overworld(player,anchor,seed);
            case SourceDimensions.NETHER -> nether(player,anchor,seed);
            case SourceDimensions.END -> end(player,anchor,seed);
            default -> Optional.empty(); // Unknown source: keep the player in place and the pending operation.
        };
    }

    public static Optional<PortalRecord.Site> overworld(ServerPlayer player,PortalRecord.Site anchor,long seed) {
        if(!anchor.dimension().equals("minecraft:overworld"))throw new IllegalArgumentException("Not an overworld anchor");
        var world=player.server.overworld();var area=ReturnArea.around(anchor);
        var primary=searchArea(player,world,area,seed,p->true);if(primary.isPresent())return primary;
        // A verified spawn-area landing is preferable to inventing terrain or using an unsafe raw spawn position.
        var spawn=world.getSharedSpawnPos();
        for(int radius=0;radius<=4;radius++)for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++) {
            if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
            var found=surface(player,world,spawn.getX()+dx,spawn.getZ()+dz,p->true);
            if(found.isPresent())return found;
        }
        return Optional.empty();
    }

    /** Lava seas, lone platforms and thin pillars are not safe landings; require a lava-free margin. */
    public static Optional<PortalRecord.Site> nether(ServerPlayer player,PortalRecord.Site anchor,long seed) {
        var world=player.server.getLevel(net.minecraft.world.level.Level.NETHER);
        if(world==null)return Optional.empty();
        return searchSource(player,world,anchor,seed,true);
    }

    /** The void has no floor: the end landing needs a solid 3x3 footing away from the island rim. */
    public static Optional<PortalRecord.Site> end(ServerPlayer player,PortalRecord.Site anchor,long seed) {
        var world=player.server.getLevel(net.minecraft.world.level.Level.END);
        if(world==null)return Optional.empty();
        return searchSource(player,world,anchor,seed,false);
    }

    // Restore the actual entrance chunk even after a long visit or a restart. Prefer loaded
    // terrain; if it is all unsafe, inspect at most one additional cold chunk per retry.
    // This avoids synchronously generating a 5x5 area or retaining a permanent ticket.
    private static Optional<PortalRecord.Site> searchSource(ServerPlayer player,ServerLevel world,PortalRecord.Site anchor,
                                                            long seed,boolean nether) {
        if(!world.getWorldBorder().isWithinBounds(new BlockPos(anchor.x(),anchor.y(),anchor.z())))return Optional.empty();
        world.getChunk(anchor.x()>>4,anchor.z()>>4);
        var primary=ReturnArea.around(anchor);
        int margin=clearance(player);
        if(!nether)margin=Math.max(margin,5);
        if(margin>16)return Optional.empty();
        var window=new ReturnWindow<PortalRecord.Site>(margin,
                tile->world.getChunkSource().getChunkNow(tile.x(),tile.z())!=null,
                (x,z)->world.getWorldBorder().isWithinBounds(new BlockPos(x,anchor.y(),z)),(x,z)->{
            var chunk=world.getChunkSource().getChunkNow(x>>4,z>>4);
            if(chunk==null)return Optional.empty();
            if(!nether)return surface(player,world,x,z,p->sourceTerrain(player,world,p));
            var y=NetherTerrain.floor(world.getMinBuildHeight(),NetherTerrain.ceiling(world),anchor.y(),2,feet->{
                var p=new BlockPos(x,feet,z);
                if(!chunk.getBlockState(p).isAir() || !chunk.getBlockState(p.above()).isAir()
                        || chunk.getBlockState(p.below()).isAir())return false;
                return available(player,world,p) && sourceTerrain(player,world,p);
            });
            return y.isPresent()?Optional.of(new PortalRecord.Site(anchor.dimension(),x,y.getAsInt(),z)):Optional.empty();
        });
        return window.search(primary,seed,world.getGameTime(),tile->world.getChunk(tile.x(),tile.z()));
    }

    private static int clearance(ServerPlayer player) {
        return Math.max(1,(int)Math.ceil(Math.max(player.getDimensions(Pose.STANDING).width,player.getBbWidth())/2.0));
    }

    static boolean sourceTerrain(ServerPlayer player,ServerLevel world,BlockPos feet) {
        if(world.dimension()==net.minecraft.world.level.Level.OVERWORLD)return true;
        if(!solidEndFooting(world::getBlockState,q->solidGround(world,q),feet))return false;
        if(world.dimension()==net.minecraft.world.level.Level.END)return NaturalEntranceSite.awayFromGateway(world,feet);
        return world.dimension()==net.minecraft.world.level.Level.NETHER
                && standingBox(player,feet).maxY<=NetherTerrain.ceiling(world)
                && world.getBlockState(feet).isAir() && world.getBlockState(feet.above()).isAir()
                && clearOfLava(world::getBlockState,SafeLanding::isLava,feet) && hasOpenStep(world,feet);
    }

    private static boolean hasOpenStep(ServerLevel world,BlockPos feet) {
        for(var direction:Direction.Plane.HORIZONTAL) {
            var step=feet.relative(direction);
            if(world.getBlockState(step).isAir() && world.getBlockState(step.above()).isAir())return true;
        }
        return false;
    }

    public static Optional<PortalRecord.Site> limbo(ServerPlayer player,PortalRecord.Site anchor,long seed) {
        var world=player.server.getLevel(ModDimensions.LIMBO);
        return world==null?Optional.empty():searchArea(player,world,ReturnArea.around(anchor),seed,p->true);
    }

    /** No lava in a one-cell margin around the feet column or two cells below it. */
    static <T> boolean clearOfLava(Function<BlockPos,T> block,java.util.function.Predicate<T> lava,BlockPos feet) {
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)for(int dy=-2;dy<=1;dy++) {
            var state=block.apply(feet.offset(dx,dy,dz));
            if(lava.test(state))return false;
        }
        return true;
    }
    private static boolean isLava(BlockState state) {
        return state!=null && state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
    }

    /** A full 3x3 sturdy floor under the landing: nowhere to fall into the void from the first step. */
    static <T> boolean solidEndFooting(Function<BlockPos,T> block,java.util.function.Predicate<BlockPos> solid,BlockPos feet) {
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
            var floor=feet.offset(dx,-1,dz);
            if(!solid.test(floor) || block.apply(floor)==null)return false;
        }
        return true;
    }

    private static boolean solidGround(ServerLevel world,BlockPos pos) {
        var state=world.getBlockState(pos);
        return state.isFaceSturdy(world,pos,Direction.UP) && state.isCollisionShapeFullBlock(world,pos)
                && !(state.getBlock() instanceof FallingBlock) && !state.is(BlockTags.LEAVES)
                && !state.is(Blocks.BEDROCK) && !hazardous(state) && state.getFluidState().isEmpty();
    }

    private static Optional<PortalRecord.Site> searchArea(ServerPlayer player,ServerLevel world,ReturnArea area,long seed,
                                                          java.util.function.Predicate<BlockPos> extra) {
        return area.search(seed,null,(x,z)->surface(player,world,x,z,extra));
    }

    static boolean returnTerrain(ServerPlayer player,ServerLevel world,BlockPos feet) {
        return world.dimension()!=net.minecraft.world.level.Level.NETHER
                && world.dimension()!=net.minecraft.world.level.Level.END || sourceTerrain(player,world,feet);
    }
    public static Optional<PortalRecord.Site> nearConnection(ServerPlayer player,ServerLevel world,BlockPos door,BlockBounds allowed) {
        for(int radius=0;radius<=3;radius++)for(int dy:new int[]{0,1,-1})
            for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++) {
                if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
                var p=door.offset(dx,dy,dz);
                if(connectionClear(player,world,p,allowed) && available(player,world,p)
                        && returnTerrain(player,world,p))return Optional.of(site(world,p));
            }
        return Optional.empty();
    }
    public static Optional<EntryApproach.Choice> explorationEntry(ServerPlayer player,ServerLevel world,BlockPos door,BlockBounds allowed,boolean eastRim) {
        return EntryApproach.find(door,allowed,p->{
            world.getChunk(p.getX()>>4,p.getZ()>>4);
            return connectionClear(player,world,p,allowed) && safe(player,world,p);
        },eastRim,p->vacant(player,world,standingBox(player,p)));
    }
    static boolean connectionClear(ServerPlayer player,ServerLevel world,BlockPos feet,BlockBounds allowed) {
        var box=standingBox(player,feet);
        if(!contained(box,allowed))return false;
        for(var pos:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(Math.nextDown(box.maxX),Math.nextDown(box.maxY),Math.nextDown(box.maxZ)))){
            var state=world.getBlockState(pos);
            if(state.getBlock() instanceof DoorBlock || state.hasBlockEntity()
                    && world.getBlockEntity(pos) instanceof org.dimdev.dimdoors.block.entity.RiftBlockEntity)return false;
        }
        return true;
    }
    static boolean contained(AABB box,BlockBounds bounds) {
        return bounds==null || box.minX>=bounds.minX() && box.minY>=bounds.minY() && box.minZ>=bounds.minZ()
                && box.maxX<=bounds.maxX()+1.0 && box.maxY<=bounds.maxY()+1.0 && box.maxZ<=bounds.maxZ()+1.0;
    }
    private static Optional<PortalRecord.Site> surface(ServerPlayer player,ServerLevel world,int x,int z,java.util.function.Predicate<BlockPos> extra) {
        var column=new BlockPos(x,world.getMinBuildHeight(),z);
        if(!world.getWorldBorder().isWithinBounds(column))return Optional.empty();
        world.getChunk(Math.floorDiv(x,16),Math.floorDiv(z,16));
        int top=world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
        for(int y=Math.min(top,world.getMaxBuildHeight()-2);y>=Math.max(world.getMinBuildHeight()+1,top-12);y--) {
            var p=new BlockPos(x,y,z);if(available(player,world,p) && extra.test(p))return Optional.of(site(world,p));
        }
        return Optional.empty();
    }
    /** Occupancy matters for placement, never for a visitor's already-confirmed safe exit. */
    static boolean available(ServerPlayer player,ServerLevel world,BlockPos feet) {
        return safe(player,world,feet) && vacant(player,world,standingBox(player,feet));
    }
    static LandingClaim claim(ServerPlayer player,ServerLevel world,BlockPos feet) {
        return LandingClaim.take(player.getUUID(),world,standingBox(player,feet));
    }
    private static boolean vacant(ServerPlayer player,ServerLevel world,AABB box) {
        if(!LandingClaim.permits(player.getUUID(),world,box))return false;
        for(var other:world.players()) {
            if(other==player || !other.isAlive() || other.isRemoved() || other.isSpectator())continue;
            if(box.intersects(other.getBoundingBox()))return false;
        }
        return true;
    }
    private static AABB standingBox(ServerPlayer player,BlockPos feet) {
        var standing=player.getDimensions(Pose.STANDING);
        double height=Math.max(standing.height,player.getBbHeight());
        double half=Math.max(0.3,Math.max(standing.width,player.getBbWidth())/2.0);
        return new AABB(feet.getX()+0.5-half,feet.getY(),feet.getZ()+0.5-half,
                feet.getX()+0.5+half,feet.getY()+height,feet.getZ()+0.5+half);
    }
    public static boolean safe(ServerPlayer player,ServerLevel world,BlockPos feet) {
        var box=standingBox(player,feet);
        double height=box.getYsize();
        if(feet.getY()<=world.getMinBuildHeight() || box.maxY>=world.getMaxBuildHeight())return false;
        var border=world.getWorldBorder();
        int radius=clearance(player);
        if(radius>16 || box.minX<border.getMinX() || box.maxX>border.getMaxX()
                || box.minZ<border.getMinZ() || box.maxZ>border.getMaxZ() || !world.noCollision(player,box))return false;
        for(int x=(int)Math.floor(box.minX);x<=(int)Math.floor(Math.nextDown(box.maxX));x++)
            for(int z=(int)Math.floor(box.minZ);z<=(int)Math.floor(Math.nextDown(box.maxZ));z++) {
                var floor=new BlockPos(x,feet.getY()-1,z);var state=world.getBlockState(floor);
                if(!state.isFaceSturdy(world,floor,Direction.UP) || !Block.isShapeFullBlock(state.getCollisionShape(world,floor))
                        || state.getBlock() instanceof FallingBlock || state.is(BlockTags.LEAVES) || hazardous(state)
                        || !world.getFluidState(floor).isEmpty())return false;
            }
        for(var p:BlockPos.betweenClosed(feet.offset(-radius,0,-radius),feet.offset(radius,(int)Math.ceil(height)-1,radius)))
            if(hazardous(world.getBlockState(p)) || !world.getFluidState(p).isEmpty())return false;
        return true;
    }
    public static boolean hazardous(BlockState state) {
        return state.is(BlockTags.FIRE) || state.getBlock() instanceof CampfireBlock || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL)
                || state.is(Blocks.END_GATEWAY) || state.is(Blocks.POINTED_DRIPSTONE);
    }
    public static PortalRecord.Site site(ServerLevel world,BlockPos pos) {
        return new PortalRecord.Site(world.dimension().location().toString(),pos.getX(),pos.getY(),pos.getZ());
    }
}
