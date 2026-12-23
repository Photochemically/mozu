package dev.expedition.bridge.content.wda;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Bounded flood on the same level as a reviewed anchor. Never search through a solid wall. */
final class FieldPositions {
    private static final Direction[] DIRECTIONS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final class Wing {
        final List<BlockPos> roots;
        final Queue<BlockPos> queue=new ArrayDeque<>();
        final Set<BlockPos> seen=new HashSet<>();
        final List<BlockPos> sites=new ArrayList<>();
        Wing(List<BlockPos> positions){
            roots=positions;
            for(var p:positions)offer(p);
        }
        void offer(BlockPos p){
            if(seen.add(p))queue.add(p);
        }
    }
    private final List<Wing> wings=new ArrayList<>();
    private final List<BlockPos> accepted=new ArrayList<>();
    private final int maxPerWing;
    private final Map<BlockPos,Boolean> safe=new HashMap<>();
    private int turn;
    FieldPositions(List<LargeEncounterSites.Sector> groups,List<BlockPos> residents,int count){
        for(var group:groups)wings.add(new Wing(group.feet()));
        if(groups.isEmpty())for(var p:residents.stream().distinct().sorted().limit(32).toList()){
            // The original villager itself may have stood on a path block with fractional footing.
            var origins=new ArrayList<BlockPos>();origins.add(p);
            for(var d:DIRECTIONS)origins.add(p.relative(d));
            wings.add(new Wing(origins));
        }
        maxPerWing=wings.isEmpty()?0:Math.min(24,Math.max(4,(count+wings.size()-1)/wings.size()+4));
    }
    boolean step(long started,long nanos,Predicate<BlockPos> clear){
        int remaining=96;
        while(remaining-->0 && !wings.isEmpty()){
            Wing selected=null;
            for(int i=0;i<wings.size();i++){
                var w=wings.get(turn++%wings.size());
                if(!w.queue.isEmpty() && w.sites.size()<maxPerWing){selected=w;break;}
            }
            if(selected==null||safe.size()>=4096)return true;
            var p=selected.queue.remove();
            if(safe.computeIfAbsent(p,clear::test)){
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
    List<LargeEncounterSites.Sector> sectors(){
        var result=new ArrayList<LargeEncounterSites.Sector>();
        // Round-robin across wings first. Heavy roles go to distinct clusters before ordinary guards.
        for(int k=0;k<maxPerWing;k+=4)for(var w:wings)if(w.sites.size()>k)
            result.add(new LargeEncounterSites.Sector(w.sites.subList(k,Math.min(k+4,w.sites.size()))));
        return List.copyOf(result);
    }
}
