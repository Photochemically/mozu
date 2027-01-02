package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.Vec3;

/** Listen to the first visible stem. Loaded chunks only; never request a structure search. */
final class ChorusSignal {
    private ChorusSignal(){}
    enum Cell { CLEAR, STEM, STONE, OTHER }
    static Cell cell(ServerLevel level,BlockPos at){
        var chunk=LightSite.loaded(level,at);
        if(chunk==null)return Cell.OTHER;
        var state=chunk.getBlockState(at);
        if(state.isAir())return Cell.CLEAR;
        if(state.is(Blocks.CHORUS_PLANT))return Cell.STEM;
        return state.is(Blocks.END_STONE)?Cell.STONE:Cell.OTHER;
    }
    static boolean intact(ServerLevel level,BlockPos at){
        return cell(level,at)==Cell.STEM && cell(level,at.below())==Cell.STONE && EchoThread.outer(at);
    }
    static BlockPos sight(Vec3 eye,Vec3 look,Function<BlockPos,Cell> read){
        if(!Double.isFinite(look.lengthSqr()) || look.lengthSqr()<.01)return null;
        BlockPos hit=BlockGetter.traverseBlocks(eye,eye.add(look.normalize().scale(6)),read,
            (reader,at)->reader.apply(at)==Cell.CLEAR?null:at.immutable(),reader->null);
        if(hit==null)return null;
        for(int i=0;i<5 && read.apply(hit)==Cell.STEM;i++){
            if(read.apply(hit.below())==Cell.STONE)return EchoThread.outer(hit)?hit:null;
            hit=hit.below();
        }
        return null;
    }
    static BlockPos sight(ServerPlayer p){
        return sight(p.getEyePosition(),p.getLookAngle(),at->cell(p.serverLevel(),at));
    }
    static final int RADIUS=8,BATCH=25,MAX_TILES=32;
    record Offset(int x,int z){}
    static final List<Offset> RINGS=rings();
    private static List<Offset> rings(){
        List<Offset> list=new ArrayList<>();
        for(int n=0;n<=RADIUS;n++)for(int x=-n;x<=n;x++)for(int z=-n;z<=n;z++)
            if(Math.max(Math.abs(x),Math.abs(z))==n)list.add(new Offset(x,z));
        return List.copyOf(list);
    }
    static final class Sweep {
        final BlockPos origin;
        final int limit;
        private int cursor;
        private BlockPos gateway,city;
        private Offset cityStart;
        Sweep(BlockPos origin,int view){
            this.origin=origin.immutable();
            int side=2*Math.max(0,Math.min(RADIUS,view))+1;
            limit=side*side;
        }
        boolean advance(java.util.function.Consumer<Offset> visit){
            int end=Math.min(limit,cursor+BATCH);
            while(cursor<end)visit.accept(RINGS.get(cursor++));
            return cursor==limit;
        }
        private double distance(BlockPos p){
            return Math.hypot((double)p.getX()-origin.getX(),(double)p.getZ()-origin.getZ());
        }
        boolean hear(BlockPos pos,boolean gate,Predicate<BlockPos> allowed){
            var old=gate?gateway:city;
            if(pos==null || !EchoThread.outer(pos) || !allowed.test(pos)
                    || distance(pos)>16*RADIUS || old!=null && distance(pos)>=distance(old))return false;
            if(gate)gateway=pos.immutable();else city=pos.immutable();
            return true;
        }
        private void listen(ServerLevel level,Structure endCity,Offset delta){
            int x=(origin.getX()>>4)+delta.x,z=(origin.getZ()>>4)+delta.z;
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if(chunk==null)return;
            Predicate<BlockPos> inside=p->level.getWorldBorder().isWithinBounds(p);
            if(endCity!=null){
                var start=chunk.getStartForStructure(endCity);
                if(start!=null && start.isValid() && start.getStructure()==endCity
                        && hear(start.getBoundingBox().getCenter(),false,inside))cityStart=delta;
            }
            int n=0;
            for(var be:chunk.getBlockEntities().values()){
                if(++n>MAX_TILES)break;
                if(be instanceof TheEndGatewayBlockEntity && !be.isRemoved() && be.getLevel()==level
                        && chunk.getBlockState(be.getBlockPos()).is(Blocks.END_GATEWAY))
                    hear(be.getBlockPos(),true,inside);
            }
        }
        void prune(Predicate<BlockPos> gateLive,Predicate<BlockPos> cityLive){
            if(gateway!=null && !gateLive.test(gateway))gateway=null;
            if(city!=null && !cityLive.test(city))city=null;
        }
        private boolean liveGate(ServerLevel level,BlockPos at){
            var chunk=LightSite.loaded(level,at);
            return chunk!=null && chunk.getBlockState(at).is(Blocks.END_GATEWAY)
                && chunk.getBlockEntities().get(at) instanceof TheEndGatewayBlockEntity gate
                && !gate.isRemoved() && gate.getLevel()==level;
        }
        private boolean liveCity(ServerLevel level,Structure type,BlockPos at){
            if(type==null || cityStart==null || !level.getWorldBorder().isWithinBounds(at))return false;
            var chunk=level.getChunkSource().getChunkNow((origin.getX()>>4)+cityStart.x,(origin.getZ()>>4)+cityStart.z);
            if(chunk==null)return false;
            var start=chunk.getStartForStructure(type);
            return start!=null && start.isValid() && start.getStructure()==type && at.equals(start.getBoundingBox().getCenter());
        }
        boolean advance(ServerLevel level){
            var type=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(BuiltinStructures.END_CITY);
            if(!advance(offset->listen(level,type,offset)))return false;
            // A chunk may unload or a gate break while the other rings are still being listened to.
            prune(pos->liveGate(level,pos),pos->liveCity(level,type,pos));
            return true;
        }
        private String bearing(BlockPos p,int x,int z){
            return LimboSurvey.heading(p.getX()-x,p.getZ()-z);
        }
        String report(int x,int z){
            if(city==null && gateway==null)return "根下只有风。附近已加载的地方没听到回应。";
            return (city==null?"":"城墙内传来一声咳嗽。末地城在"+bearing(city,x,z)+"。")
                +(gateway==null?"":"有石头在水里响。折跃门在"+bearing(gateway,x,z)+"。")
                +"只听见方位，当心虚空。";
        }
    }
}
