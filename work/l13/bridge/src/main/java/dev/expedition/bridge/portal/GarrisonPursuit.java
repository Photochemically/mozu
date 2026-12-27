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
import dev.expedition.bridge.portal.PursuitSample.Decision;

/** Aid only an awakened roster zombie whose navigation has stalled
 * in pursuit. No goal selection, teleport, new target or persistent AI state. */
final class GarrisonPursuit {
    private final GarrisonRoute.Queue requests=new GarrisonRoute.Queue();
    private static final class Motion {
        UUID target;
        final PursuitSample sample=new PursuitSample();
        long observed,next,offers,starts,startedAt;
        Decision decision;
        Outcome outcome;
        long outcomeTick;
        int heightGap,horizontalSquared,visited,steps;
        long stalledTicks;
        boolean detour;
        void skip(Decision reason){decision=reason;sample.clear();}
        Path assisted;
        BlockPos start,goal;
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
        var m=motion.computeIfAbsent(mob,k->new Motion());
        var nav=mob.getNavigation();
        long now=m.observed=world.getGameTime();
        if(m.assisted!=null){
            if(nav.getPath()!=m.assisted||nav.isDone())m.assisted=null;
            else if(!(mob.getTarget() instanceof ServerPlayer p)||!p.getUUID().equals(m.target)
                    ||p.level()!=world||!p.isAlive()||p.isSpectator()||p.isCreative()
                    ||mob.isPassenger()||mob.isLeashed()||mob.isNoAi()||!same(world,mob,id,p)
                    ||drifted(m.goal,p.blockPosition())||!nextSafe(world,mob,m)
                    ||m.index==m.assisted.getNextNodeIndex()&&world.getGameTime()-m.progress>=40){
                nav.stop();
                m.assisted=null;
                m.skip(Decision.RELEASED);
                m.next=world.getGameTime()+delay(mob.getUUID());
                return;
            }else{
                m.skip(Decision.FOLLOWING);
                if(m.index!=m.assisted.getNextNodeIndex()){
                    m.index=m.assisted.getNextNodeIndex();m.progress=world.getGameTime();
                }
                return;
            }
        }
        if(!(mob.getTarget() instanceof ServerPlayer target)){m.skip(Decision.NO_TARGET);return;}
        if(!eligible(world,mob,target)){m.skip(Decision.INELIGIBLE);return;}
        if(now<m.next){m.skip(Decision.COOLDOWN);return;}
        var origin=mob.blockPosition();var goal=target.blockPosition();
        if(!candidate(origin,goal)){m.skip(Decision.RANGE);return;}
        int gap=Math.abs(origin.getY()-goal.getY());
        if(gap<3||gap>9){
            var owner=InstanceSpawnGuard.ownerAt(world,origin);
            if(owner==null||!owner.id().equals(id)||owner!=InstanceSpawnGuard.ownerAt(world,goal)
                    ||!surveyedCandidate(origin,goal,pos->survey(world,owner,pos))){
                m.skip(Decision.RANGE);return;
            }
        }
        m.target=target.getUUID();
        var active=nav.isDone()?null:nav.getPath();
        m.decision=m.sample.observe(now,m.target,target.blockPosition(),mob.blockPosition(),
                mob.getX(),mob.getY(),mob.getZ(),active,active==null?-1:active.getNextNodeIndex());
        if(m.decision==Decision.IDLE_REQUEST||m.decision==Decision.STUCK_REQUEST){
            m.offers++;
            requests.offer(new Ticket(id,mob.getUUID(),m.target,now));
        }
    }
    void describeUnit(Mob mob,JsonObject row){
        var m=motion.get(mob);
        if(m==null||m.decision==null)return;
        var nav=mob.getNavigation();
        var trace=new JsonObject();
        trace.addProperty("sampleTick",m.observed);
        trace.addProperty("decision",m.decision.name());
        trace.addProperty("stationaryTicks",m.sample.stationaryTicks());
        trace.addProperty("offers",m.offers);
        trace.addProperty("starts",m.starts);
        if(m.outcome!=null){
            trace.addProperty("lastResult",m.outcome.name());
            trace.addProperty("lastResultTick",m.outcomeTick);
            if(m.outcome!=Outcome.INVALID){
                trace.addProperty("lastStationaryTicks",m.stalledTicks);
                trace.addProperty("lastVisited",m.visited);
                trace.addProperty("lastSteps",m.steps);
                trace.addProperty("lastDetour",m.detour);
                trace.addProperty("lastHeightGap",m.heightGap);
                trace.addProperty("lastHorizontalSquared",m.horizontalSquared);
            }
        }
        if(m.starts>0)trace.addProperty("lastStartTick",m.startedAt);
        var path=nav.getPath();
        trace.addProperty("navigation",nav.isDone()?"IDLE":path==m.assisted?"ASSISTED":"VANILLA");
        if(path!=null){
            trace.addProperty("index",path.getNextNodeIndex());
            trace.addProperty("nodes",path.getNodeCount());
        }
        row.add("pursuit",trace);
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
    private static boolean nextSafe(ServerLevel world,Mob mob,Motion m){
        var portal=InstanceSpawnGuard.ownerAt(world,mob.blockPosition());
        var path=m.assisted;
        int index=path.getNextNodeIndex();
        var from=index==0?m.start:path.getNodePos(index-1);
        return portal!=null&&stillWalkable(pos->survey(world,portal,pos),from,path.getNextNodePos());
    }
    private static boolean same(ServerLevel world,Mob mob,UUID id,ServerPlayer player){
        var owner=FieldWatch.owner(world,mob);
        return owner!=null&&owner.id().equals(id)&&owner==InstanceSpawnGuard.ownerAt(world,player.blockPosition());
    }
    void end(ServerLevel level){
        requests.run(level.getGameTime(),ticket->{
            if(!(level.getEntity(ticket.unit()) instanceof Mob mob))return Outcome.INVALID;
            var m=motion.get(mob);
            if(m==null)return Outcome.INVALID;
            m.outcomeTick=level.getGameTime();
            return m.outcome=route(level,ticket,mob,m);
        });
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
    private Outcome route(ServerLevel level,Ticket t,Mob mob,Motion m){
        if(!(mob.getTarget() instanceof ServerPlayer p)||!t.target().equals(p.getUUID())||!eligible(level,mob,p)
                ||!same(level,mob,t.pocket(),p))return Outcome.INVALID;
        var nav=mob.getNavigation();
        var active=nav.isDone()?null:nav.getPath();
        if(!m.sample.current(t.target(),p.blockPosition(),mob.blockPosition(),mob.getX(),mob.getY(),mob.getZ(),
                active,active==null?-1:active.getNextNodeIndex()))return Outcome.INVALID;
        m.stalledTicks=m.sample.stationaryTicks();
        m.visited=m.steps=0;m.detour=false;
        m.sample.clear();
        var portal=InstanceSpawnGuard.ownerAt(level,mob.blockPosition());
        var cells=new HashMap<BlockPos,Cell>();
        Terrain terrain=pos->cells.computeIfAbsent(pos,key->survey(level,portal,key));
        var start=node(terrain,mob.blockPosition());
        var goal=node(terrain,p.blockPosition());
        m.heightGap=Math.abs(start.getY()-goal.getY());
        m.horizontalSquared=(int)Math.min(Integer.MAX_VALUE,start.distSqr(goal)-m.heightGap*m.heightGap);
        if(!inRange(start,goal))return Outcome.RANGE;
        m.next=level.getGameTime()+60;
        if(!stand(terrain,start))return Outcome.START;
        if(!stand(terrain,goal))return Outcome.TARGET;
        var traffic=traffic(level,mob,portal,terrain);
        BlockPos stalled=null;
        if(active!=null && !active.isDone() && m.stalledTicks>=40){
            var next=active.getNextNodePos();
            if(!next.equals(start)){
                stalled=next;
                traffic.avoid(next);
            }
        }
        var plan=search(terrain,start,goal,traffic);
        m.visited=plan.visited();
        m.steps=plan.steps().size();
        if(plan.steps().isEmpty())return plan.limited()?Outcome.LIMITED:Outcome.BLOCKED;
        m.detour=stalled!=null&&!plan.steps().get(0).equals(stalled);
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
        // Navigation reuses equal paths, including their old node index. Never
        // claim a vanilla path as ours or restart a still-active identical route.
        if(path.sameAs(nav.getPath())){
            if(active!=null)return Outcome.REJECTED;
            nav.stop();
        }
        if(!nav.moveTo(path,1.0)||nav.getPath()!=path)return Outcome.REJECTED;
        m.starts++;
        m.startedAt=level.getGameTime();
        m.start=start.immutable();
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
