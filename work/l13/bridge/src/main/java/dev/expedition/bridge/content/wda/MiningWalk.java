package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.core.BlockPos;
import java.util.*;

/** Follow the actual continuous walk along the track bed. A junction can be walked in either direction
 * even when a cart can take only one branch. No shortcut through adjacent rooms or the water below. */
final class MiningWalk {
    private static final int[][] DIR={{0,-1},{1,0},{0,1},{-1,0}};
    private final MiningLayout layout;
    private final Set<BlockPos> rails=new HashSet<>();
    private final Map<BlockPos,Integer> steps=new HashMap<>();
    private final ArrayDeque<BlockPos> pending=new ArrayDeque<>();
    private final InteriorSiteSearch.Probe probe;
    private final Map<BlockPos,List<MiningLayout.Pad>> pads=new HashMap<>();
    private final Set<MiningLayout.Pad> clearPads=new HashSet<>();
    private int minimum=Integer.MAX_VALUE,maximum=Integer.MIN_VALUE;
    record Result(List<BlockPos> gates,BlockPos cart,List<Integer> distances,int toCart,int low,int high){}
    MiningWalk(MiningLayout layout,InteriorSiteSearch.Probe probe){
        this.layout=layout;this.probe=probe;
        for(var f:layout.features)if(f.rail())rails.add(f.pos());
        for(var s:layout.stops)for(var pad:List.of(s.gate(),s.berth()))
            pads.computeIfAbsent(pad.track(),k->new ArrayList<>()).add(pad);
        var first=layout.stops.get(0).gate().track();
        if(rails.size()!=layout.receipt.rails()||!rails.contains(first))throw new IllegalStateException("Bad track survey");
        steps.put(first,2);pending.add(first);
    }
    static Cell cell(BlockPos p){return new Cell(p.getX(),p.getY(),p.getZ());}
    static boolean clear(InteriorSiteSearch.Probe probe,BlockPos p,boolean rail){
        return probe.at(cell(p.below()))==Type.SUPPORT&&probe.at(cell(p))==(rail?Type.PASSABLE:Type.AIR)
                &&probe.at(cell(p.above()))==Type.AIR&&probe.at(cell(p.above(2)))==Type.AIR;
    }
    boolean advance(){
        var p=pending.removeFirst();
        if(!clear(probe,p,true))throw new IllegalStateException("Obstructed mine track at "+p);
        // Check side platforms as the paced flood reaches each stop, never all chambers in a final tick.
        var nearby=pads.get(p);
        if(nearby!=null)for(var pad:nearby)if(approach(probe,pad)){
            if(layout.stops.stream().noneMatch(s->s.gate().equals(pad))
                    ||InteriorSiteSearch.clearPlatform(cell(pad.pos()),probe))clearPads.add(pad);
        }
        minimum=Math.min(minimum,p.getY());maximum=Math.max(maximum,p.getY());
        for(var d:DIR)for(int y=-1;y<=1;y++){
            var next=p.offset(d[0],y,d[1]);
            if(rails.contains(next)&&steps.putIfAbsent(next,steps.get(p)+1)==null)pending.addLast(next);
        }
        return pending.isEmpty();
    }
    private int distance(MiningLayout.Pad pad){return steps.get(pad.track())+2;}
    static boolean approach(InteriorSiteSearch.Probe probe,MiningLayout.Pad pad){
        return clear(probe,pad.pos(),false)&&clear(probe,pad.pos().relative(pad.towards()),false);
    }
    private int separation(BlockPos p,List<BlockPos> chosen){
        return chosen.stream().mapToInt(p::distManhattan).min().orElseThrow();
    }
    Result finish(){
        if(!pending.isEmpty()||steps.size()!=rails.size())throw new IllegalStateException("Disconnected mine passage");
        var chosen=new ArrayList<BlockPos>();
        var distances=new ArrayList<Integer>();
        for(int i=0;i<3;i++){
            MiningLayout.Pad best=null;
            int score=-1;
            for(var stop:layout.stops){
                var pad=stop.gate();var pos=pad.pos();
                if(!clearPads.contains(pad)){
                    if(i==0)throw new IllegalStateException("Unsafe starting mine platform");
                    continue;
                }
                if(i==0){best=pad;break;}
                int space=separation(pos,chosen);
                if(space<8)continue;
                int value=(chosen.stream().noneMatch(p->p.getY()==pos.getY())?100000:0)+space*4+distance(pad);
                if(value>score){best=pad;score=value;}
            }
            if(best==null)throw new IllegalStateException("Not enough dry mine exits");
            chosen.add(best.pos());distances.add(i==0?0:distance(best));
        }
        var berth=layout.stops.stream().map(MiningLayout.Stop::berth)
                .filter(p->separation(p.pos(),chosen)>=6&&clearPads.contains(p))
                .max(Comparator.comparingInt(this::distance)).orElseThrow(()->new IllegalStateException("No dry mine siding"));
        return new Result(List.copyOf(chosen),berth.pos(),List.copyOf(distances),distance(berth),minimum,maximum);
    }
}
