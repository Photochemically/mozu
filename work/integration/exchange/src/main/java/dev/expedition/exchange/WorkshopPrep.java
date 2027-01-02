package dev.expedition.exchange;

import java.util.*;
import java.util.function.Function;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.WorkFloor.*;

/** One real batch, never a recursive credit of expected products. The cache lives for one lookup. */
final class WorkshopPrep {
    record Route(String output,int yield,String station,Map<String,Integer> inputs,String liquid,int mb){
        Route(String output,int yield,String station,Map<String,Integer> inputs){
            this(output,yield,station,inputs,"",0);
        }
        Route {
            inputs=Map.copyOf(inputs);
            if(yield<1||mb<0||liquid.isEmpty()!=(mb==0)||inputs.isEmpty()&&mb==0
                ||inputs.values().stream().anyMatch(n->n<1))throw new IllegalArgumentException(output);
        }
    }
    record Step(String goal,Route route,Site site,int runs,int wanted,Map<String,Integer> gap,boolean direct){
        boolean shortBatch(){return !gap.isEmpty();}
        int made(){return runs*route.yield();}
        Map<String,Integer> costs(){
            var out=new TreeMap<String,Integer>();
            route.inputs().forEach((key,n)->out.put(key,n*runs));
            return out;
        }
    }
    private final Stock stock;
    private final Function<String,List<Route>> lookup;
    private final Map<String,List<Route>> cache=new HashMap<>();
    WorkshopPrep(Stock stock,Function<String,List<Route>> lookup){
        this.stock=stock;
        this.lookup=lookup;
    }
    static final String INGOT="minecraft:iron_ingot";
    private static String pool(String id){return INGOT.equals(id)?IRON_BAR:id;}
    private int available(String id,Map<String,Integer> held){
        int n=stock.count(id);
        if(id.equals(INGOT))n=Math.min(n,stock.count(IRON_BAR));
        if(id.equals(FieldRation.WRAP))n-=Math.max(0,held.getOrDefault(HEMP,0)-stock.count(HEMP));
        return Math.max(0,n-held.getOrDefault(pool(id),0));
    }
    Step plan(Quote quote){
        if(quote.done())return null;
        var held=new HashMap<String,Integer>();
        quote.total().forEach((k,v)->held.merge(pool(k),v,Integer::sum));
        var steps=new ArrayList<Step>();
        for(var id:List.of(BENCH,FURNACE))if(quote.equipment().contains(id))
            visit(id,id,1,held,Set.of(),steps);
        quote.missing().forEach((id,n)->visit(id,id,n,held,Set.of(),steps));
        return steps.stream().min(Comparator.comparingInt((Step s)->s.shortBatch()?Level.FIND.ordinal():s.site.level().ordinal())
            .thenComparingInt(s->s.shortBatch()?0:1)
            .thenComparingInt(s->s.gap().values().stream().mapToInt(Integer::intValue).sum())
            .thenComparingInt(s->s.route.mb()>0?1:0)
            .thenComparingInt(s->s.made()>=s.wanted?0:1)
            .thenComparingInt(s->s.site.distance())).orElse(null);
    }
    private void visit(String goal,String id,int wanted,Map<String,Integer> held,Set<String> path,List<Step> steps){
        if(path.size()>=4||path.contains(id)||wanted<1)return;
        var next=new HashSet<>(path);
        next.add(id);
        for(var route:cache.computeIfAbsent(id,lookup)){
            var site=stock.sites().get(route.station);
            if(site==null)continue;
            int runs=1+(wanted-1)/route.yield;
            var reserved=new HashMap<>(held);
            var shortfall=new TreeMap<String,Integer>();
            boolean partial=false;
            for(var e:route.inputs.entrySet()){
                int n=available(e.getKey(),reserved);
                partial|=n>0;
                runs=Math.min(runs,n/e.getValue());
                if(n<e.getValue())shortfall.put(e.getKey(),e.getValue()-n);
                reserved.merge(pool(e.getKey()),e.getValue(),Integer::sum);
            }
            if(site.level()==Level.FIND&&(route.station.equals(BENCH)||route.station.equals(OVEN)))
                visit(goal,route.station,1,reserved,next,steps);
            if(runs>0){
                if(route.mb>0&&site.level()==Level.READY)
                    site=new Site(site.station(),Level.VERIFY,site.pos(),"另查供液与空位");
                steps.add(new Step(goal,route,site,runs,wanted,Map.of(),path.isEmpty()));
            }else {
                // A short batch has no output. Only quote the last missing input at an accessible station.
                if(partial&&shortfall.size()==1&&site.level().compareTo(Level.VERIFY)<=0)
                    steps.add(new Step(goal,route,site,0,wanted,Map.copyOf(shortfall),path.isEmpty()));
                for(var gap:shortfall.entrySet())visit(goal,gap.getKey(),gap.getValue(),reserved,next,steps);
            }
        }
    }
}
