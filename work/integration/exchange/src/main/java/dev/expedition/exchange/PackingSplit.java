package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.HaulPlan.unit;

/** One feasible allocation. Optional processing uses only unassigned, ordinary net returns.
 * No projected output or store-bought co-ingredient is fed back into the same quote. */
record PackingSplit(HaulMarket.Basket sale,List<Batch> batches,Map<Bundle,Integer> left) {
    record Batch(Mode mode,boolean powder,int yield,List<Bundle> inputs){
        Batch {inputs=List.copyOf(inputs);}
    }
    PackingSplit {batches=List.copyOf(batches);left=Map.copyOf(left);}
    static PackingSplit allocate(HaulPlan plan,Mode next,List<HaulMarket.Bid> bids,
                                 Map<Mode,Set<FieldRation.Route>> kitchens,Map<String,FieldFind.Supply> mills){
        var sale=HaulMarket.plan(bids,plan.returned());
        var free=new HashMap<>(plan.returned());
        for(var pick:sale.picks())pick.bid().take(free,pick.batches());
        var batches=new ArrayList<Batch>();
        var order=new LinkedHashSet<Mode>();
        order.add(next);
        Collections.addAll(order,Mode.values());
        for(var mode:order){
            var r=FieldRation.valueOf(mode.name());
            var routes=kitchens.getOrDefault(mode,Set.of());
            int foods=free.getOrDefault(unit(r.food),0);
            int wraps=free.getOrDefault(unit(FieldRation.WRAP),0);
            if(!routes.isEmpty() && foods>0 && wraps>0){
                var stock=new FieldRation.Stock(0,foods,free.getOrDefault(unit(r.hand),0),free.getOrDefault(unit(r.basin),0),
                    routes.contains(FieldRation.Route.HAND),routes.contains(FieldRation.Route.MIX));
                var made=Departure.cook(stock,wraps,foods);
                if(made.total()>0){
                    var inputs=new ArrayList<Bundle>();
                    inputs.add(new Bundle(r.food,made.total()));
                    inputs.add(new Bundle(FieldRation.WRAP,made.hand()+made.mix()));
                    if(made.mix()>0)inputs.add(new Bundle(r.basin,made.mix()));
                    if(made.hand()>0)inputs.add(new Bundle(r.hand,made.hand()));
                    add(free,batches,new Batch(mode,false,made.total(),inputs));
                }
            }
            for(var s:FieldFind.valueOf(mode.name()).sources){
                var source=mills.get(s.id());
                if(source==null || !source.source().equals(s) || source.possible()==0)continue;
                int count=Math.min(free.getOrDefault(unit(s.id()),0),source.available());
                if(count>0)add(free,batches,new Batch(mode,true,count*s.count(),List.of(new Bundle(s.id(),count))));
            }
        }
        free.values().removeIf(n->n==0);
        return new PackingSplit(sale,batches,free);
    }
    private static void add(Map<Bundle,Integer> free,List<Batch> batches,Batch batch){
        for(var input:batch.inputs)
            require(input.count()>0 && free.merge(input.withCount(1),-input.count(),Integer::sum)>=0,"Overdrawn inputs");
        batches.add(batch);
    }
}
