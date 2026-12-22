package dev.expedition.bridge.city;

import java.util.*;
import static dev.expedition.bridge.city.CityPressure.Point;
import static dev.expedition.bridge.city.CityPlan.Zone;

/** Observations, never inputs to admission. Each hook has its own origin:
 * one group search may make several draws, cross a boundary, or never draw. */
public final class CityNight {
    public enum Step { SEARCH, DRAW, EMPTY_DRAW, TYPE_PASS, TYPE_FAIL, MOB_PASS, MOB_FAIL }
    enum Range { NO_PLAYER, CLOSE, IN_RANGE, FAR }
    static boolean night(long dayTime) {
        long t=Math.floorMod(dayTime,24000);
        return t>=13000 && t<23000;
    }
    static Range range(double nearestSq) {
        if(nearestSq==Double.POSITIVE_INFINITY)return Range.NO_PLAYER;
        if(!Double.isFinite(nearestSq)||nearestSq<0)throw new IllegalArgumentException("Invalid player distance");
        return nearestSq<=24*24?Range.CLOSE:nearestSq<=128*128?Range.IN_RANGE:Range.FAR;
    }
    record Frame(long tick,int clock,Range nearest,boolean ticking,boolean spawning,boolean peaceful,int blockLight) {}
    record Key(Step step,Zone zone,boolean night) {}
    record Row(Key key,int count,long firstTick,Point firstPoint,int firstBlockLight) {}
    record Summary(List<Frame> frames,List<Row> phases) {}
    private final List<Frame> frames=new ArrayList<>();
    private static final class Counter {
        final long tick;
        final Point point;
        final int light;
        int count;
        Counter(long tick,Point point,int light){this.tick=tick;this.point=point;this.light=light;}
        Row snapshot(Key key){return new Row(key,count,tick,point,light);}
    }
    private final Map<Key,Counter> counts=new LinkedHashMap<>();
    boolean due(long tick,long start){
        return tick>=start && tick-start<CityTrace.DURATION && (tick-start)%20==0
                && (frames.isEmpty()||tick>frames.get(frames.size()-1).tick());
    }
    void record(Frame frame,long start){
        if(!due(frame.tick(),start))throw new IllegalArgumentException("Duplicate or inactive city clock");
        frames.add(frame);
    }
    // No references to a game object, mutable coordinate or player identity.
    void phase(Step step,Zone zone,long dayTime,long tick,Point point,java.util.function.IntSupplier blockLight){
        var key=new Key(step,zone,night(dayTime));
        var counter=counts.get(key);
        if(counter==null){
            counter=new Counter(tick,point,blockLight.getAsInt());
            counts.put(key,counter);
        }
        counter.count++;
    }
    Summary snapshot(){
        return new Summary(List.copyOf(frames),counts.entrySet().stream()
                .map(e->e.getValue().snapshot(e.getKey())).toList());
    }
}
