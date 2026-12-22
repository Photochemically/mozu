package dev.expedition.bridge.city;

import java.util.HashMap;
import java.util.function.Predicate;
import static dev.expedition.bridge.city.CityPressure.Point;

/** One admission only. A planned six-block stratum alone proves nothing about a renovated floor. */
final class CityFloors {
    static final int MAX_READS=256;
    private final Predicate<Point> solid;
    private HashMap<Point,Boolean> samples;
    CityFloors(Predicate<Point> solid){this.solid=solid;}
    int reads(){return samples==null?0:samples.size();}
    private boolean full(int x,int y,int z){
        if(samples==null)samples=new HashMap<>();
        var key=new Point(x,y,z);
        var hit=samples.get(key);
        if(hit!=null)return hit;
        if(samples.size()>=MAX_READS)return false;
        boolean value=solid.test(key);
        samples.put(key,value);
        return value;
    }
    boolean divided(Point a,Point b){
        if(!a.local(b)||Math.abs(a.y()-b.y())<3)return false;
        var low=a.y()<b.y()?a:b;
        var high=low==a?b:a;
        // Need two free levels for the lower mob and an uninterrupted full
        // deck between the two columns. Gaps or unavailable chunks keep pressure.
        for(int y=low.y()+2;y<high.y();y++)if(continuous(low,high,y))return true;
        return false;
    }
    private boolean continuous(Point a,Point b,int y){
        int dx=b.x()-a.x(),dz=b.z()-a.z(),sx=Integer.signum(dx),sz=Integer.signum(dz);
        int nx=Math.abs(dx),nz=Math.abs(dz),x=a.x(),z=a.z(),i=0,j=0;
        if(!full(x,y,z))return false;
        // Supercover traversal includes both cells at a diagonal corner.
        while(i<nx||j<nz){
            int cmp=(1+2*i)*nz-(1+2*j)*nx;
            if(cmp==0&&(!full(x+sx,y,z)||!full(x,y,z+sz)))return false;
            if(cmp<=0){x+=sx;i++;}
            if(cmp>=0){z+=sz;j++;}
            if(!full(x,y,z))return false;
        }
        return true;
    }
}
