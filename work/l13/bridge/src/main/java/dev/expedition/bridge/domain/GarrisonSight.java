package dev.expedition.bridge.domain;

import java.util.*;
import java.util.function.BiFunction;

/** Server-thread only. Identifiers and coordinates, no world or entity references.
 * Never carry a successful sight check across ticks. */
public final class GarrisonSight {
    public static final int LOCAL=4, GLOBAL=32, RETRY=15;
    private static final int MAX_LANES=128, MAX_PAIRS=512, FRESH=5;
    public record Pair(UUID unit,UUID player){}
    public record Eyes(double x,double y,double z,double px,double py,double pz){}
    public enum Result { INVALID, UNLOADED, BLOCKED, VISIBLE }
    public record Evaluation(Result result,Eyes eyes){
        public Evaluation { if(result==Result.BLOCKED)Objects.requireNonNull(eyes); }
    }
    public record Stats(long queued,long repeated,long cached,long overflow,int outstanding,
                        long invalid,long unloaded,long blocked,long visible,int peak){}
    private record Miss(long tick,Eyes eyes){}
    private static final class Lane {
        // Only one successful sight check is needed, regardless of player count.
        final Map<UUID,Set<Pair>> byUnit=new HashMap<>();
        final LinkedHashMap<Pair,Long> work=new LinkedHashMap<>();
        final LinkedHashMap<Pair,Miss> misses=new LinkedHashMap<>();
        long queued,repeated,cached,overflow,invalid,unloaded,blocked,visible;
        int peak;
        Stats snapshot(){return new Stats(queued,repeated,cached,overflow,work.size(),invalid,unloaded,blocked,visible,peak);}
    }
    private final Map<UUID,Lane> lanes=new LinkedHashMap<>(16,0.75f,true);
    private final ArrayDeque<UUID> active=new ArrayDeque<>();
    private long lastDrain=Long.MIN_VALUE;

    public Stats stats(UUID id){
        var lane=lanes.get(id);
        return lane==null?null:lane.snapshot();
    }
    public void request(UUID id,Pair pair,Eyes eyes,long tick){
        var lane=lanes.get(id);
        if(lane==null){
            if(lanes.size()>=MAX_LANES){
                var iter=lanes.values().iterator();
                while(iter.hasNext())if(iter.next().work.isEmpty()){iter.remove();break;}
                if(lanes.size()>=MAX_LANES)return;
            }
            lane=new Lane();
            lanes.put(id,lane);
        }
        var miss=lane.misses.get(pair);
        if(miss!=null){
            if(tick>=miss.tick && tick-miss.tick<RETRY && miss.eyes.equals(eyes)){
                lane.cached++;
                return;
            }
            lane.misses.remove(pair);
        }
        if(lane.work.replace(pair,tick)!=null){lane.repeated++;return;}
        if(lane.work.size()>=MAX_PAIRS){lane.overflow++;return;}
        if(lane.work.isEmpty())active.addLast(id);
        lane.work.put(pair,tick);
        lane.byUnit.computeIfAbsent(pair.unit,k->new HashSet<>()).add(pair);
        lane.queued++;
    }
    /** Each active pocket visits the front once per round. Re-offering a
     * pending pair refreshes its liveness without moving it to the tail. */
    public void drain(long tick,BiFunction<UUID,Pair,Evaluation> inspect){
        if(tick==lastDrain)return;
        lastDrain=tick;
        int remaining=GLOBAL;
        for(int n=active.size();n>0&&remaining>0;n--){
            var id=active.removeFirst();
            var lane=lanes.get(id);
            int rays=0;
            for(int left=LOCAL;left>0&&remaining>0&&!lane.work.isEmpty();left--,remaining--){
                var pair=lane.work.keySet().iterator().next();
                long seen=lane.work.remove(pair);
                var others=lane.byUnit.get(pair.unit);
                others.remove(pair);
                if(others.isEmpty())lane.byUnit.remove(pair.unit);
                if(tick<seen||tick-seen>=FRESH){lane.invalid++;continue;}
                var outcome=inspect.apply(id,pair);
                switch(outcome.result){
                    case INVALID -> lane.invalid++;
                    case UNLOADED -> lane.unloaded++;
                    case VISIBLE -> {
                        lane.visible++;rays++;
                        // The unit has left WAITING. Its other player pairs are now invalid;
                        // drop them immediately without spending another inspection slot.
                        for(var stale:others)lane.work.remove(stale);
                        lane.invalid+=others.size();
                        lane.byUnit.remove(pair.unit);
                    }
                    case BLOCKED -> {
                        rays++;lane.blocked++;
                        if(lane.misses.size()>=MAX_PAIRS)lane.misses.remove(lane.misses.keySet().iterator().next());
                        lane.misses.put(pair,new Miss(tick,outcome.eyes));
                    }
                }
            }
            lane.peak=Math.max(lane.peak,rays);
            if(!lane.work.isEmpty())active.addLast(id);
        }
    }
}
