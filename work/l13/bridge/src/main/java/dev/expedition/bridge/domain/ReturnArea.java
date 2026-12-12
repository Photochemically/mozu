package dev.expedition.bridge.domain;

import java.util.Random;
import java.util.Optional;
import java.util.function.BiFunction;

/** Inclusive bounds. The normal return area spans three chunks on each axis. */
public record ReturnArea(int minX,int minZ,int maxX,int maxZ) {
    public static ReturnArea around(PortalRecord.Site entrance) {
        int x=Math.multiplyExact(Math.floorDiv(entrance.x(),16),16);
        int z=Math.multiplyExact(Math.floorDiv(entrance.z(),16),16);
        return new ReturnArea(Math.subtractExact(x,16),Math.subtractExact(z,16),Math.addExact(x,31),Math.addExact(z,31));
    }
    public ReturnArea expanded() {
        return new ReturnArea(minX-16,minZ-16,maxX+16,maxZ+16);
    }

    /** Same shuffle as legacy 48x48 searches. The fallback only checks the new outer ring. */
    public <T> Optional<T> search(long seed,ReturnArea skip,BiFunction<Integer,Integer,Optional<T>> test) {
        int width=maxX-minX+1;
        int[] columns=new int[Math.multiplyExact(width,maxZ-minZ+1)];
        for(int i=0;i<columns.length;i++)columns[i]=i;
        var random=new Random(seed);
        for(int i=columns.length-1;i>0;i--) {
            int j=random.nextInt(i+1),v=columns[i];columns[i]=columns[j];columns[j]=v;
        }
        for(int column:columns) {
            int x=minX+column%width,z=minZ+column/width;
            if(skip!=null && skip.contains(x,z))continue;
            var found=test.apply(x,z);
            if(found.isPresent())return found;
        }
        return Optional.empty();
    }

    public boolean contains(int x,int z){return x>=minX && x<=maxX && z>=minZ && z<=maxZ;}
}
