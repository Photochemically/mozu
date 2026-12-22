package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.NaturalEntryPlan;
import java.util.*;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;

/** Only the exposed top of this particular generated segment. Feet heights
 * come from the already loaded chunk, never from a downward world scan. */
final class RoofSite {
    record Spot(int x,int y,int z,int facing) {
        int centreDistance() {
            int dx=2*(x&15)-15,dz=2*(z&15)-15;
            return dx*dx+dz*dz;
        }
    }
    private static final int[] DX={0,1,0,-1},DZ={-1,0,1,0};
    static final Comparator<Spot> ORDER=Comparator.comparingInt(Spot::y).reversed()
            .thenComparingInt(Spot::centreDistance).thenComparingInt(Spot::x).thenComparingInt(Spot::z);
    private static final Spot[] CENTRES;
    static {
        var order=new ArrayList<Spot>(144);
        for(int x=2;x<=13;x++)for(int z=2;z<=13;z++)order.add(new Spot(x,0,z,0));
        order.sort(ORDER);
        CENTRES=order.toArray(Spot[]::new);
    }
    enum Result {
        READY("候选位置可用"),NO_LANE("八层屋顶没有完整的平坦通道"),SPACING("与已有入口过近"),
        UNSAFE("屋顶支撑、净空或设备检查未通过"),OCCUPIED("有实体占用门位");
        final String message;
        Result(String message){this.message=message;}
    }
    record Survey(Spot site,Result result,int spacingChecks,int safetyChecks,int occupancyChecks){}
    @FunctionalInterface interface Test {boolean valid(int x,int y,int z);}
    /** One height per column and one evaluation per predicate per column.
     * These memo tables never outlive the synchronous search. */
    private static final class Memo {
        final byte[] values=new byte[256];final Test check;int count;
        Memo(Test check){this.check=check;}
        boolean ok(int x,int y,int z) {
            int key=((z&15)<<4)|(x&15);
            if(values[key]==0){
                count++;
                values[key]=(byte)(check.valid(x,y,z)?1:-1);
            }
            return values[key]>0;
        }
    }
    static Survey survey(RoofBook.Section section,int facing,IntBinaryOperator height,Test spaced,Test safe,Test empty) {
        var distance=new Memo(spaced);var patch=new Memo(safe);var entity=new Memo(empty);
        var found=find(section,facing,height,p->distance.ok(p.x,p.y,p.z)&&patch.ok(p.x,p.y,p.z)
                &&patch.ok(p.x+DX[p.facing],p.y,p.z+DZ[p.facing])&&entity.ok(p.x,p.y,p.z));
        var result=found.isPresent()?Result.READY:entity.count>0?Result.OCCUPIED:
                patch.count>0?Result.UNSAFE:distance.count>0?Result.SPACING:Result.NO_LANE;
        return new Survey(found.orElse(null),result,distance.count,patch.count,entity.count);
    }
    static Optional<Spot> find(RoofBook.Section section,int firstFacing,IntBinaryOperator height,Predicate<Spot> safe) {
        int[][] top=new int[16][16];
        int ox=section.x()*16,oz=section.z()*16;
        int elevations=0;
        for(int x=0;x<16;x++)for(int z=0;z<16;z++){
            int y=top[x][z]=height.applyAsInt(ox+x,oz+z);
            if(section.atRoof(y))elevations|=1<<(y-section.roof());
        }
        // Feet must reach the top of the eighth storey. Never descend even
        // one block into an exposed lower level if the roof was destroyed.
        while(elevations!=0) {
            int h=Integer.highestOneBit(elevations);
            elevations^=h;
            var site=atHeight(ox,oz,section.roof()+Integer.numberOfTrailingZeros(h),firstFacing,top,safe);
            if(site!=null)return Optional.of(site);
        }
        return Optional.empty();
    }
    private static Spot atHeight(int ox,int oz,int y,int firstFacing,int[][] top,Predicate<Spot> safe) {
        for(var centre:CENTRES){
            int x=centre.x,z=centre.z;
            if(top[x][z]!=y)continue;
            boolean flat=true;
            for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)if(top[x+dx][z+dz]!=y)flat=false;
            if(!flat)continue;
            // The centre and one adjoining 3x3 safety check make a continuous lane.
            for(int d=0;d<4;d++) {
                int f=(firstFacing+d)&3;
                int ax=x+DX[f]*2,az=z+DZ[f]*2;
                if(top[ax][az]!=y||top[ax+DZ[f]][az+DX[f]]!=y||top[ax-DZ[f]][az-DX[f]]!=y)continue;
                var spot=new Spot(ox+x,y,oz+z,f);
                if(safe.test(spot))return spot;
            }
        }
        return null;
    }
    static boolean conflicts(int x,int z,int distance,int cx,int cz) {
        int minX=cx*16+2,minZ=cz*16+2;
        return NaturalEntryPlan.tooClose(x,z,Math.max(minX,Math.min(x,minX+11)),
                Math.max(minZ,Math.min(z,minZ+11)),distance);
    }
}
