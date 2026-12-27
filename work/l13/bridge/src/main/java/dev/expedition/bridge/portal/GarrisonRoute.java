package dev.expedition.bridge.portal;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Short walking detours on surveyed, dry cells. No diagonal corners or vertical
 * jumps in place. A partial search is never handed to navigation. */
final class GarrisonRoute {
    static final int MAX_VISITS=192, MAX_STEPS=36;
    static final int GLOBAL=2, MAX_HORIZONTAL=28;
    // A nine-block climb on alternating lower/double slabs needs 18 horizontal
    // cells before either landing. Keep the frontier and total path caps fixed.
    static boolean inRange(BlockPos from,BlockPos to){
        int dy=Math.abs(from.getY()-to.getY());
        long dx=(long)from.getX()-to.getX(), dz=(long)from.getZ()-to.getZ();
        return dy>=2&&dy<=10&&dx*dx+dz*dz<=MAX_HORIZONTAL*MAX_HORIZONTAL;
    }
    static boolean candidate(BlockPos from,BlockPos to){
        // Allow for normalization of either endpoint on a bottom slab.
        int dy=Math.abs(from.getY()-to.getY());
        long dx=(long)from.getX()-to.getX(),dz=(long)from.getZ()-to.getZ();
        return dy>=1&&dy<=11&&dx*dx+dz*dz<=MAX_HORIZONTAL*MAX_HORIZONTAL;
    }
    // A one-block difference on the landing may normalize back to the same floor.
    // Only ambiguous heights need block probes. Never spend a shared ticket on those.
    static boolean surveyedCandidate(BlockPos from,BlockPos to,Terrain terrain){
        if(!candidate(from,to))return false;
        int dy=Math.abs(from.getY()-to.getY());
        return dy>=3&&dy<=9 || inRange(node(terrain,from),node(terrain,to));
    }
    enum Cell { CLEAR, FLOOR, HALF, BLOCKED }
    interface Terrain { Cell at(BlockPos p); }
    record Plan(List<BlockPos> steps,int visited,boolean limited){}
    private record Step(BlockPos pos,Step parent,int length,int cost,int score){}
    /** Per search, not a persistent reservation. Only nearby guards in this
     * pocket contribute. Busy squares are expensive but still traversable. */
    static final class Traffic {
        private final Set<BlockPos> bodies=new HashSet<>(),leading=new HashSet<>();
        // A failed vanilla approach should lose a tie to a second stair.
        // It is not a body reservation. Keep a sole usable corridor available.
        private BlockPos stalled;
        void avoid(BlockPos p){stalled=p.immutable();}
        int penalty(BlockPos p){return cost(p)+(p.equals(stalled)?4:0);}
        void occupy(BlockPos p){bodies.add(p.immutable());}
        void lead(BlockPos p){leading.add(p.immutable());}
        int cost(BlockPos p){return (bodies.contains(p)?5:0)+(leading.contains(p)?3:0);}
        boolean yieldFirst(List<BlockPos> steps){
            for(int i=0;i<Math.min(2,steps.size());i++)if(cost(steps.get(i))>0)return true;
            return false;
        }
    }
    private static final Direction[] HORIZONTAL={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final int[] HEIGHTS={0,1,-1};

    // Vanilla navigation represents a bottom slab by the node above the slab.
    // Use half-block units for the actual climb/drop, including mixed surfaces.
    static BlockPos node(Terrain t,BlockPos feet){
        return t.at(feet)==Cell.HALF?feet.above():feet;
    }
    static boolean stand(Terrain terrain,BlockPos p){
        if(terrain.at(p)!=Cell.CLEAR||terrain.at(p.above())!=Cell.CLEAR)return false;
        var support=terrain.at(p.below());
        return support==Cell.FLOOR||support==Cell.HALF;
    }
    static boolean edge(Terrain t,BlockPos from,BlockPos to){
        int rise=to.getY()-from.getY();
        if(Math.abs(rise)>1||Math.abs(to.getX()-from.getX())+Math.abs(to.getZ()-from.getZ())!=1
                ||!stand(t,to))return false;
        if(rise==0)return true;
        var low=rise>0?from:to;
        var high=rise>0?to:from;
        if(t.at(low.below())==Cell.HALF&&t.at(high.below())!=Cell.HALF)return false;
        return t.at(low.above(2))==Cell.CLEAR;
    }
    // Recheck the approach too. A new ceiling or a removed slab can invalidate a
    // climb while leaving the destination node perfectly usable in isolation.
    static boolean stillWalkable(Terrain terrain,BlockPos from,BlockPos next){
        return stand(terrain,from)&&edge(terrain,from,next);
    }
    private static int distance(BlockPos p,BlockPos target){
        return Math.abs(p.getX()-target.getX())+Math.abs(p.getZ()-target.getZ());
    }
    static Plan search(Terrain terrain,BlockPos start,BlockPos target){
        return search(terrain,start,target,new Traffic());
    }
    static Plan search(Terrain terrain,BlockPos start,BlockPos target,Traffic traffic){
        if(!inRange(start,target)||!stand(terrain,start)||!stand(terrain,target))
            return new Plan(List.of(),0,false);
        var frontier=new PriorityQueue<>(Comparator.comparingInt(Step::score)
                .thenComparingInt(s->-s.length).thenComparing(Step::pos));
        var best=new HashMap<BlockPos,Integer>();
        best.put(start,0);
        frontier.add(new Step(start,null,0,0,0));
        int visits=0;
        while(!frontier.isEmpty()&&visits<MAX_VISITS){
            var step=frontier.poll();
            var pos=step.pos;
            if(best.get(pos)<step.cost)continue;
            visits++;
            if(pos.equals(target)||pos.getY()==target.getY()&&edge(terrain,pos,target)){
                var path=new ArrayDeque<BlockPos>();
                for(var cursor=step;cursor.parent!=null;cursor=cursor.parent)path.addFirst(cursor.pos);
                return new Plan(List.copyOf(path),visits,false);
            }
            if(step.length==MAX_STEPS)continue;
            for(var direction:HORIZONTAL){
                var next=pos.relative(direction);
                for(int dy:HEIGHTS){
                    var at=next.above(dy);
                    int length=step.length+1;
                    int cost=step.cost+1+traffic.penalty(at);
                    if(best.getOrDefault(at,Integer.MAX_VALUE)<=cost||!edge(terrain,pos,at))continue;
                    int horizontal=distance(at,target),vertical=Math.abs(at.getY()-target.getY());
                    if(length+Math.max(horizontal-1,vertical)>MAX_STEPS)continue;
                    best.put(at,cost);
                    frontier.add(new Step(at,step,length,cost,cost+Math.max(horizontal-1,vertical)));
                }
            }
        }
        return new Plan(List.of(),visits,!frontier.isEmpty());
    }

    record Ticket(UUID pocket,UUID unit,UUID target,long tick){}
    enum Outcome { INVALID, LIMITED, RANGE, START, TARGET, BLOCKED, STARTED, REJECTED, CONGESTED }
    record Stats(long offered,int pending,long stale,long limited,long blocked,long started,long rejected,long overflow,long congested){}
    static final class Queue {
        private static final int PER_POCKET=128, POCKETS=128;
        private static final class Lane {
            final LinkedHashMap<UUID,Ticket> units=new LinkedHashMap<>();
            final EnumMap<Outcome,Long> stops=new EnumMap<>(Outcome.class);
            long offered,stale,limited,blocked,started,rejected,overflow,congested;
            // Rotate by existing combat target without changing any AI targets.
            final LinkedHashMap<UUID,LinkedHashSet<UUID>> players=new LinkedHashMap<>();
            void put(Ticket ticket){
                var old=units.put(ticket.unit,ticket);
                if(old!=null){
                    if(old.target.equals(ticket.target))return;
                    var group=players.get(old.target);
                    group.remove(old.unit);
                    if(group.isEmpty())players.remove(old.target);
                }
                players.computeIfAbsent(ticket.target,k->new LinkedHashSet<>()).add(ticket.unit);
            }
            Ticket take(){
                var player=players.keySet().iterator().next();
                var group=players.remove(player);
                var unit=group.iterator().next();
                group.remove(unit);
                if(!group.isEmpty())players.put(player,group);
                return units.remove(unit);
            }
        }
        private final LinkedHashMap<UUID,Lane> lanes=new LinkedHashMap<>(16,0.75f,true);
        private final ArrayDeque<UUID> ready=new ArrayDeque<>();
        private long last=Long.MIN_VALUE;
        Map<Outcome,Long> stops(UUID id){
            var lane=lanes.get(id);
            return lane==null?Map.of():Map.copyOf(lane.stops);
        }
        Stats stats(UUID id){
            var l=lanes.get(id);
            return l==null?null:new Stats(l.offered,l.units.size(),l.stale,l.limited,l.blocked,l.started,l.rejected,l.overflow,l.congested);
        }
        void offer(Ticket ticket){
            var lane=lanes.get(ticket.pocket);
            if(lane==null){
                if(lanes.size()>=POCKETS){
                    var it=lanes.values().iterator();
                    while(it.hasNext())if(it.next().units.isEmpty()){it.remove();break;}
                    if(lanes.size()>=POCKETS)return;
                }
                lanes.put(ticket.pocket,lane=new Lane());
            }
            if(lane.units.containsKey(ticket.unit)){lane.put(ticket);return;}
            if(lane.units.size()>=PER_POCKET){lane.overflow++;return;}
            if(lane.units.isEmpty())ready.addLast(ticket.pocket);
            lane.put(ticket);
            lane.offered++;
        }
        void run(long now,java.util.function.Function<Ticket,Outcome> attempt){
            if(last==now)return;
            last=now;
            for(int left=Math.min(ready.size(),GLOBAL);left>0;left--){
                var id=ready.removeFirst();
                var lane=lanes.get(id);
                var ticket=lane.take();
                if(!lane.units.isEmpty())ready.addLast(id);
                var result=now<ticket.tick||now-ticket.tick>=10?Outcome.INVALID:attempt.apply(ticket);
                switch(result){
                    case STARTED -> lane.started++;
                    case CONGESTED -> lane.congested++;
                    case REJECTED -> lane.rejected++;
                    case RANGE, START, TARGET, BLOCKED -> { lane.blocked++;lane.stops.merge(result,1L,Long::sum); }
                    case INVALID -> lane.stale++;
                    case LIMITED -> lane.limited++;
                }
            }
        }
    }
}
