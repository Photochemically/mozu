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
        var sweep=trace(eye,look,world,OFFSETS,.024,RANGE,1);
        return new Scan(sweep.hits.isEmpty()?null:sweep.hits.get(0),sweep.incomplete,sweep.rays);
    }

    // Spiral outward in three square rings. Stay within the same view and bound even a total miss.
    private static int[][] rings(){
        int[][] result=new int[49][2];
        int next=1;
        for(int r=1;r<=3;r++)for(int i=-r;i<r;i++){
            result[next++]=new int[]{i,r};
            result[next++]=new int[]{r,-i};
            result[next++]=new int[]{-i,-r};
            result[next++]=new int[]{-r,i};
        }
        return result;
    }
    private static final int[][] WIDE=rings();
    record Sweep(List<Hit> hits,boolean incomplete,int rays){
        boolean spend(boolean creative){return !creative && !hits.isEmpty();}
    }
    static int range(boolean kit){return kit?RANGE:18;}
    static int limit(boolean kit){return kit?5:3;}
    static Sweep sweep(Vec3 eye,Vec3 look,Lookup world,boolean kit){
        return sweep(eye,look,world,kit,false);
    }
    static int limit(boolean kit,boolean trained){return limit(kit)+(trained?1:0);}
    static Sweep sweep(Vec3 eye,Vec3 look,Lookup world,boolean kit,boolean trained){
        return trace(eye,look,world,WIDE,.055,range(kit),limit(kit,trained));
    }
    private static Sweep trace(Vec3 eye,Vec3 look,Lookup world,int[][] offsets,double step,int range,int limit){
        if(!finite(eye)||!finite(look)||look.lengthSqr()<1e-8)return new Sweep(List.of(),true,0);
        var forward=look.normalize();
        var right=forward.cross(Math.abs(forward.y)>.99?new Vec3(0,0,1):new Vec3(0,1,0)).normalize();
        var up=right.cross(forward);
        var hits=new LinkedHashMap<BlockPos,Hit>();
        boolean incomplete=false;
        int rays=0;
        for(var off:offsets){
            var ray=forward.add(right.scale(off[0]*step)).add(up.scale(off[1]*step)).normalize();
            rays++;
            Hit contact=BlockGetter.traverseBlocks(eye,eye.add(ray.scale(range)),world,(lookup,cell)->{
                var surface=lookup.get(cell);
                if(surface.stop==Stop.CLEAR)return null;
                if(surface.stop==Stop.UNKNOWN)return UNKNOWN;
                if(surface.mode==null)return BLOCKED;
                var pos=cell.immutable();
                double distance=eye.distanceTo(Vec3.atCenterOf(pos));
                return distance<=range?new Hit(pos,surface.mode,surface.id,ray,distance):BLOCKED;
            },lookup->BLOCKED);
            if(contact==UNKNOWN)incomplete=true;
            else if(contact!=BLOCKED){
                hits.putIfAbsent(contact.pos,contact);
                if(hits.size()==limit)break;
            }
        }
        return new Sweep(List.copyOf(hits.values()),incomplete,rays);
    }
    private static final Hit UNKNOWN=new Hit(BlockPos.ZERO,null,"",Vec3.ZERO,0);
    private static final Hit BLOCKED=new Hit(BlockPos.ZERO,null,"",Vec3.ZERO,0);
    private static boolean finite(Vec3 v){return Double.isFinite(v.x)&&Double.isFinite(v.y)&&Double.isFinite(v.z);}

    // One compact reading for each secondary contact, even at minimum particle settings.
    static String bearing(Vec3 eye,Vec3 look,float yaw,Hit hit){
        var offset=Vec3.atCenterOf(hit.pos).subtract(eye);
        var front=look.normalize();
        double angle=Math.toRadians(yaw);
        var right=new Vec3(-Math.cos(angle),0,-Math.sin(angle));
        double h=right.dot(offset),v=right.cross(front).dot(offset);
        if(Math.max(Math.abs(h),Math.abs(v))<.5)return "中";
        return Math.abs(h)>Math.abs(v)?(h>0?"右":"左"):(v>0?"上":"下");
    }

    // Put the cue on the viewing ray in front of the block, even when its centre is hidden.
    static Vec3 cue(Vec3 eye,Hit hit){
        return eye.add(hit.direction.scale(Math.max(.25,hit.distance-1)));
    }
}
