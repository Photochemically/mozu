package dev.expedition.bridge.portal;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Short walking detours on surveyed, dry cells. No diagonal corners or vertical
 * jumps in place. A partial search is never handed to navigation. */
final class GarrisonRoute {
    static final int MAX_VISITS=192, MAX_STEPS=36;
    static final int GLOBAL=2;
    enum Cell { CLEAR, FLOOR, HALF, BLOCKED }
    interface Terrain { Cell at(BlockPos p); }
    record Plan(List<BlockPos> steps,int visited,boolean limited){}
    private record Step(BlockPos pos,Step parent,int length,int score){}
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
    private static int distance(BlockPos p,BlockPos target){
        return Math.abs(p.getX()-target.getX())+Math.abs(p.getZ()-target.getZ());
    }
    static Plan search(Terrain terrain,BlockPos start,BlockPos target){
        int rise=Math.abs(start.getY()-target.getY());
        if(rise<2||rise>10||start.distSqr(target)>400||!stand(terrain,start)||!stand(terrain,target))
            return new Plan(List.of(),0,false);
        var frontier=new PriorityQueue<>(Comparator.comparingInt(Step::score)
                .thenComparingInt(s->-s.length).thenComparing(Step::pos));
        var best=new HashMap<BlockPos,Integer>();
        best.put(start,0);
        frontier.add(new Step(start,null,0,0));
        int visits=0;
        while(!frontier.isEmpty()&&visits<MAX_VISITS){
            var step=frontier.poll();
            var pos=step.pos;
            if(best.get(pos)<step.length)continue;
            visits++;
            if(pos.getY()==target.getY()&&distance(pos,target)<=1){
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
                    if(best.getOrDefault(at,Integer.MAX_VALUE)<=length||!edge(terrain,pos,at))continue;
                    int horizontal=distance(at,target),vertical=Math.abs(at.getY()-target.getY());
                    if(length+Math.max(horizontal-1,vertical)>MAX_STEPS)continue;
                    best.put(at,length);
                    frontier.add(new Step(at,step,length,length+horizontal+vertical));
                }
            }
        }
        return new Plan(List.of(),visits,!frontier.isEmpty());
    }

    record Ticket(UUID pocket,UUID unit,UUID target,long tick){}
    enum Outcome { INVALID, LIMITED, BLOCKED, STARTED, REJECTED }
    record Stats(long offered,int pending,long stale,long limited,long blocked,long started,long rejected,long overflow){}
    static final class Queue {
        private static final int PER_POCKET=128, POCKETS=128;
        private static final class Lane {
            final LinkedHashMap<UUID,Ticket> units=new LinkedHashMap<>();
            long offered,stale,limited,blocked,started,rejected,overflow;
        }
        private final LinkedHashMap<UUID,Lane> lanes=new LinkedHashMap<>(16,0.75f,true);
        private final ArrayDeque<UUID> ready=new ArrayDeque<>();
        private long last=Long.MIN_VALUE;
        Stats stats(UUID id){
            var l=lanes.get(id);
            return l==null?null:new Stats(l.offered,l.units.size(),l.stale,l.limited,l.blocked,l.started,l.rejected,l.overflow);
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
            if(lane.units.replace(ticket.unit,ticket)!=null)return;
            if(lane.units.size()>=PER_POCKET){lane.overflow++;return;}
            if(lane.units.isEmpty())ready.addLast(ticket.pocket);
            lane.units.put(ticket.unit,ticket);
            lane.offered++;
        }
        void run(long now,java.util.function.Function<Ticket,Outcome> attempt){
            if(last==now)return;
            last=now;
            for(int left=Math.min(ready.size(),GLOBAL);left>0;left--){
                var id=ready.removeFirst();
                var lane=lanes.get(id);
                var ticket=lane.units.remove(lane.units.keySet().iterator().next());
                if(!lane.units.isEmpty())ready.addLast(id);
                var result=now<ticket.tick||now-ticket.tick>=10?Outcome.INVALID:attempt.apply(ticket);
                switch(result){
                    case STARTED -> lane.started++;
                    case REJECTED -> lane.rejected++;
                    case BLOCKED -> lane.blocked++;
                    case INVALID -> lane.stale++;
                    case LIMITED -> lane.limited++;
                }
            }
        }
    }
}
