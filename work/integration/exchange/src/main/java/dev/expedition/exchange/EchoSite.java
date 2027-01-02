package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** Only natural, dry, level ground. No emergency platforms, height teleports or edits to the island. */
final class EchoSite {
    private EchoSite(){}
    static final int LENGTH=4;
    static final int PROBES=8;
    record Lane(BlockPos start,Direction forward){
        BlockPos step(int n){return start.relative(forward,n);}
        BlockPos gate(){return step(LENGTH);}
        boolean intact(java.util.function.Predicate<BlockPos> floor){
            for(int i=-1;i<=LENGTH+1;i++)for(int side=-1;side<=1;side++)
                if(!floor.test(step(i).relative(forward.getClockWise(),side)))return false;
            return true;
        }
    }
    static Lane lane(BlockPos start,Direction facing,java.util.function.Predicate<BlockPos> floor){
        for(var dir:List.of(facing,facing.getClockWise(),facing.getCounterClockWise(),facing.getOpposite())){
            var lane=new Lane(start,dir);
            if(lane.intact(floor))return lane;
        }
        return null;
    }
    static boolean ground(ServerLevel l,BlockPos p,boolean shore){
        if(shore?p.getY()<=19:!EchoThread.outer(p))return false;
        var c=LightSite.loaded(l,p);
        if(c==null || l.isOutsideBuildHeight(p.above(2)) || l.isOutsideBuildHeight(p.below()))return false;
        var base=c.getBlockState(p.below());
        if(shore?!"dimdoors:unravelled_fabric".equals(BuiltInRegistries.BLOCK.getKey(base.getBlock()).toString())
                :!base.is(Blocks.END_STONE))return false;
        if(!LightSite.floor(base))return false;
        for(int i=0;i<=2;i++){
            var state=c.getBlockState(p.above(i));
            if(!state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity())return false;
        }
        return true;
    }
    static boolean pad(BlockPos p,java.util.function.Predicate<BlockPos> floor){
        if(!floor.test(p))return false;
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)
            if((x!=0 || z!=0) && !floor.test(p.offset(x,0,z)))return false;
        return true;
    }
    // The four corners keep the landing out of both arms and the rotating eye at any tide.
    static List<ChunkPos> destinations(long seed,BlockPos origin){
        int x=Math.floorDiv(origin.getX(),4),z=Math.floorDiv(origin.getZ(),4);
        var area=LimboTide.zone(seed,x,z,0).region();
        int a=x<area.x()?-64:64,b=z<area.z()?-64:64;
        var cells=new ArrayList<ChunkPos>();
        for(int[] offset:new int[][]{{a,b},{-a,b},{a,-b},{-a,-b}})
            for(int side:new int[]{0,-1})
                cells.add(new ChunkPos(Math.floorDiv(area.x()+offset[0],16)+side,Math.floorDiv(area.z()+offset[1],16)+side));
        return List.copyOf(cells);
    }
    static boolean free(ServerLevel l,BlockPos p,boolean shore){
        if(!pad(p,at->ground(l,at,shore)))return false;
        for(int a:new int[]{-1,1})for(int b:new int[]{-1,1})
            if(!l.areEntitiesLoaded(ChunkPos.asLong(p.offset(a,0,b))))return false;
        if(shore && LimboTide.zone(l.getSeed(),p.getX(),p.getZ(),0).distance()<3)return false;
        var box=new AABB(p).expandTowards(0,1,0);
        var clear=box.inflate(1,.5,1);
        // Including players already moved earlier this same server tick, before spatial tracking catches up.
        for(var other:l.players())if(other.isAlive() && !other.isSpectator() && other.getBoundingBox().intersects(clear))return false;
        return l.getEntitiesOfClass(LivingEntity.class,clear,e->e.isAlive() && !e.isSpectator()).isEmpty()
            && l.noCollision(box.deflate(.01));
    }
    /** Eight attempts at most, each inside one FULL chunk. Never ask the generator for a height. */
    static BlockPos landing(ServerLevel l,ChunkPos cell){
        var c=l.getChunkSource().getChunkNow(cell.x,cell.z);
        if(c==null)return null;
        for(int r=0;r<=6;r++)for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=r)continue;
            int x=cell.getMinBlockX()+8+dx,z=cell.getMinBlockZ()+8+dz;
            int y=c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1;
            var at=new BlockPos(x,y,z);
            if(free(l,at,true))return at;
        }
        return null;
    }
    static BlockPos home(BlockPos start,java.util.function.Predicate<BlockPos> safe){
        for(int r=0;r<=5;r++)for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=r)continue;
            for(int dy:new int[]{0,1,-1,2,-2}){
                var at=start.offset(dx,dy,dz);
                if(safe.test(at))return at;
            }
        }
        return null;
    }
}
