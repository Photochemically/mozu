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
    private record Admission(long tick,Point point,Source source,CityFormation.Unit unit) {}
    private final ArrayDeque<Admission> recent=new ArrayDeque<>();
    private final IdentityHashMap<T,Admission> pending=new IdentityHashMap<>();
    private long last=Long.MIN_VALUE;
    private void expire(long tick) {
        if(tick<last){recent.clear();pending.clear();}
        last=tick;
        while(!recent.isEmpty()&&tick-recent.getFirst().tick>=WINDOW)recent.removeFirst();
    }
    // A later listener can still cancel the join. Do not charge it to future ticks.
    void reserve(long tick,T identity,Point where,Source reason) {
        reserve(tick,identity,where,reason,CityFormation.Unit.BASIC);
    }
    void reserve(long tick,T identity,Point where,Source reason,CityFormation.Unit unit) {
        expire(tick);
        if(!reason.managed())throw new IllegalArgumentException("Unmanaged reservation");
        pending.putIfAbsent(identity,new Admission(tick,where,reason,unit));
    }
    void settle(long tick,Predicate<T> visible) {
        expire(tick);
        pending.forEach((mob,row)->{
            if(tick-row.tick<WINDOW&&visible.test(mob)){
                // Retain enough for even the largest configurable dimension limit.
                if(recent.size()>=1024)recent.removeFirst();
                recent.addLast(row);
            }
        });
        pending.clear();
    }
    private static boolean matches(Source requested,Source actual) {
        return requested==actual || (requested==Source.EVENT&&actual==Source.PATROL)
                ||(requested==Source.PATROL&&actual==Source.EVENT);
    }
    // Simulate the first hostile member of a natural mount/rider pair.
    // Nothing reaches the real ledger until the pair has cleared all gates.
    static Count afterCompanion(Count n){
        return new Count(n.local()+1,n.district()+1,n.source()+1,n.dimension()+1);
    }
    static final class Live<T> {
        private final Point point;
        private int local,district;
        private final Set<T> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        Live(Point point){this.point=point;}
        private CityFormation.Stock stock=CityFormation.Stock.EMPTY;
        CityFormation.Stock stock(){return stock;}
        void add(T id,Point at){add(id,at,CityFormation.Unit.BASIC);}
        void add(T id,Point at,CityFormation.Unit unit) {
            if(!seen.add(id)||!point.district(at))return;
            boolean near=point.local(at);
            district++;
            if(near)local++;
            stock=stock.include(unit,near);
        }
    }
    Count count(long tick,Source source,Live<T> live) {
        expire(tick);
        int used=0;
        for(var row:recent)if(matches(source,row.source)&&live.point.local(row.point))used++;
        for(var e:pending.entrySet()){
            var row=e.getValue();
            if(matches(source,row.source)&&live.point.local(row.point))used++;
            // During a nested add the first mob may not yet be in the spatial index.
            live.add(e.getKey(),row.point,row.unit);
        }
        return new Count(live.local,live.district,used,recent.size()+pending.size());
    }
}
