package dev.expedition.bridge.domain;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import java.util.*;
import java.util.function.Predicate;

/** One deck per bounded flood. Do not jump across holes, through machines or down a one-way drop. */
public final class FoundryWalk {
    private static final int[][] DIRECTIONS={{1,0},{0,1},{-1,0},{0,-1}};
    private static final int MAX_CELLS=16384, RANGE=80;
    private record Step(Cell at,int length){}
    private final BlockBounds building,start;
    private final InteriorSiteSearch.Probe probe;
    private final Predicate<Cell> hazard;
    private final List<Cell> previous;
    private final Set<Cell> seen=new HashSet<>();
    private final ArrayDeque<Step> queue=new ArrayDeque<>();
    private final Cell origin;
    private Cell best;
    private int distance;
    private final Map<Cell,Cell> parent=new HashMap<>();
    private final Map<Cell,Type> cache=new HashMap<>();
    public FoundryWalk(BlockBounds building,BlockBounds start,Cell origin,InteriorSiteSearch.Probe probe,
                       Predicate<Cell> hazard,List<Cell> previous){
        this.building=building;this.start=start;this.origin=origin;this.probe=probe;
        this.hazard=hazard;this.previous=List.copyOf(previous);
        if(!stand(origin))throw new IllegalStateException("Blocked foundry landing");
        seen.add(origin);queue.add(new Step(origin,0));
    }
    private Type at(Cell p){
        return building.contains(p.x(),p.y(),p.z())?cache.computeIfAbsent(p,probe::at):Type.BLOCKED;
    }
    private boolean stand(Cell p){
        return at(p.move(0,-1,0))==Type.SUPPORT&&at(p)==Type.AIR&&at(p.move(0,1,0))==Type.AIR;
    }
    public static boolean safe(Cell p,InteriorSiteSearch.Probe probe,Predicate<Cell> hazard){
        if(!InteriorSiteSearch.clearPlatform(p,probe))return false;
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)for(int y=-1;y<=3;y++)
            if(hazard.test(p.move(x,y,z)))return false;
        return true;
    }
    public boolean step(){
        if(queue.isEmpty())return true;
        var node=queue.removeFirst();
        var p=node.at;
        int span=Math.abs(p.x()-origin.x())+Math.abs(p.z()-origin.z());
        if(span>distance&&span>=12&&!start.contains(p.x(),p.y(),p.z())
                &&previous.stream().allMatch(q->InteriorSiteSearch.separated(p,q))&&safe(p,this::at,hazard)){
            best=p;distance=span;
            if(span>=48)queue.clear();
        }
        if(distance<48&&node.length<RANGE)for(int[] d:DIRECTIONS)for(int dy:new int[]{0,1,-1}){
            var q=p.move(d[0],dy,d[1]);
            if(seen.size()>=MAX_CELLS||seen.contains(q)||!stand(q))continue;
            if(dy!=0&&at((dy>0?p:q).move(0,2,0))!=Type.AIR)continue;
            seen.add(q);parent.put(q,p);queue.add(new Step(q,node.length+1));
        }
        return queue.isEmpty();
    }
    public List<Cell> route(){
        var path=new ArrayList<Cell>();
        for(var p=result();p!=null;p=parent.get(p))path.add(p);
        Collections.reverse(path);
        return List.copyOf(path);
    }
    /** Fresh readings after fluid release. Never trust the search cache across construction phases. */
    public static boolean passable(Cell from,Cell to,InteriorSiteSearch.Probe live){
        if(live.at(to.move(0,-1,0))!=Type.SUPPORT||live.at(to)!=Type.AIR||live.at(to.move(0,1,0))!=Type.AIR)
            return false;
        if(from==null)return true;
        return Math.abs(from.x()-to.x())+Math.abs(from.z()-to.z())==1&&Math.abs(from.y()-to.y())<=1
                && (from.y()==to.y()||live.at((from.y()<to.y()?from:to).move(0,2,0))==Type.AIR);
    }
    public Cell result(){
        if(!queue.isEmpty()||best==null)throw new IllegalStateException("No reachable foundry branch exit from "+origin);
        return best;
    }
}
