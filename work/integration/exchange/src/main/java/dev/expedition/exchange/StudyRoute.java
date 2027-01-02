package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MasterPlan.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.MidGoods.*;

/** Rank after counting verified ore and protecting working gear. Ore is not an ingot at the bench. */
final class StudyRoute {
    private StudyRoute(){}
    record Ore(int count,boolean furnace,boolean blast){
        Ore {if(count<=0||!furnace&&!blast)throw new IllegalArgumentException("No ore route");}
        Site site(WorkFloor floor){
            if(!furnace)return floor.site(Tool.BLAST);
            if(!blast)return floor.site(Tool.SMELT);
            return Collections.min(List.of(floor.site(Tool.SMELT),floor.site(Tool.BLAST)),WorkFloor.ORDER);
        }
    }
    // One source for the workshop tooltip and the remaining smelting capacity of a study.
    record Feed(Map<SourceBill.Metal,Ore> remaining,Map<String,Integer> smelt,Map<String,Integer> missing){}
    static Feed allocate(Map<SourceBill.Metal,Ore> ore,Map<String,Integer> industrial){
        var raw=new HashMap<String,Integer>();
        ore.forEach((metal,o)->raw.put(metal.raw(),o.count));
        var bill=SourceBill.price(industrial,Map.of(),0,null,raw);
        var left=new LinkedHashMap<SourceBill.Metal,Ore>();
        ore.forEach((metal,o)->{
            int n=o.count-bill.smelt().getOrDefault(metal.raw(),0);
            if(n>0)left.put(metal,new Ore(n,o.furnace,o.blast));
        });
        return new Feed(Map.copyOf(left),bill.smelt(),bill.missing());
    }
    record Cost(Plan plan,Map<String,Integer> shortage,Map<String,Integer> smelt,Map<String,Integer> tradeoff,
                int barriers,int pendingChecks,int units,int visits,int materials){
        int gaps(){return shortage.size()+barriers;}
    }
    static final Comparator<Cost> BEST=Comparator.<Cost>comparingInt(Cost::gaps)
        .thenComparingInt(c->c.tradeoff.values().stream().mapToInt(Integer::intValue).sum())
        .thenComparingInt(c->c.units+2*c.barriers)
        .thenComparingInt(Cost::pendingChecks)
        .thenComparingInt(c->c.plan.steps().size()+c.smelt.size())
        .thenComparingInt(Cost::visits)
        .thenComparingInt(Cost::materials);
    static Site station(Step step,WorkFloor floor){
        if(step.recipe()!=null)return floor.site(Tool.craft(step.recipe()));
        return Arrays.stream(step.station().split("或")).map(Tool::machine).map(floor::site)
            .min(WorkFloor.ORDER).orElseThrow();
    }
    record Budget(Stock stock,WorkFloor floor,Map<SourceBill.Metal,Ore> ore,
                  Map<String,Integer> urgent,Map<String,Integer> routine,boolean partial){
        Budget{
            ore=Map.copyOf(ore);urgent=Map.copyOf(urgent);routine=Map.copyOf(routine);
        }
        Cost rate(Plan plan){
            var lacking=new TreeMap<>(plan.missing());
            var smelt=new TreeMap<String,Integer>();
            var atRisk=new TreeMap<String,Integer>();
            var sites=new HashSet<Site>();
            int visits=0;
            Site previous=null;
            for(var step:plan.steps()){
                var next=station(step,floor);
                if(!next.equals(previous))visits++;
                sites.add(next);
                previous=next;
                // FILL already checks its follow-up press. Count a missing press separately only if no spout was found.
                if(step.recipe()==MasterCraft.STURDY&&next.pos()==null)sites.add(floor.site(Tool.PRESS));
            }
            ore.forEach((metal,available)->{
                int need=lacking.getOrDefault(metal.ingot(),0);
                int n=Math.min(need,available.count);
                if(n<1)return;
                if(n==need)lacking.remove(metal.ingot());else lacking.put(metal.ingot(),need-n);
                sites.add(available.site(floor));
                smelt.put(metal.raw(),n);
                int conflict=Math.min(n,routine.getOrDefault(metal.raw(),0)-(available.count-n));
                if(conflict>0)atRisk.put(metal.raw(),conflict);
            });
            routine.forEach((id,n)->{
                int used=plan.input().getOrDefault(id,0)-plan.missing().getOrDefault(id,0);
                int overlap=Math.min(used,n-Math.max(0,stock.free(id)-used));
                if(overlap>0)atRisk.put(id,overlap);
            });
            int barriers=0,checks=0;
            for(var site:sites)if(site.level().compareTo(Level.VERIFY)>0)barriers++;
                else if(site.level()==Level.VERIFY)checks++;
            return new Cost(plan,Collections.unmodifiableMap(lacking),Collections.unmodifiableMap(smelt),
                    Collections.unmodifiableMap(atRisk),barriers,checks,
                    lacking.values().stream().mapToInt(Integer::intValue).sum(),
                    visits,plan.input().values().stream().mapToInt(Integer::intValue).sum());
        }
        List<Cost> rank(Set<String> goals){
            var out=new ArrayList<Cost>();
            for(var plan:choices(stock,goals)){
                out.add(rate(plan));
                // Only add a conversion backed by the entire missing fabric's unreserved thread.
                int need=plan.missing().getOrDefault(FABRIC_ID,0);
                if(need==0||stock.free(THREAD)-plan.input().getOrDefault(THREAD,0)<need*4)continue;
                for(var method:List.of(MasterCraft.WEAVE_BASE,MasterCraft.COMPACT_BASE))
                    if(stock.methods().contains(method))out.add(rate(weave(plan,method,need,stock,floor)));
            }
            out.sort(BEST);
            return List.copyOf(out);
        }
    }
    private static Plan weave(Plan plan,MasterCraft method,int need,Stock stock,WorkFloor floor){
        var inputs=new TreeMap<>(plan.input());
        inputs.compute(FABRIC_ID,(k,n)->n==need?null:n-need);
        inputs.merge(THREAD,need*4,Math::addExact);
        var gap=new TreeMap<>(plan.missing());
        gap.remove(FABRIC_ID);
        var machines=new TreeSet<>(plan.equipment());
        if(floor.site(Tool.craft(method)).level()!=Level.READY){
            for(String id:method==MasterCraft.WEAVE_BASE?List.of(LOOM):List.of(BASIN,RAM))
                if(!stock.devices().contains(id))machines.add(id);
        }
        var steps=new ArrayList<>(plan.steps());
        steps.add(0,new Step(FABRIC_ID,need,method.label(),method));
        return new Plan(Collections.unmodifiableMap(inputs),Collections.unmodifiableMap(gap),Set.copyOf(machines),
            List.copyOf(steps),plan.leftover(),plan.pending(),plan.held(),plan.direct(),plan.shareFiber(),plan.lava());
    }
}
