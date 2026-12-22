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
    static Optional<Spot> find(RoofBook.Section section,int firstFacing,IntBinaryOperator height,Predicate<Spot> safe) {
        int[][] top=new int[16][16];
        int ox=section.x()*16,oz=section.z()*16;
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)top[x][z]=height.applyAsInt(ox+x,oz+z);
        // Feet must reach the top of the eighth storey. Never descend even
        // one block into an exposed lower level if the roof was destroyed.
        var candidates=new ArrayList<Spot>();
        for(int x=2;x<=13;x++)for(int z=2;z<=13;z++){
            int y=top[x][z];
            if(!section.atRoof(y))continue;
            boolean flat=true;
            for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)if(top[x+dx][z+dz]!=y)flat=false;
            if(!flat)continue;
            // The centre and one adjoining 3x3 safety check make a continuous lane.
            for(int d=0;d<4;d++) {
                int f=(firstFacing+d)&3;
                int ax=x+DX[f]*2,az=z+DZ[f]*2;
                if(top[ax][az]!=y||top[ax+DZ[f]][az+DX[f]]!=y||top[ax-DZ[f]][az-DX[f]]!=y)continue;
                candidates.add(new Spot(ox+x,y,oz+z,f));
            }
        }
        candidates.sort(ORDER);
        return candidates.stream().filter(safe).findFirst();
    }
    static boolean conflicts(int x,int z,int distance,int cx,int cz) {
        int minX=cx*16+2,minZ=cz*16+2;
        return NaturalEntryPlan.tooClose(x,z,Math.max(minX,Math.min(x,minX+11)),
                Math.max(minZ,Math.min(z,minZ+11)),distance);
    }
}
