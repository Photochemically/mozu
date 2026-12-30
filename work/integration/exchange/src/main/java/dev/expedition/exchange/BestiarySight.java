package dev.expedition.exchange;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One centre ray. All living bodies occlude, including players and species with no page. */
final class BestiarySight {
    static final int LIMIT=96;
    private BestiarySight(){}
    record Body<T>(AABB box,T value){}
    record Hit<T>(T value,double distance){}
    static int range(boolean equipped){return equipped?32:24;}
    private static boolean finite(Vec3 v){
        return Double.isFinite(v.x)&&Double.isFinite(v.y)&&Double.isFinite(v.z);
    }
    static <T> Hit<T> nearest(Vec3 eye,Vec3 look,boolean equipped,List<Body<T>> bodies,Predicate<BlockPos> open){
        if(!finite(eye) || !finite(look) || look.lengthSqr()<1e-8 || bodies.isEmpty() || bodies.size()>LIMIT)return null;
        var ray=look.normalize();
        var end=eye.add(ray.scale(range(equipped)+.001));
        T found=null;
        double distance=Double.POSITIVE_INFINITY;
        for(var body:bodies){
            if(body.box.contains(eye))return null;
            var point=body.box.clip(eye,end);
            if(point.isEmpty())continue;
            var d=point.get().distanceTo(eye);
            if(!Double.isFinite(d) || d<.001)return null;
            if(d>range(equipped))continue;
            if(d<distance-1e-6){
                found=body.value;
                distance=d;
            }else if(Math.abs(d-distance)<=1e-6)found=null;
        }
        if(found==null)return null;
        boolean clear=BlockGetter.traverseBlocks(eye,eye.add(ray.scale(distance+.0001)),open,
            (lookup,pos)->lookup.test(pos)?null:Boolean.FALSE,lookup->Boolean.TRUE);
        return clear?new Hit<>(found,distance):null;
    }
}
