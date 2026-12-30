package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import static dev.expedition.exchange.FieldKits.Mode;

/** Bounded first-surface sampling. Neither passable nor transparent means a container can be read. */
final class FieldLens {
    static final int RANGE=32;
    static final int DELAY=12;
    enum Stop { CLEAR, WALL, UNKNOWN }
    record Surface(Stop stop,Mode mode,String id) {
        static final Surface AIR=new Surface(Stop.CLEAR,null,"");
        static final Surface WALL=new Surface(Stop.WALL,null,"");
        static final Surface UNKNOWN=new Surface(Stop.UNKNOWN,null,"");
        static Surface block(Set<Mode> modes,String id,boolean ore,boolean wet){
            for(var m:modes)if(m.sees(id,ore,wet))return new Surface(Stop.WALL,m,id);
            return WALL;
        }
    }
    @FunctionalInterface interface Lookup { Surface get(BlockPos pos); }
    record Hit(BlockPos pos,Mode mode,String id,Vec3 direction,double distance){}
    record Scan(Hit hit,boolean incomplete,int rays){}
    // Centre first, then two narrow rings. The first visible contact wins, even when irrelevant.
    private static final int[][] OFFSETS={{0,0},{0,1},{1,0},{0,-1},{-1,0},
        {1,1},{1,-1},{-1,1},{-1,-1},{0,2},{2,0},{0,-2},{-2,0}};
    static Scan scan(Vec3 eye,Vec3 look,Lookup world){
        if(!finite(eye)||!finite(look)||look.lengthSqr()<1e-8)return new Scan(null,true,0);
        var forward=look.normalize();
        var right=forward.cross(Math.abs(forward.y)>.99?new Vec3(0,0,1):new Vec3(0,1,0)).normalize();
        var up=right.cross(forward);
        boolean incomplete=false;
        int rays=0;
        for(var off:OFFSETS){
            var ray=forward.add(right.scale(off[0]*.024)).add(up.scale(off[1]*.024)).normalize();
            rays++;
            Hit contact=BlockGetter.traverseBlocks(eye,eye.add(ray.scale(RANGE)),world,(lookup,cell)->{
                var surface=lookup.get(cell);
                if(surface.stop==Stop.CLEAR)return null;
                if(surface.stop==Stop.UNKNOWN)return UNKNOWN;
                if(surface.mode==null)return BLOCKED;
                var pos=cell.immutable();
                double distance=eye.distanceTo(Vec3.atCenterOf(pos));
                return distance<=RANGE?new Hit(pos,surface.mode,surface.id,ray,distance):BLOCKED;
            },lookup->BLOCKED);
            if(contact==UNKNOWN)incomplete=true;
            else if(contact!=BLOCKED)return new Scan(contact,incomplete,rays);
        }
        return new Scan(null,incomplete,rays);
    }
    private static final Hit UNKNOWN=new Hit(BlockPos.ZERO,null,"",Vec3.ZERO,0);
    private static final Hit BLOCKED=new Hit(BlockPos.ZERO,null,"",Vec3.ZERO,0);
    private static boolean finite(Vec3 v){return Double.isFinite(v.x)&&Double.isFinite(v.y)&&Double.isFinite(v.z);}

    // Put the cue on the viewing ray in front of the block, even when its centre is hidden.
    static Vec3 cue(Vec3 eye,Hit hit){
        return eye.add(hit.direction.scale(Math.max(.25,hit.distance-1)));
    }
}
