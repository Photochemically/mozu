package dev.expedition.exchange;

import java.util.*;
import java.util.function.IntUnaryOperator;
import static dev.expedition.exchange.Weaves.Quality;

/** One stock ledger for the four armour slots and both hands. No live inventory references. */
final class RepairRoster {
    static final int WIDTH=24,MAX_CHOICES=64;
    record Supply(String id,Quality grade,int kitSlot) {
        Supply {
            Objects.requireNonNull(grade);
            if(id.isBlank() || kitSlot < -1 || kitSlot>=36 || kitSlot>=0 && grade!=Quality.NONE)
                throw new IllegalArgumentException("Invalid material");
        }
        static Supply plain(String id){return new Supply(id,Quality.NONE,-1);}
        boolean kit(){return kitSlot>=0;}
    }
    enum Method {
        INDUSTRY("工业"), GRADE("分级"), STONE("法石"), NATIVE("原生"), SMITH("寂静铁砧"), GRID("工作台"), KIT("维修包");
        final String label;
        Method(String label){this.label=label;}
    }

    // Only a predictable, ordinary bill may include items still to be acquired. All other steps
    // require the exact quantity and grade in hand. A kit is exclusive even after partial repair.
    record Step(Method method,Supply material,int units,int restored,int perUnit,WorkshopCare.Total bill) {
        Step {
            if(units<1 || restored<1 || perUnit<0 || (bill!=null && (units!=bill.units() || bill.visits()<=0))
                || (method==Method.KIT)!=material.kit() || material.kit() && units!=1)
                throw new IllegalArgumentException("Invalid maintenance step");
        }
        boolean fixed(){return method==Method.INDUSTRY || method==Method.NATIVE;}
        int protectedCost(){
            if(method==Method.STONE)return 500;
            if(method==Method.KIT)return 250;
            return units*material.grade.ordinal();
        }
    }
    record Route(List<Step> steps) {
        Route(Step... steps){this(List.of(steps));}
        Route {steps=List.copyOf(steps);}
        int restored(){
            int result=0;
            for(var step:steps)result+=step.restored;
            return result;
        }
        boolean ordinaryOnly(boolean hasService){
            for(var s:steps)if(s.material.kit() || s.material.grade!=Quality.NONE || s.method==Method.STONE
                    || hasService && s.method==Method.NATIVE)return false;
            return true;
        }
    }
    record Job(String place,int max,int damage,List<Route> choices){
        Job {
            if(max<1 || damage<1 || damage>max)throw new IllegalArgumentException("Durability");
            choices=List.copyOf(choices);
            for(var route:choices)if(route.restored()>damage)throw new IllegalArgumentException("Over-repair");
        }
        int left(){return max-damage;}
        boolean critical(){return (long)left()*5<=max;}
    }
    record Draw(Step step,int allocated) {
        int missing(){return step.units-allocated;}
        boolean waitForFullStack(){return step.method==Method.NATIVE && missing()>0;}
    }
    record Row(Job job,Route route,int covered,List<Draw> draws) {
        boolean ready(){return covered==job.damage;}
        int after(){return job.left()+covered;}
        // Physical coverage is a solver metric. Advice postpones an incomplete
        // native stack, so no other display should promise that repair yet.
        int advised(){return draws.stream().anyMatch(Draw::waitForFullStack)?job.left():after();}
        String splitNote(){
            return advised()==after()?"":"（若拆批可到 "+after()+"，后续费用另算）";
        }
        int progress(){return (int)((long)covered*10000/job.damage);}
    }
    record Need(int units,int allocated){
        int missing(){return units-allocated;}
    }
    record Fees(int visits,int peak,long levels,long points){
        static final Fees ZERO=new Fees(0,0,0,0);
        Fees plus(WorkshopCare.Total bill,IntUnaryOperator convert){
            if(bill==null)return this;
            long charge=GradedCare.points(bill,convert);
            return new Fees(visits+bill.visits(),Math.max(peak,Math.max(bill.firstCost(),bill.lastCost())),
                levels+bill.levels(),points<0||charge<0?-1:points+charge);
        }
    }
    record Plan(List<Row> rows,Map<Supply,Need> needs,boolean limited) {
        int ready(){return (int)rows.stream().filter(Row::ready).count();}
        int unresolved(){return (int)rows.stream().filter(r->r.route.restored()<r.job.damage).count();}
        int safeCount(){return (int)rows.stream().filter(r->r.job.critical()&&r.ready()).count();}
        int progress(){return rows.stream().mapToInt(Row::progress).sum();}
        int rare(){
            int result=0;
            for(var row:rows)for(var step:row.route.steps)result+=step.protectedCost();
            return result;
        }
        int missing(){return needs.values().stream().mapToInt(Need::missing).sum();}
        Fees fees(IntUnaryOperator convert){
            Fees fees=Fees.ZERO;
            for(var row:rows)for(var step:row.route.steps)fees=fees.plus(step.bill,convert);
            return fees;
        }
    }

