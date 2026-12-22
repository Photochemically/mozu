package dev.expedition.bridge.city;

import java.util.Arrays;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;

/** One on-demand copy of LC's own 100-place millisecond ring. The public
 * average includes empty slots and truncates the result to whole ms. */
public final class CityTiming {
    private CityTiming(){}
    public record Sample(String status,int total,int window,double averageMillis,long p95Millis,long peakMillis) {}
    private static Sample missing(String reason){return new Sample(reason,0,0,0,0,0);}
    public static Sample window(Object stats) throws ReflectiveOperationException {
        var times=stats.getClass().getDeclaredField("times");
        var count=stats.getClass().getDeclaredField("totalCnt");
        if(!times.trySetAccessible()||!count.trySetAccessible())return missing("INACCESSIBLE");
        int total;long[] ordered;
        synchronized(stats) {
            total=count.getInt(stats);
            var ring=(long[])times.get(stats);
            if(total<=0||ring.length!=100)return missing(total==0?"EMPTY":"INCOMPATIBLE");
            ordered=Arrays.copyOf(ring,Math.min(total,ring.length));
        }
        Arrays.sort(ordered);
        if(ordered[0]<0)return missing("CLOCK_CHANGED");
        return new Sample("OK",total,ordered.length,Arrays.stream(ordered).average().orElseThrow(),
                ordered[(ordered.length*95-1)/100],ordered[ordered.length-1]);
    }
    public static Sample inspect(Object api,ServerLevel level) {
        if(api==null||!level.getServer().isSameThread())return missing("UNAVAILABLE");
        try {
            var info=Class.forName("mcjty.lostcities.api.ILostCities").getMethod("getLostInfo",Level.class).invoke(api,level);
            if(info==null)return missing("NO_PROFILE");
            var source=info.getClass().getMethod("dimensionInfo").invoke(info);
            var type=Class.forName("mcjty.lostcities.worldgen.IDimensionInfo");
            if(!level.dimension().equals(type.getMethod("getType").invoke(source))
                    ||level.getSeed()!=(long)type.getMethod("getSeed").invoke(source)
                    ||!(type.getMethod("getWorld").invoke(source) instanceof WorldGenLevel world)||world.getLevel()!=level)
                return missing("WRONG_WORLD");
            var feature=type.getMethod("getFeature").invoke(source);
            return window(feature.getClass().getMethod("getStatistics").invoke(feature));
        } catch(ReflectiveOperationException|RuntimeException|LinkageError e){return missing("INCOMPATIBLE");}
    }
}
