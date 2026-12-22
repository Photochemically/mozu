package dev.expedition.bridge.city;

import java.util.*;
import java.util.function.Predicate;
import static dev.expedition.bridge.city.CityDanger.*;

/** Per-level, main thread only. Use the server clock, never the mutable time of day. */
final class CityPressure<T> {
    static final int LOCAL=12,DISTRICT=32,LOCAL_Y=4,DISTRICT_Y=10,WINDOW=200;
    record Point(int x,int y,int z) {
        private boolean within(Point p,int radius,int height) {
            long dx=(long)x-p.x,dz=(long)z-p.z;
            return Math.abs((long)y-p.y)<=height&&Math.abs(dx)<=radius&&Math.abs(dz)<=radius
                    &&dx*dx+dz*dz<=radius*radius;
        }
        boolean local(Point p){return within(p,LOCAL,LOCAL_Y);}
        boolean district(Point p){return within(p,DISTRICT,DISTRICT_Y);}
    }
    private record Admission(long tick,Point point,Source source,CityFormation.Unit unit,Point cage) {}
    private final ArrayDeque<Admission> recent=new ArrayDeque<>();
    private final IdentityHashMap<T,Admission> pending=new IdentityHashMap<>();
    private final Set<T> departed=Collections.newSetFromMap(new IdentityHashMap<>());
    private long last=Long.MIN_VALUE;
    private void expire(long tick) {
        if(tick<last){recent.clear();pending.clear();departed.clear();}
        last=tick;
        while(!recent.isEmpty()&&tick-recent.getFirst().tick>=WINDOW)recent.removeFirst();
    }
    // A later listener can still cancel the join. Do not charge it to future ticks.
    void reserve(long tick,T identity,Point where,Source reason) {
        reserve(tick,identity,where,reason,CityFormation.Unit.BASIC);
    }
    void reserve(long tick,T identity,Point where,Source reason,CityFormation.Unit unit) {
        reserve(tick,identity,where,reason,unit,null);
    }
    void reserve(long tick,T identity,Point where,Source reason,CityFormation.Unit unit,Point cage) {
        expire(tick);
        if(!reason.managed())throw new IllegalArgumentException("Unmanaged reservation");
        if(cage!=null&&reason!=Source.CAGE)throw new IllegalArgumentException("Origin without cage spawn");
        pending.putIfAbsent(identity,new Admission(tick,where,reason,unit,cage));
    }
    // Only the server tracking-end callback proves a mob was added then removed.
    // A cancelled create and a missing entity are not sufficient.
    void leave(T identity){
        if(pending.containsKey(identity))departed.add(identity);
    }
    boolean departed(T identity){return departed.contains(identity);}
    void settle(long tick,Predicate<T> visible) {
        expire(tick);
        pending.forEach((mob,row)->{
            if(tick-row.tick<WINDOW&&(departed.contains(mob)||visible.test(mob))){
                // Retain enough for even the largest configurable dimension limit.
                if(recent.size()>=1024)recent.removeFirst();
                recent.addLast(row);
            }
        });
        pending.clear();departed.clear();
    }
    private static boolean matches(Source requested,Source actual) {
        return requested==actual || (requested==Source.EVENT&&actual==Source.PATROL)
                ||(requested==Source.PATROL&&actual==Source.EVENT);
    }
    // Only an enforcing, unwatched admission can truncate the live search.
    // The district cap is independent of decks, nearby roles and pending joins.
    // Every diagnostic and observation still reports exact totals.
    static int scanLimit(Rules rules,boolean detailed){
        return rules.mode()==Mode.ENFORCE&&!detailed?rules.district():Integer.MAX_VALUE;
    }
    // Simulate the first hostile member of a natural mount/rider pair.
    // Nothing reaches the real ledger until the pair has cleared all gates.
    static Count afterCompanion(Count n){
        return new Count(n.local()+1,n.district()+1,n.source()+1,n.dimension()+1);
    }
    static final class Live<T> {
        private final Point point;
        private int local,district,separated;
        private final CityFloors floors;
        private final Set<T> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        Live(Point point){this(point,null);}
        Live(Point point,CityFloors floors){this.point=point;this.floors=floors;}
        int separated(){return separated;}
        boolean divided(Point at){return floors!=null&&floors.divided(point,at);}
        private CityFormation.Stock stock=CityFormation.Stock.EMPTY;
        CityFormation.Stock stock(){return stock;}
        void add(T id,Point at){add(id,at,CityFormation.Unit.BASIC);}
        void add(T id,Point at,CityFormation.Unit unit) {
            if(!seen.add(id)||!point.district(at))return;
            boolean near=point.local(at);
            if(near&&divided(at)){near=false;separated++;}
            district++;
            if(near)local++;
            stock=stock.include(unit,near);
        }
    }
    // One pass for all five forecasts. The local spawn window, local live
    // bodies and the district-wide load deliberately have different lifetimes.
    static final class Window {
        private static final int SLOTS=Source.values().length;
        private final int[] sources=new int[SLOTS];
        private final int[] separated=new int[sources.length];
        private int origin,district,cages,total,local,nearby;
        private static int slot(Source s){return (s==Source.PATROL?Source.EVENT:s).ordinal();}
        private void include(Admission row,Live<?> live,Point cage){
            total++;
            if(row.source==Source.CAGE){
                cages++;
                if(live.point.district(row.point))district++;
                if(cage!=null&&cage.equals(row.cage))origin++;
            }
            if(live.point.local(row.point)){
                var tally=live.divided(row.point)?separated:sources;
                tally[slot(row.source)]++;
            }
        }
        int across(Source s){return separated[slot(s)];}
        Count forSource(Source s){return new Count(local,nearby,sources[slot(s)],total);}
        CityFarm.Traffic traffic(){return new CityFarm.Traffic(origin,district,cages);}
    }
    Window window(long tick,Live<T> live,Point cage){
        expire(tick);
        var result=new Window();
        for(var row:recent)result.include(row,live,cage);
        for(var e:pending.entrySet()){
            var row=e.getValue();
            result.include(row,live,cage);
            if(!departed.contains(e.getKey()))live.add(e.getKey(),row.point,row.unit);
        }
        result.local=live.local;
        result.nearby=live.district;
        return result;
    }
    Count count(long tick,Source source,Live<T> live) {
        return window(tick,live,null).forSource(source);
    }
    // A lower bound only. Never infer a full local window across a possible deck.
    // Saturation cannot be reversed by a later room or population check.
    boolean saturated(long tick,Point here,Source source,Point cage,Rules rules,CityFarm.Limits cfg){
        if(!source.managed()||rules.mode()!=Mode.ENFORCE)return false;
        expire(tick);
        int size=recent.size()+pending.size();
        if(size>=rules.dimension())return true;
        int burst=rules.burst(source);
        boolean spawner=source==Source.CAGE;
        if(size<burst&&(!spawner||new CityFarm.Traffic(size,size,size).limit(cfg,cage)==Reason.PASS))return false;
        int known=0,origin=0,district=0,cages=0;
        // Avoid copying or retaining the iterators, especially across unloads.
        for(Collection<Admission> rows:List.of(recent,pending.values())){
            for(var row:rows){
                if(!matches(source,row.source))continue;
                if(here.local(row.point)&&(!cfg.separateFloors()||Math.abs(here.y-row.point.y)<3)&&++known>=burst)return true;
                if(spawner){
                    cages++;
                    if(here.district(row.point))district++;
                    if(cage!=null&&cage.equals(row.cage))origin++;
                }
            }
        }
        return spawner&&new CityFarm.Traffic(origin,district,cages).limit(cfg,cage)!=Reason.PASS;
    }
}
