package dev.expedition.bridge.domain;

import java.util.*;

/** Derived only from the immutable site of every portal, including closed and
 * failed ones. Rebuilt by the normal add path when loading a save. */
public final class EntranceIndex {
    private final Map<String,Map<Long,List<PortalRecord.Site>>> sites=new HashMap<>();
    private static long cell(int x,int z){return ((long)x<<32)|Integer.toUnsignedLong(z);}
    public void add(PortalRecord.Site site) {
        sites.computeIfAbsent(site.dimension(),d->new HashMap<>())
                .computeIfAbsent(cell(site.x()>>6,site.z()>>6),k->new ArrayList<>()).add(site);
    }
    public boolean nearby(String dimension,int x,int z,int distance) {
        var cells=sites.get(dimension);
        if(cells==null)return false;
        if(distance<1||distance>256)throw new IllegalArgumentException("Bad entrance radius");
        for(int cx=(int)(((long)x-distance)>>6);cx<=((long)x+distance)>>6;cx++)
            for(int cz=(int)(((long)z-distance)>>6);cz<=((long)z+distance)>>6;cz++) {
                var bucket=cells.get(cell(cx,cz));
                if(bucket!=null)for(var site:bucket)
                    if(NaturalEntryPlan.tooClose(x,z,site.x(),site.z(),distance))return true;
            }
        return false;
    }
}
