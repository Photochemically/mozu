package dev.expedition.bridge.content.wda;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import dev.expedition.bridge.domain.InteriorRoom;

/** Only filtered template entities need a ground projection. Flood on the resolved level only. */
final class FieldPositions {
    private static final Direction[] DIRECTIONS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final class Wing {
        final List<BlockPos> roots;
        final Queue<BlockPos> queue=new ArrayDeque<>();
        final Set<BlockPos> seen=new HashSet<>();
        final List<BlockPos> sites=new ArrayList<>();
        final List<BlockPos> visited=new ArrayList<>();
        final InteriorRoom room;
        Wing(List<BlockPos> positions,InteriorRoom room){
            this.room=room;
            roots=positions;
            for(var p:positions)offer(p);
        }
        void offer(BlockPos p){
            if(seen.add(p)&&(room==null||LargeEncounterSites.roomSpace(room,p)))queue.add(p);
        }
    }
    private final boolean residentSeeds;
    private final List<Wing> wings=new ArrayList<>();
    private final List<BlockPos> accepted=new ArrayList<>();
    private int maxPerWing;
    private final int target;
    private final Map<BlockPos,Boolean> safe=new HashMap<>();
    private int turn;
    FieldPositions(List<LargeEncounterSites.Sector> groups,List<BlockPos> residents,int count){
        this(groups,residents,count,null);
    }
    FieldPositions(List<LargeEncounterSites.Sector> groups,List<BlockPos> residents,int count,PlagueLayout asylum){
        target=count;
        residentSeeds=asylum==null && groups.isEmpty();
        for(var group:groups){
            var owner=asylum==null?null:asylum.rooms().stream().skip(1)
                    .filter(room->group.feet().stream().allMatch(p->LargeEncounterSites.roomSpace(room,p)))
                    .findFirst().orElseThrow();
            wings.add(new Wing(group.feet(),owner));
        }
        if(residentSeeds)for(var p:residents.stream().distinct().sorted().limit(32).toList()){
            // The original villager itself may have stood on a path block with fractional footing.
            var origins=new ArrayList<BlockPos>();origins.add(p);
            for(var d:DIRECTIONS)origins.add(p.relative(d));
            wings.add(new Wing(origins,null));
        }
        maxPerWing=wings.isEmpty()?0:Math.min(24,Math.max(4,(count+wings.size()-1)/wings.size()+4));
    }
    boolean step(long started,long nanos,Predicate<BlockPos> clear){
        return step(started,nanos,clear,p->false);
    }
    // Some WDA entities settle up to two blocks after being spawned. A filtered
    // entity never ticks, so follow its air column, stopping at the first obstacle.
    // The resulting feet still require the full safety and ownership check.
    static BlockPos settle(BlockPos start,Predicate<BlockPos> air){
        var p=start;
        for(int i=0;i<2 && air.test(p.below());i++)p=p.below();
        return p;
    }
    boolean step(long started,long nanos,Predicate<BlockPos> clear,Predicate<BlockPos> air){
        int remaining=96;
        while(remaining-->0 && !wings.isEmpty()){
            Wing selected=null;
            for(int i=0;i<wings.size();i++){
                var w=wings.get(turn++%wings.size());
                if(!w.queue.isEmpty() && w.sites.size()<maxPerWing){selected=w;break;}
            }
            if(safe.size()>=4096)return finish();
            if(selected==null){
                // A short or sealed wing can yield its unused capacity, never its reserved cells.
                if(accepted.size()<target && maxPerWing<24 && wings.stream().anyMatch(w->!w.queue.isEmpty())){
                    maxPerWing=Math.min(24,maxPerWing+4);
                    continue;
                }
                return finish();
            }
            var candidate=selected.queue.remove();
            var p=residentSeeds && selected.roots.contains(candidate)?settle(candidate,air):candidate;
            if(safe.computeIfAbsent(p,clear::test)){
                if(selected.room!=null)selected.visited.add(p);
                if(accepted.stream().noneMatch(q->p.distSqr(q)<9)){
                    accepted.add(p);selected.sites.add(p);
                }
                if(selected.seen.size()<768)for(var d:DIRECTIONS){
                    var next=p.relative(d);
                    if(selected.roots.stream().anyMatch(q->q.distSqr(next)<=225))selected.offer(next);
                }
            }
            if(System.nanoTime()-started>=nanos)return false;
        }
        return wings.isEmpty();
    }
    // In tight rooms a centre-first pick can block four safe corners. Repack only already
    // inspected cells. No extra world reads and no transfer through a passage or a wall.
    private boolean finish(){
        for(var wing:wings){
            if(accepted.size()>=target)break;
            if(wing.room==null || wing.visited.size()<=wing.sites.size())continue;
            accepted.removeAll(wing.sites);
            var order=Comparator.comparingInt((BlockPos p)->p.getX()).thenComparingInt(BlockPos::getZ);
            for(var direction:List.of(order,order.reversed())){
                wing.visited.sort(direction);
                var packed=new ArrayList<BlockPos>();
                for(var p:wing.visited){
                    if(packed.size()>=maxPerWing)break;
                    if(packed.stream().noneMatch(q->q.distSqr(p)<9) && accepted.stream().noneMatch(q->q.distSqr(p)<9))
                        packed.add(p);
                }
                if(packed.size()>wing.sites.size()){
                    wing.sites.clear();
                    wing.sites.addAll(packed);
                }
            }
            accepted.addAll(wing.sites);
        }
        return true;
    }
    int probes(){return safe.size();}
    List<List<BlockPos>> surveyed(){return wings.stream().map(w->List.copyOf(w.sites)).toList();}
    List<LargeEncounterSites.Sector> sectors(){
        var result=new ArrayList<LargeEncounterSites.Sector>();
        // Round-robin across wings first. Heavy roles go to distinct clusters before ordinary guards.
        for(int k=0;k<maxPerWing;k+=4)for(var w:wings)if(w.sites.size()>k)
            result.add(new LargeEncounterSites.Sector(w.sites.subList(k,Math.min(k+4,w.sites.size()))));
        return List.copyOf(result);
    }
}
