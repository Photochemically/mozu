package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** One server-side clock. One sample per quarter second, never caught up by wall time. */
final class LimboEncounter {
    static final int LOBBY=48, TELL=16, HOLD=8, ROUNDS=6, CAP=8, REQUIRED=6;
    enum Rule {
        WATCH, HIDE, STILL;
        boolean accepts(Pose p) {
            return p.grounded() && switch(this) {
                case WATCH -> p.pitch() <= -45 && !p.sneaking();
                case HIDE -> p.pitch() >= 45 && p.sneaking();
                case STILL -> Math.abs(p.pitch()) <= 25 && !p.sneaking() && !p.moved();
            };
        }
    }
    record Pose(double x,double y,double z,float pitch,boolean sneaking,boolean grounded,boolean moved) {
        boolean close(Pose other,double radius) {
            double dx=x-other.x, dy=y-other.y, dz=z-other.z;
            return dx*dx+dy*dy+dz*dz<=radius*radius;
        }
    }
    enum Result { WAIT, TELL, HOLD, PASSED, MISSED, LOST, WON, OUT }
    record Cue(int round, Rule rule, boolean echo, int remaining, boolean holding) {}
    private static final class Seat {
        final Pose origin;
        Pose anchor;
        int correct, mistakes;
        Seat(Pose origin){ this.origin=origin; }
    }
    private final Map<UUID,Seat> seats=new HashMap<>();
    private final List<Rule> rules;
    private int elapsed,broken;
    private final EnumSet<Rule> clues=EnumSet.noneOf(Rule.class);
    boolean helped(Cue cue){return cue.echo() && clues.contains(cue.rule());}
    LimboEncounter(Random random) {
        var order=new ArrayList<>(List.of(Rule.values()));
        Collections.shuffle(order,random);
        // In the second half each apparition is an echo of its counterpart three pages back.
        rules=List.copyOf(order);
    }
    boolean join(UUID id,Pose origin){
        return elapsed<LOBBY && seats.size()<CAP && origin.grounded() && seats.putIfAbsent(id,new Seat(origin))==null;
    }
    boolean has(UUID id){ return seats.containsKey(id); }
    boolean empty(){ return seats.isEmpty(); }
    Set<UUID> players(){ return Set.copyOf(seats.keySet()); }
    boolean remove(UUID id){ return seats.remove(id)!=null; }
    int lobby(){ return Math.max(0,LOBBY-elapsed); }
    int broken(){ return broken; }
    int mistakes(UUID id){ return seats.get(id).mistakes; }
    Cue cue(){
        if (elapsed<LOBBY || elapsed>=LOBBY+ROUNDS*(TELL+HOLD))return null;
        int page=(elapsed-LOBBY)/(TELL+HOLD), step=(elapsed-LOBBY)%(TELL+HOLD);
        return new Cue(page+1,rules.get(page%3),page>=3,(step<TELL?TELL:TELL+HOLD)-step,step>=TELL);
    }
    /** Iterate the enrolled seats only. Missing observations revoke the seat before resolution. */
    Map<UUID,Result> step(Map<UUID,Pose> samples){
        var results=new HashMap<UUID,Result>();
        Cue cue=cue();
        int passed=0;
        for(var it=seats.entrySet().iterator();it.hasNext();){
            var entry=it.next();
            var id=entry.getKey();
            var seat=entry.getValue();
            var p=samples.get(id);
            if(p==null || !p.close(seat.origin,8)) {
                it.remove(); results.put(id,Result.OUT); continue;
            }
            if(cue==null){ results.put(id,Result.WAIT); continue; }
            if(!cue.holding()){
                seat.anchor=p; seat.correct=0; results.put(id,Result.TELL); continue;
            }
            if(cue.rule().accepts(p) && (cue.rule()!=Rule.STILL || p.close(seat.anchor,0.14))) seat.correct++;
            if(cue.remaining()!=1){ results.put(id,Result.HOLD); continue; }
            boolean pass=seat.correct>=REQUIRED;
            if(pass)passed++;
            if(!pass)seat.mistakes++;
            boolean end=cue.round()==ROUNDS;
            Result result=seat.mistakes>=2 ? Result.LOST : end ? Result.WON : pass ? Result.PASSED : Result.MISSED;
            results.put(id,result);
            if(end || result==Result.LOST)it.remove();
        }
        if(passed>0)broken++;
        if(passed>=2 && !cue.echo())clues.add(cue.rule());
        elapsed++;
        return results;
    }
}
