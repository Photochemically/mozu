package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.ForgeGuide.*;

/** One request, one immutable stock snapshot. Never withdraws items or grants crafting permission. */
final class ForgePlan {
    private ForgePlan(){}
    static final String MECHANISM="create:precision_mechanism";
    static final String TYRIAN="silentgear:tyrian_steel_ingot";
    static final String CRIMSON="silentgear:crimson_steel_ingot";

    // Index of the armor recipe used by the four slots. A partial pack never implies a full set.
    static List<Part> select(String scope,Set<String> owned){
        return PARTS.stream().filter(part->switch(scope){
            case "all" -> true;
            case "fill" -> !owned.contains(part.item());
            case "care" -> false;
            default -> scope.equals(part.slot());
        }).toList();
    }

    record Repair(String target,String material,WorkshopCare.Total normal,String stone,
                  Maintenance.Quote major,WorkshopCare.Total rest){
        int units(boolean useStone){
            return useStone?(rest==null?0:rest.units()):normal.units();
        }
        int saved(){return major==null?0:normal.units()-units(true);}
    }
    static Repair repair(String target,Maintenance.Rule rule,int max,int damage,int prior,boolean compatible){
        if(rule==null || max<=0 || damage<=0 || damage>max)return null;
        var full=WorkshopCare.restore(rule,max,damage,prior);
        if(full==null)return null;
        var part=partFor(target);
        var stone=part==null?"":part.spare();
        var special=compatible?restoration(target,stone,rule,max,damage):null;
        var large=special==null?null:special.quote(max,damage,1,prior);
        var rest=large==null?null:WorkshopCare.restore(rule,max,damage-large.restored(),prior);
        if(large!=null && rest==null && damage!=large.restored())large=null;
        return new Repair(target,rule.material(),full,stone,large,rest);
    }

    // Non-shared slots are matched once by BenchPlan, including tags and potion data.
    record Route(Map<String,Integer> shared,int otherMissing){
        Route{shared=Map.copyOf(shared);}
        Route arm(){
            var charge=new HashMap<>(shared);
            charge.merge(MECHANISM,1,Integer::sum);
            return new Route(charge,otherMissing);
        }
    }
    record Use(int forging,int extra,int care,int buffer,int stock){
        int required(){return forging+extra+care+buffer;}
        int shortfall(){return Math.max(0,required()-stock);}
        int spare(){return Math.max(0,stock-required());}
    }
    record Plan(int route,int majorMask,Map<Part,String> choices,Map<String,Use> use,int missing,int stones){
        int mechanisms(){return use.containsKey(MECHANISM)?use.get(MECHANISM).shortfall():0;}
        boolean major(int position){return (majorMask&(1<<position))!=0;}
        // Rank by missing units, then preserve scarce relics. Route order breaks ties.
        boolean better(Plan other){
            if(other==null || missing!=other.missing)return other==null || missing<other.missing;
            if(stones!=other.stones)return stones<other.stones;
            return Integer.bitCount(majorMask)<Integer.bitCount(other.majorMask);
        }
    }
    // Compare each possible award independently. No assumption about delivery or choice.
    record Preview(Catalog.Bundle reward,int missing,int stones){}
    static List<Preview> prizes(Plan current,List<Part> jobs,Map<String,Integer> stock,List<Route> routes,
                                List<Repair> repairs,boolean minimum){
        var estimates=new ArrayList<Preview>();
        boolean improves=false;
        for(var bonus:List.of(LimboRecord.PRIZE.gear(),LimboRecord.PRIZE.materials())){
            var hypothetical=new HashMap<>(stock);
            hypothetical.merge(bonus.item(),bonus.count(),Integer::sum);
            var next=plan(jobs,hypothetical,routes,repairs,minimum,true);
            if(next.missing()<current.missing() || next.stones()<current.stones())improves=true;
            estimates.add(new Preview(bonus,next.missing(),next.stones()));
        }
        return improves?List.copyOf(estimates):List.of();
    }

    static Plan plan(List<Part> jobs,Map<String,Integer> stock,List<Route> routes,
                     List<Repair> repairs,boolean reserveMechanism,boolean protect){
        if(routes.isEmpty() || routes.size()>4 || repairs.size()>5 || !PARTS.containsAll(jobs)
                || jobs.size()!=new HashSet<>(jobs).size())throw new IllegalArgumentException("Invalid forge request");
        Plan best=null;
        int modes=1<<(protect?repairs.size():0);
        for(int mask=0;mask<modes;mask++){
            var care=new HashMap<String,Integer>();
            boolean viable=true;
            if(protect)for(int j=0;j<repairs.size();j++){
                var repair=repairs.get(j);
                boolean useStone=(mask&(1<<j))!=0;
                if(useStone && (repair.saved()<=0 ||
                        care.merge(repair.stone(),1,Integer::sum)>=stock.getOrDefault(repair.stone(),0))){
                    viable=false;
                    break;
                }
                if(repair.units(useStone)>0)care.merge(repair.material(),repair.units(useStone),Integer::sum);
            }
            if(!viable)continue;
            // A full repair already satisfies the old one-mechanism minimum.
            boolean floor=protect && reserveMechanism && !care.containsKey(MECHANISM);
            for(int r=0;r<routes.size();r++){
                var route=routes.get(r);
                var make=new LinkedHashMap<String,Integer>();
                var choices=new LinkedHashMap<Part,String>();
                int stones=Integer.bitCount(mask);
                for(var part:jobs){
                    String supply=part.supply(),stone=part.spare();
                    int committed=care.getOrDefault(supply,0)+route.shared().getOrDefault(supply,0)
                        +(floor && supply.equals(MECHANISM)?1:0);
                    // Each of the four slots has a different auxiliary and a different stone.
                    int available=stock.getOrDefault(supply,0)-committed;
                    int relics=stock.getOrDefault(stone,0)-care.getOrDefault(stone,0);
                    boolean useStone=protect?suggest(available,relics,false)==Pick.SPARE:available<=0 && relics>0;
                    String chosen=useStone?stone:supply;
                    choices.put(part,chosen);
                    make.merge(INGOT,part.cost(),Integer::sum);
                    make.merge(chosen,1,Integer::sum);
                    if(useStone)stones++;
                }
                var keys=new LinkedHashSet<>(make.keySet());
                keys.addAll(route.shared().keySet());
                keys.addAll(care.keySet());
                if(floor)keys.add(MECHANISM);
                var use=new LinkedHashMap<String,Use>();
                int missing=route.otherMissing();
                for(String id:keys){
                    var line=new Use(make.getOrDefault(id,0),route.shared().getOrDefault(id,0),
                        care.getOrDefault(id,0),floor && id.equals(MECHANISM)?1:0,stock.getOrDefault(id,0));
                    missing+=line.shortfall();
                    use.put(id,line);
                }
                var trial=new Plan(r,mask,Map.copyOf(choices),Map.copyOf(use),missing,stones);
                if(trial.better(best))best=trial;
            }
        }
        return Objects.requireNonNull(best);
    }
}
