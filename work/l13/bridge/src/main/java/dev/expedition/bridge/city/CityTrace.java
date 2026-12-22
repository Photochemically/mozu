package dev.expedition.bridge.city;

import java.util.*;
import static dev.expedition.bridge.city.CityDanger.*;
import static dev.expedition.bridge.city.CityPressure.Point;

/** An operator's bounded observation, not a census. Each phase uses its own
 * coordinates: e.g. a siege zombie moves AFTER finalizeSpawn. */
final class CityTrace {
    static final int DURATION=2400,MAX_KEYS=2048;
    enum Stage { POSITION, POSITION_DENIED, FINALIZE, SPAWN_STOPPED, BOSS_REJECTED, JOIN }
    enum Mark { NONE, APOTH_BOSS, APOTH_MINIBOSS }
    enum Outcome { PRESENT, CANCELLED, MISSING }
    record Key(Stage stage,CityPlan.Status status,CityPlan.Zone zone,String entity,Mark mark,
               String raw,Source source,CityFormation.Role role,Band band,Reason reason,boolean priorCancel,boolean deny,boolean wouldDeny,boolean control) {}
    record Evidence(long tick,Point point,CityRoom.State room,Count counts,CityFormation.Stock stock,boolean exempt) {}
    record Row(Key key,int seen,int present,int cancelled,int missing,int pending,Evidence first) {}
    static final class Tally {
        int seen,present,cancelled,missing;
        Evidence first;
        void finish(boolean visible,boolean cancelled) {
            if(seen<=present+this.cancelled+missing)throw new IllegalStateException("Duplicate city join");
            switch(outcome(visible,cancelled)){
                case PRESENT -> present++;
                case CANCELLED -> this.cancelled++;
                case MISSING -> missing++;
            }
        }
        Row row(Key k){return new Row(k,seen,present,cancelled,missing,
                k.stage==Stage.JOIN?seen-present-cancelled-missing:0,first);}
    }
    static Outcome outcome(boolean visible,boolean cancelled){
        return visible?Outcome.PRESENT:cancelled?Outcome.CANCELLED:Outcome.MISSING;
    }
    record Preview(Point position,CityPlan.Status status,CityPlan.Zone zone,CityRoom.State room,
                   Band band,int localLimit,Count natural,CityFormation.Stock stock,Map<Source,Reason> forecast) {}
    record Report(int schema,String dimension,long start,long until,long exportedAt,int radius,int vertical,
                  Rules rules,CityFormation.Policy formation,Preview initial,Preview current,List<Row> rows,int dropped,boolean runtimeAcceptancePassed) {}
    final Point center;
    final Rules rules;
    private final CityFormation.Policy formation;
    private final String dimension;
    private final long start;
    private final Preview initial;
    private final Map<Key,Tally> totals=new LinkedHashMap<>();
    private int dropped;
    CityTrace(String dimension,long start,Rules rules,CityFormation.Policy formation,Preview initial) {
        this.formation=formation;
        this.dimension=dimension;this.start=start;this.initial=initial;
        this.rules=rules;center=initial.position;
    }
    boolean accepts(long tick,Point pos){
        return tick>=start&&tick-start<DURATION&&center.district(pos);
    }
    Tally record(Key key,Evidence sample) {
        if((key.stage==Stage.JOIN||key.stage==Stage.BOSS_REJECTED)!=(sample!=null))throw new IllegalArgumentException("Unexpected city evidence");
        if(totals.size()>=MAX_KEYS&&!totals.containsKey(key)){dropped++;return null;}
        var row=totals.computeIfAbsent(key,k->new Tally());
        if(row.seen++==0)row.first=sample;return row;
    }
    Report report(long now,Preview current){
        return new Report(2,dimension,start,Math.min(now,start+DURATION),now,CityPressure.DISTRICT,CityPressure.DISTRICT_Y,
                rules,formation,initial,current,totals.entrySet().stream().map(e->e.getValue().row(e.getKey())).toList(),dropped,false);
    }
}