    static Step ordinary(Maintenance.Rule rule,int max,int damage,int prior){
        if(rule==null)return null;
        var bill=WorkshopCare.restore(rule,max,damage,prior);
        var first=rule.quote(max,damage,1,prior);
        return bill==null || first==null?null:new Step(Method.INDUSTRY,Supply.plain(rule.material()),bill.units(),damage,first.restored(),bill);
    }
    // One native material transaction, no renaming, book or gear combination. Respect the 39-level ceiling.
    static Step vanilla(Supply material,int max,int damage,int prior,int limit){
        int per=max/4;
        if(per<1 || damage<1 || damage>max || prior<0 || prior>=39 || material.grade!=Quality.NONE)return null;
        int units=1+(damage-1)/per;
        if(units>limit || units>39-prior)return null;
        int cost=prior+units;
        return new Step(Method.NATIVE,material,units,damage,per,new WorkshopCare.Total(1,units,cost,cost));
    }
    // A limited amount of graded material (or one spare stone) can precede ordinary maintenance.
    static Route mixed(Supply material,Maintenance.Rule special,int count,Maintenance.Rule base,
                       int max,int damage,int prior,boolean stone){
        if(special==null || count<1 || !special.material().equals(material.id))return null;
        if(stone && count!=1 || count>64)return null;
        var each=special.quote(max,damage,1,prior);
        if(each==null)return null;
        int repaired=(int)Math.min(damage,(long)count*each.restored());
        var bill=WorkshopCare.restore(special,max,repaired,prior);
        if(bill==null || bill.units()!=count)return null;
        var first=new Step(stone?Method.STONE:Method.GRADE,material,count,repaired,0,bill);
        if(repaired==damage)return new Route(first);
        var rest=ordinary(base,max,damage-repaired,prior);
        return rest==null?null:new Route(first,rest);
    }

    private record Path(Path parent,Job job,Route route,int covered,Map<Supply,Integer> used,int critical,int done,int progress,
                        int protectedCost,int missing,int units,long levels){
        Path extend(Job job,Route route,Map<Supply,Integer> stock){
            var next=new HashMap<>(used);
            int covered=0,scarce=0,lacking=0,count=0;
            long cost=0;
            for(var step:route.steps){
                var key=step.material;
                int free=stock.getOrDefault(key,0)-next.getOrDefault(key,0);
                int taken=Math.min(step.units,free);
                if(!step.fixed() && taken<step.units)return null;
                if(taken>0)next.merge(key,taken,Integer::sum);
                covered+=taken==step.units?step.restored:(int)Math.min(step.restored,(long)taken*step.perUnit);
                lacking+=step.units-taken;
                count+=step.units;
                scarce+=step.protectedCost();
                if(step.bill!=null)cost+=step.bill.levels();
            }
            boolean full=covered==job.damage;
            return new Path(this,job,route,covered,next,critical+(job.critical()&&full?1:0),
                done+(full?1:0),progress+(int)((long)covered*10000/job.damage),protectedCost+scarce,
                missing+lacking,units+count,levels+cost);
        }
    }
    private static final Comparator<Path> BEST=Comparator.comparingInt((Path p)->-p.critical)
        .thenComparingInt(p->-p.done).thenComparingInt(p->-p.progress)
        .thenComparingInt(Path::protectedCost).thenComparingInt(Path::missing)
        .thenComparingInt(Path::units).thenComparingLong(Path::levels);
    static final Comparator<Job> URGENCY=(a,b)->Long.compare((long)a.left()*b.max,(long)b.left()*a.max);

    // Many eligible SG materials may each have dozens of splits. Preserve at least one
    // good offer per candidate before comparing smaller splits. No unconstrained product.
    static List<Route> bounded(List<Route> choices){
        if(choices.size()<=MAX_CHOICES)return choices;
        var order=Comparator.comparingInt((Route r)->-r.restored())
                .thenComparingInt(r->r.steps.stream().mapToInt(Step::units).sum())
                .thenComparingInt(r->r.steps.stream().mapToInt(s->s.bill==null?0:1).sum());
        var groups=new LinkedHashMap<Supply,Route>();
        for(var route:choices){
            var first=route.steps.get(0);
            groups.merge(first.material,route,(a,b)->order.compare(a,b)<=0?a:b);
        }
        var selected=new LinkedHashSet<>(groups.values());
        for(var route:choices){
            if(selected.size()>=MAX_CHOICES)break;
            selected.add(route);
        }
        return selected.stream().limit(MAX_CHOICES).toList();
    }

