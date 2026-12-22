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
               String raw,Source source,CityFormation.Role role,Band band,Reason reason,boolean priorCancel,boolean deny,boolean wouldDeny,boolean control,Point cage) {
        Key {
            if(cage!=null&&source!=Source.CAGE)throw new IllegalArgumentException("Wrong cage source");
        }
    }
    record Load(CityFarm.Traffic cages,int otherFloor,int otherFloorSource){
        static final Load EMPTY=new Load(CityFarm.Traffic.EMPTY,0,0);
    }
    record Evidence(long tick,Point point,CityRoom.State room,Count counts,CityFormation.Stock stock,boolean exempt,Load load,UUID controlEvent) {
        Evidence(long tick,Point point,CityRoom.State room,Count counts,CityFormation.Stock stock,boolean exempt,Load load){
            this(tick,point,room,counts,stock,exempt,load,null);
        }
    }
    record Row(Key key,int seen,int present,int cancelled,int missing,int departed,int pending,Evidence first) {}
    static final class Tally {
        int seen,present,cancelled,missing,departed;
        Evidence first;
        void finish(boolean visible,boolean cancelled){finish(visible,cancelled,false);}
        void finish(boolean visible,boolean cancelled,boolean left) {
            if(seen<=present+this.cancelled+missing+departed)throw new IllegalStateException("Duplicate city join");
            if(left&&!visible&&!cancelled){departed++;return;}
            switch(outcome(visible,cancelled)){
                case PRESENT -> present++;
                case CANCELLED -> this.cancelled++;
                case MISSING -> missing++;
            }
        }
        Row row(Key k){return new Row(k,seen,present,cancelled,missing,departed,
                k.stage==Stage.JOIN?seen-present-cancelled-missing-departed:0,first);}
    }
    static Outcome outcome(boolean visible,boolean cancelled){
        return visible?Outcome.PRESENT:cancelled?Outcome.CANCELLED:Outcome.MISSING;
    }
    record Preview(Point position,CityPlan.Status status,CityPlan.Zone zone,CityRoom.State room,
                   Band band,int localLimit,Count natural,CityFormation.Stock stock,Map<Source,Reason> forecast,Load load) {}
    record Report(int schema,UUID windowId,String dimension,long start,long until,long exportedAt,int radius,int vertical,
                  Rules rules,CityFormation.Policy formation,CityFarm.Limits farm,Preview initial,Preview current,List<Row> rows,int dropped,boolean runtimeAcceptancePassed) {}
    // Ephemeral correlation only. Neither player nor entity UUIDs leave the server.
    private final UUID windowId=UUID.randomUUID();
    final Point center;
    final Rules rules;
    private final CityFormation.Policy formation;
    private final CityFarm.Limits farm;
    private final String dimension;
    private final long start;
    private final Preview initial;
    private final Map<Key,Tally> totals=new LinkedHashMap<>();
    private int dropped;
    CityTrace(String dimension,long start,Rules rules,CityFormation.Policy formation,CityFarm.Limits farm,Preview initial) {
        this.farm=farm;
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
        return new Report(3,windowId,dimension,start,Math.min(now,start+DURATION),now,CityPressure.DISTRICT,CityPressure.DISTRICT_Y,
                rules,formation,farm,initial,current,totals.entrySet().stream().map(e->e.getValue().row(e.getKey())).toList(),dropped,false);
    }
}
