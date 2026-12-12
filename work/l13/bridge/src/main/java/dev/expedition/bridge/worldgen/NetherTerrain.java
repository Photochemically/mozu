package dev.expedition.bridge.worldgen;

import net.minecraft.server.level.ServerLevel;
import java.util.OptionalInt;
import java.util.function.IntPredicate;

/** In a ceiling dimension the surface heightmap can point above the bedrock roof.
 * Use logical height as an exclusive limit, and prefer the entrance's own cave layer. */
public final class NetherTerrain {
    private NetherTerrain() {}

    public static int ceiling(ServerLevel level) {
        return Math.min(level.getMaxBuildHeight(),level.getMinBuildHeight()+level.dimensionType().logicalHeight());
    }

    public static OptionalInt floor(int minY,int ceiling,int preferredY,int headroom,IntPredicate usableFeet) {
        int lo=minY+1,hi=ceiling-headroom;
        if(hi<lo)return OptionalInt.empty();
        int start=Math.max(lo,Math.min(hi,preferredY));
        for(int offset=0;start-offset>=lo || start+offset<=hi;offset++) {
            if(start-offset>=lo && usableFeet.test(start-offset))return OptionalInt.of(start-offset);
            if(offset!=0 && start+offset<=hi && usableFeet.test(start+offset))return OptionalInt.of(start+offset);
        }
        return OptionalInt.empty();
    }
}
