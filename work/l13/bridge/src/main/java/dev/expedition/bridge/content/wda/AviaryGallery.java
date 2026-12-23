package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Coordinates in the complete, unrotated 144 x 96 x 144 assembly. A single four-way
 * landing joins the original ledges at each of four heights. Two extra landings are rests. */
final class AviaryGallery {
    enum Part { CLEAR, SUPPORT, FLOOR, EDGE, RAIL, WALL, LADDER, LIGHT }
    static final List<BlockPos> DOORS=List.of(p(71,9,75),p(69,36,74),p(74,56,74),p(70,93,73));
    static final List<Integer> LEVELS=List.of(9,26,36,56,70,82,93);
    static final AviaryGallery PLAN=new AviaryGallery();
    final Map<BlockPos,Part> cells;
    final Set<BlockPos> walk,landings;
    final int rise;
    private static BlockPos p(int x,int y,int z){return new BlockPos(x,y,z);}
    private static void four(Set<BlockPos> set,int x,int y,int z){
        for(int i=0;i<4;i++){
            set.add(p(x,y,z));
            int previous=x;x=143-z;z=previous;
        }
    }
    private static void deck(Set<BlockPos> floor,Set<BlockPos> ends,int y,int radius,int elbow,int x,int z){
        for(int u=72-radius;u<72+radius;u++)for(int v=72-radius;v<72+radius;v++)floor.add(p(u,y,v));
        if(x==0)return;
        for(int i=72;i<=elbow;i++)four(floor,i,y,72);
        for(int i=Math.min(72,z);i<=Math.max(72,z);i++)four(floor,elbow,y,i);
        for(int i=elbow;i<x;i++)four(floor,i,y,z);
        four(ends,x,y,z);
    }
    private AviaryGallery(){
        var floor=new LinkedHashSet<BlockPos>();var ends=new LinkedHashSet<BlockPos>();
        deck(floor,ends,26,3,0,0,0);
        deck(floor,ends,36,4,76,81,62);
        deck(floor,ends,56,4,81,87,89);
        deck(floor,ends,70,3,76,98,64);
        deck(floor,ends,82,3,0,0,0);
        deck(floor,ends,93,3,72,76,66);
        four(ends,75,93,65); // neighbouring roof planks also touch the upper arms
        landings=Set.copyOf(ends);
        var layout=new LinkedHashMap<BlockPos,Part>();
        for(var pos:floor){
            layout.put(pos.below(),Part.FLOOR);
            for(var d:Direction.Plane.HORIZONTAL){
                var outside=pos.relative(d);
                if(floor.contains(outside)||ends.contains(outside))continue;
                layout.put(outside.below(),Part.EDGE);
                layout.put(outside,Part.RAIL);
                layout.put(outside.above(),Part.RAIL);
            }
        }
        // Original court. The return door is offset from the bottom of the ladder.
        var path=new LinkedHashSet<>(floor);
        path.addAll(ends);
        for(int z=72;z<=75;z++)path.add(p(72,9,z));
        path.add(p(71,9,74));path.add(DOORS.get(0));
        for(var pos:path){
            layout.putIfAbsent(pos.below(),Part.SUPPORT);
            layout.putIfAbsent(pos,Part.CLEAR);
            layout.putIfAbsent(pos.above(),Part.CLEAR);
        }
        // Glazed sides and backing are installed before any rungs. A continuous climb remains
        // available in both directions, including through the floor of each intermediate stop.
        for(int y=9;y<=94;y++){
            var axis=p(72,y,71);
            for(var side:List.of(axis.east(),axis.west(),axis.north())){
                layout.put(side,side.equals(axis.north())&&y%10==0?Part.LIGHT:Part.WALL);
                path.remove(side);
            }
            boolean open=LEVELS.contains(y)||LEVELS.contains(y-1)||LEVELS.contains(y-2);
            layout.put(axis.south(),open?Part.CLEAR:LEVELS.contains(y+1)?Part.FLOOR:Part.RAIL);
            if(y<94)path.add(axis);
        }
        layout.put(p(72,95,71),Part.WALL);
        for(int y=9;y<=94;y++){
            var rung=p(72,y,71);
            layout.remove(rung);
            layout.put(rung,Part.LADDER);
        }
        cells=Collections.unmodifiableMap(layout);
        walk=Set.copyOf(path);rise=93-9;
        verify();
    }
    private void verify(){
        var seen=new HashSet<BlockPos>();
        var pending=new ArrayDeque<BlockPos>();
        pending.add(p(72,9,71));
        while(!pending.isEmpty()){
            var pos=pending.removeFirst();
            if(!seen.add(pos))continue;
            for(var d:Direction.values()){
                var next=pos.relative(d);
                if(d.getAxis().isVertical()&&(cells.get(pos)!=Part.LADDER||cells.get(next)!=Part.LADDER))continue;
                if(walk.contains(next)&&!DOORS.contains(next))pending.add(next);
            }
        }
        for(var pos:walk){
            if(DOORS.contains(pos)){
                if(Direction.Plane.HORIZONTAL.stream().noneMatch(d->seen.contains(pos.relative(d))))
                    throw new IllegalStateException("Disconnected aviary door "+pos);
            }else if(!seen.contains(pos))throw new IllegalStateException("Disconnected aviary arm "+pos);
            if(cells.get(pos)==Part.LADDER)continue;
            if(cells.get(pos)!=Part.CLEAR||cells.get(pos.above())!=Part.CLEAR||
                    !EnumSet.of(Part.SUPPORT,Part.FLOOR).contains(cells.get(pos.below())))
                throw new IllegalStateException("Blocked aviary landing "+pos);
            if(pos.getY()==9||landings.contains(pos))continue;
            for(var d:Direction.Plane.HORIZONTAL){
                var outside=pos.relative(d);
                if(!walk.contains(outside)&&!EnumSet.of(Part.RAIL,Part.WALL,Part.LIGHT).contains(cells.get(outside)))
                    throw new IllegalStateException("Unprotected gallery edge "+pos);
            }
        }
    }
}
