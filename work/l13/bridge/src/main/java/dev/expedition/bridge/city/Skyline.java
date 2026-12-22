package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.domain.DimensionDoorProfile;
import dev.expedition.bridge.domain.SourceDimensions;
import java.util.UUID;

/** Versioned, immutable world layout. Never advance Lost Cities' shared random stream. */
public final class Skyline {
    private Skyline() {}
    public static final String NAME="mozu_survival";
    static final double CHANCE=0.006;
    static final int MIN_RADIUS=80,MAX_RADIUS=112,MIN_ROLL=3,MAX_ROLL=8;
    public static final int HIGH_RISE=6;
    public static final int MAX_FLOORS=8;
    // A local cap (e.g. six-storey shops) never lowers the roof reward tier.
    public static boolean rooftop(int floors,int ruin) {
        return floors==MAX_FLOORS&&ruin==-1;
    }
    public static boolean ordinarySite(CityPlan.Sample sample) {
        // Surface height alone cannot tell a rooftop from an open street.
        return sample.column()!=null&&sample.column().footprint()==null;
    }
    private static long mix(long v) {
        v=(v^(v>>>30))*0xbf58476d1ce4e5b9L;
        v=(v^(v>>>27))*0x94d049bb133111ebL;
        return v^(v>>>31);
    }
    private static long key(long seed,int x,int z) {
        return mix(seed^0x4c3132524f4f46L^mix(((long)x<<32)^(z&0xffffffffL)));
    }
    // A local maximum in a 7x7 neighbourhood may roll a high-rise. The hash
    // is bijective for distinct packed columns. No neighbouring chunk is read.
    public static boolean eligible(long seed,int x,int z) {
        long rank=key(seed,x,z);
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)
            if(Long.compareUnsigned(key(seed,x+dx,z+dz),rank)>0)return false;
        return true;
    }
    public static int limit(long seed,int x,int z,int original) {
        return original<HIGH_RISE || eligible(seed,x,z)?Math.min(original,MAX_FLOORS):HIGH_RISE-1;
    }
    public static UUID id(long seed,int x,int z) {
        long k=key(seed,x,z);
        return new UUID(mix(k^0x524f4f4631L),mix(k^0x524f4f4632L));
    }
    public static NaturalEntryPlan.Candidate candidate(long seed,int rootX,int rootZ,int x,int z) {
        return candidate(seed,rootX,rootZ,x,z,(int)(mix(key(seed,rootX,rootZ)^0x46414345L)&3));
    }
    public static NaturalEntryPlan.Candidate candidate(long seed,int rootX,int rootZ,int x,int z,int facing) {
        long k=key(seed,rootX,rootZ);
        var type=switch((int)Long.remainderUnsigned(mix(k^0x54595045L),3)){
            case 0->NaturalEntryPlan.Type.CRIMSON;
            case 1->NaturalEntryPlan.Type.GOLD;
            default->NaturalEntryPlan.Type.UNSTABLE;
        };
        return new NaturalEntryPlan.Candidate(rootX,rootZ,0,x,z,k,mix(k^0x504f434b4554L),type,
                facing,id(seed,rootX,rootZ),SourceDimensions.OVERWORLD,
                DimensionDoorProfile.Door.valueOf(type.name()));
    }
}
