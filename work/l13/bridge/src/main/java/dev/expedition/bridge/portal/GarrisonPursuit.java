package dev.expedition.bridge.portal;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.pathfinder.*;
import dev.expedition.bridge.domain.PortalRecord;
import static dev.expedition.bridge.portal.GarrisonRoute.*;

/** Aid only an awakened roster zombie whose own navigation has gone idle
 * in pursuit. No goal selection, teleport, new target or persistent AI state. */
final class GarrisonPursuit {
    private final GarrisonRoute.Queue requests=new GarrisonRoute.Queue();
    private static final class Motion {
        UUID target;
        BlockPos last;
        long checked,next;
        Path assisted;
        BlockPos goal;
        int index;
        long progress;
    }
    // Neither the samples nor vanilla Path retain a reference to their owner.
    private final Map<Mob,Motion> motion=new WeakHashMap<>();
    private static boolean eligible(ServerLevel world,Mob mob,ServerPlayer player){
        return mob.getType()==EntityType.ZOMBIE&&mob.isAlive()&&!mob.isRemoved()&&!mob.isNoAi()
            &&!mob.isPassenger()&&!mob.isLeashed()&&!mob.isInWater()&&mob.onGround()
            &&mob.getNavigation() instanceof GroundPathNavigation
            &&player.level()==world&&player.isAlive()&&!player.isRemoved()&&!player.isSpectator()&&!player.isCreative()
            &&player.onGround()&&mob.getTarget()==player;
    }
    void observe(ServerLevel world,Mob mob,UUID id){
        var m=motion.get(mob);
        var nav=mob.getNavigation();
        if(m!=null&&m.assisted!=null){
            if(nav.getPath()!=m.assisted||nav.isDone())m.assisted=null;
            else if(!(mob.getTarget() instanceof ServerPlayer p)||!p.getUUID().equals(m.target)
                    ||p.level()!=world||!p.isAlive()||p.isSpectator()||p.isCreative()
                    ||mob.isPassenger()||mob.isLeashed()||mob.isNoAi()||!same(world,mob,id,p)
                    ||drifted(m.goal,p.blockPosition())||!nextSafe(world,mob,m.assisted)
                    ||m.index==m.assisted.getNextNodeIndex()&&world.getGameTime()-m.progress>=40){
                nav.stop();
                m.assisted=null;
                m.last=null;
                m.next=world.getGameTime()+delay(mob.getUUID());
                return;
            }else{
                if(m.index!=m.assisted.getNextNodeIndex()){
                    m.index=m.assisted.getNextNodeIndex();m.progress=world.getGameTime();
                }
                return;
            }
        }
        if(!nav.isDone()||!(mob.getTarget() instanceof ServerPlayer target)||!eligible(world,mob,target))return;
        long now=world.getGameTime();
        if(m==null)motion.put(mob,m=new Motion());
        if(now<m.next)return;
        if(!candidate(mob.blockPosition(),target.blockPosition()))return;
        var here=mob.blockPosition();
        boolean stalled=here.equals(m.last)&&target.getUUID().equals(m.target)&&now-m.checked==10;
        m.last=here;m.target=target.getUUID();m.checked=now;
        if(stalled)requests.offer(new Ticket(id,mob.getUUID(),m.target,now));
    }
    static boolean drifted(BlockPos goal,BlockPos now){
        return Math.abs(goal.getY()-now.getY())>=2||goal.distSqr(now)>16;
    }
    static int delay(UUID unit){return 10+Math.floorMod(unit.hashCode(),20);}
    // Bound inspection independently of the number of players, loaded floors
    // and units in the dungeon. Never keep mob references across searches.
    private static Traffic traffic(ServerLevel level,Mob mob,PortalRecord portal,Terrain terrain){
        var nearby=new ArrayList<Mob>();
        level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class),
                mob.getBoundingBox().inflate(5,4,5),
                other->other!=mob&&other.isAlive()&&!other.isRemoved()&&FieldWatch.active(other,portal),
                nearby,24);
        var traffic=new Traffic();
        for(var other:nearby){
            traffic.occupy(node(terrain,other.blockPosition()));
            var path=other.getNavigation().getPath();
            if(path==null||path.isDone())continue;
            int first=path.getNextNodeIndex();
            for(int i=first;i<Math.min(first+3,path.getNodeCount());i++)traffic.lead(path.getNodePos(i));
        }
        return traffic;
    }
    private static boolean nextSafe(ServerLevel world,Mob mob,Path path){
        var portal=InstanceSpawnGuard.ownerAt(world,mob.blockPosition());
        return portal!=null&&stand(pos->survey(world,portal,pos),path.getNextNodePos());
    }
    private static boolean same(ServerLevel world,Mob mob,UUID id,ServerPlayer player){
        var owner=FieldWatch.owner(world,mob);
        return owner!=null&&owner.id().equals(id)&&owner==InstanceSpawnGuard.ownerAt(world,player.blockPosition());
    }
    void end(ServerLevel level){
        requests.run(level.getGameTime(),ticket->route(level,ticket));
    }
    void describe(UUID id,JsonObject out){
        var stats=requests.stats(id);
        if(stats!=null){
            var gson=new Gson();
            var paths=gson.toJsonTree(stats).getAsJsonObject();
            paths.add("stops",gson.toJsonTree(requests.stops(id)));
            out.add("fieldPaths",paths);
        }
    }
    private Outcome route(ServerLevel level,Ticket t){
        if(!(level.getEntity(t.unit()) instanceof Mob mob)||!(mob.getTarget() instanceof ServerPlayer p)
                ||!t.target().equals(p.getUUID())||!eligible(level,mob,p)||!mob.getNavigation().isDone()
                ||!same(level,mob,t.pocket(),p))return Outcome.INVALID;
        var m=motion.get(mob);
        if(m==null||!mob.blockPosition().equals(m.last)||!t.target().equals(m.target))return Outcome.INVALID;
        var portal=InstanceSpawnGuard.ownerAt(level,mob.blockPosition());
        m.next=level.getGameTime()+60;
        var cells=new HashMap<BlockPos,Cell>();
        Terrain terrain=pos->cells.computeIfAbsent(pos,key->survey(level,portal,key));
        var start=node(terrain,m.last);
        var goal=node(terrain,p.blockPosition());
        if(!inRange(start,goal))return Outcome.RANGE;
        if(!stand(terrain,start))return Outcome.START;
        if(!stand(terrain,goal))return Outcome.TARGET;
        var traffic=traffic(level,mob,portal,terrain);
        var plan=search(terrain,start,goal,traffic);
        if(plan.steps().isEmpty())return plan.limited()?Outcome.LIMITED:Outcome.BLOCKED;
        if(traffic.yieldFirst(plan.steps())){
            m.next=level.getGameTime()+delay(t.unit());
            return Outcome.CONGESTED;
        }
        var nodes=new ArrayList<Node>();
        for(var pos:plan.steps()){
            if(InstanceSpawnGuard.ownerAt(level,pos)!=portal)return Outcome.INVALID;
            var n=new Node(pos.getX(),pos.getY(),pos.getZ());
            n.type=BlockPathTypes.WALKABLE;
            nodes.add(n);
        }
        var path=new Path(nodes,plan.steps().get(nodes.size()-1),true);
        var nav=mob.getNavigation();
        if(!nav.moveTo(path,1.0)||nav.getPath()!=path)return Outcome.REJECTED;
        m.assisted=path;
        m.index=path.getNextNodeIndex();
        m.progress=level.getGameTime();
        m.goal=p.blockPosition().immutable();
        return Outcome.STARTED;
    }
    private static Cell survey(ServerLevel level,PortalRecord portal,BlockPos pos){
        if(!portal.destination().bounds().contains(pos.getX(),pos.getY(),pos.getZ())
                ||!level.getWorldBorder().isWithinBounds(pos)||level.isOutsideBuildHeight(pos))return Cell.BLOCKED;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return Cell.BLOCKED;
        var state=chunk.getBlockState(pos);
        if(!state.getFluidState().isEmpty()||state.hasBlockEntity())return Cell.BLOCKED;
        if(state.isAir())return Cell.CLEAR;
        if(state.is(Blocks.MAGMA_BLOCK)||state.is(Blocks.CACTUS)||state.is(Blocks.POWDER_SNOW)
                ||state.getBlock() instanceof FallingBlock)return Cell.BLOCKED;
        if(state.getBlock() instanceof SlabBlock)return state.getValue(SlabBlock.TYPE)
                ==net.minecraft.world.level.block.state.properties.SlabType.BOTTOM?Cell.HALF:Cell.FLOOR;
        return state.getBlock() instanceof StairBlock||state.isCollisionShapeFullBlock(level,pos)?Cell.FLOOR:Cell.BLOCKED;
    }
}