    record Compare(Plan plain,Plan chosen){}
    static Compare compare(List<Job> jobs,Map<Supply,Integer> stock){
        var standard=new ArrayList<Job>();
        boolean alternate=false;
        for(var job:jobs){
            boolean service=job.choices.stream().anyMatch(route->route.steps.size()==1 && route.steps.get(0).method==Method.INDUSTRY);
            var options=job.choices.stream().filter(route->route.ordinaryOnly(service)).toList();
            alternate|=options.size()!=job.choices.size();
            standard.add(new Job(job.place,job.max,job.damage,options));
        }
        var base=solve(standard,stock);
        if(!alternate || base.ready()==jobs.size())return new Compare(base,base);
        var mixed=solve(jobs,stock);
        // A bounded comparison must not discard a better ordinary plan.
        var rank=Comparator.comparingInt(Plan::safeCount).thenComparingInt(Plan::ready)
            .thenComparingInt(Plan::progress).thenComparingInt(p->-p.rare()).thenComparingInt(p->-p.missing());
        if(rank.compare(mixed,base)>0)return new Compare(base,mixed);
        return new Compare(base,mixed.limited()?new Plan(base.rows,base.needs,true):base);
    }

    static Plan solve(List<Job> jobs,Map<Supply,Integer> raw){
        if(jobs.size()>6)throw new IllegalArgumentException("Only equipped slots");
        var stock=new HashMap<Supply,Integer>();
        raw.forEach((key,n)->stock.put(key,Math.max(0,Math.min(key.kit()?1:2304,n))));
        var stones=new HashSet<Supply>();
        for(var job:jobs)for(var route:job.choices)for(var step:route.steps)
            if(step.method==Method.STONE)stones.add(step.material);
        for(var stone:stones)stock.computeIfPresent(stone,(k,n)->Math.max(0,n-1));
        boolean limited=false;
        var paths=List.of(new Path(null,null,null,0,Map.of(),0,0,0,0,0,0,0));
        for(var job:jobs.stream().sorted(URGENCY).toList()){
            // Equal remaining stock has identical future choices. Keep the better prefix only.
            var next=new LinkedHashMap<Map<Supply,Integer>,Path>();
            var candidates=bounded(job.choices);
            limited|=candidates.size()!=job.choices.size();
            boolean flexible=candidates.stream().noneMatch(r->r.steps.size()==1 && r.steps.get(0).fixed());
            for(var path:paths){
                for(var route:candidates){
                    var candidate=path.extend(job,route,stock);
                    if(candidate!=null)next.merge(candidate.used,candidate,(a,b)->BEST.compare(a,b)<=0?a:b);
                }
                if(flexible){
                    var skip=path.extend(job,new Route(),stock);
                    next.merge(skip.used,skip,(a,b)->BEST.compare(a,b)<=0?a:b);
                }
            }
            limited|=next.size()>WIDTH;
            paths=next.values().stream().sorted(BEST).limit(WIDTH).toList();
        }
        Path best=paths.get(0);
        // Replay just the winning path. Per-slot instructions and totals use exactly the
        // same deductions, including reserved stones and partially funded native repairs.
        var order=new ArrayDeque<Path>();
        for(Path p=best;p.parent!=null;p=p.parent)order.addFirst(p);
        var remaining=new HashMap<>(stock);
        var rows=new ArrayList<Row>();
        var needs=new LinkedHashMap<Supply,Need>();
        for(var path:order){
            var draws=new ArrayList<Draw>();
            for(var step:path.route.steps){
                var key=step.material;
                int free=remaining.getOrDefault(key,0);
                int take=Math.min(step.units,free);
                remaining.put(key,free-take);
                draws.add(new Draw(step,take));
                var prior=needs.getOrDefault(key,new Need(0,0));
                needs.put(key,new Need(prior.units+step.units,prior.allocated+take));
            }
            rows.add(new Row(path.job,path.route,path.covered,List.copyOf(draws)));
        }
        return new Plan(List.copyOf(rows),Collections.unmodifiableMap(needs),limited);
    }
}
