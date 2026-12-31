package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.DepotPlan.*;
import static dev.expedition.exchange.RefillPlan.*;

/** Physical shelf counts only. Simulations share the same initial snapshot and cannot be added up. */
record DepotInventory(int empty,int other,List<Row> rows) {
    record Row(Lane lane,int units,List<Integer> misplaced,int offered,int fits){
        Row {misplaced=List.copyOf(misplaced);}
    }
    static List<Good> all(Catalog.Load config){
        var all=new ArrayList<Good>();
        for(var lane:Lane.values())all.addAll(lane.stock(config));
        return List.copyOf(all);
    }
    static DepotInventory inspect(Catalog.Load config,String address,int capacity,List<Cell> cells){
        if(cells.size()!=SLOTS*2 || Arrays.stream(Lane.values()).noneMatch(l->l.accepts(address)))
            throw new IllegalArgumentException();
        var lanes=new HashMap<String,Lane>();
        var totals=new EnumMap<Lane,Integer>(Lane.class);
        var wrong=new EnumMap<Lane,List<Integer>>(Lane.class);
        for(var lane:Lane.values())for(var item:lane.stock(config))
            if(lanes.put(item.id(),lane)!=null)throw new IllegalArgumentException("Conflicting route");
        int empty=0,other=0;
        for(int i=0;i<SLOTS;i++){
            var c=cells.get(i);
            var lane=lanes.get(c.id());
            if(c.equals(Cell.EMPTY))empty++;
            else if(lane==null || c.kind()!=Kind.GOODS)other++;
            else{
                totals.merge(lane,c.count(),Integer::sum);
                if(!lane.accepts(address))wrong.computeIfAbsent(lane,k->new ArrayList<>()).add(i+1);
            }
        }
        var rows=new ArrayList<Row>();
        for(var lane:Lane.values()){
            int offered=0,fits=0;
            if(lane.accepts(address)){
                var lots=quote(lane.stock(config),cells.subList(SLOTS,SLOTS*2),capacity);
                offered=lots.stream().mapToInt(Lot::send).sum();
                fits=deliver(lots,cells).delivered();
            }
            int units=totals.getOrDefault(lane,0);
            if(units>0 || lane.accepts(address))
                rows.add(new Row(lane,units,wrong.getOrDefault(lane,List.of()),offered,fits));
        }
        return new DepotInventory(empty,other,List.copyOf(rows));
    }
}
