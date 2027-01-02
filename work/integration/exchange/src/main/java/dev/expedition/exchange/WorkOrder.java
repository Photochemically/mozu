package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.ForgeGuide.*;
import static dev.expedition.exchange.MasterGoods.*;

/** One feasible batch against allocated, physical inputs only. Never forward simulated output. */
final class WorkOrder {
    final WorkFloor floor;
    private Set<String> pending=Set.of();
    private boolean tracked;
    private Map<String,Integer> urgent=Map.of(),routine=Map.of();
    private boolean limited;
    void priority(StudyCare care){
        urgent=care.urgent();
        limited=care.limited();
    }
    void study(StudyRoute.Budget budget,StudyRoute.Cost cost){
        urgent=budget.urgent();
        limited=budget.partial();
        routine=cost.tradeoff();
    }
    void explain(net.minecraft.server.level.ServerPlayer player){
        StudyView.care(player,urgent,routine,limited);
    }
    void track(Set<String> goals){pending=Set.copyOf(goals);tracked=true;}
    boolean registered(){return tracked && pending.isEmpty();}
    Set<String> pending(){return pending;}
    private final List<Action> candidates=new ArrayList<>();
    WorkOrder(WorkFloor floor){this.floor=floor;}
    record Action(String product,int units,int batches,int planned,Map<String,Integer> inputs,Map<String,Integer> gap,
                  Site site,String note,int priority){
        boolean held(){return site==null;}
        String quantity(){
            if(held())return "";
            if(planned<=1)return " ×"+units;
            return " · 每批 "+units+" 件 · 计划 "+planned+" 批，现料够 "+batches+" 批";
        }
        int state(){return held()?-1:gap.isEmpty()?site.level().ordinal():10;}
        int shortfall(){return gap.values().stream().mapToInt(Integer::intValue).sum();}
    }
    // Stable order breaks remaining ties in favor of the first step in the approved plan.
    private static final Comparator<Action> ORDER=Comparator.comparingInt(Action::state)
            .thenComparingInt(s->s.gap.size()).thenComparingInt(Action::shortfall)
            .thenComparingInt(s->s.held()?0:s.site.level().ordinal())
            .thenComparingInt(Action::priority).thenComparingInt(s->s.held()?0:s.site.distance());
    Action best(){
        var processed=new HashSet<String>();
        for(var a:candidates)if(!a.held())processed.add(a.product);
        // Point at an earlier raw shortage instead of telling the player to buy a planned intermediate.
        return candidates.stream().filter(a->Collections.disjoint(processed,a.gap.keySet()))
                .min(ORDER).orElse(null);
    }
    // Rank the two optional study branches. An explicit target never goes through this comparison.
    static int progress(Action a){
        if(a==null || !a.gap.isEmpty())return 4;
        if(a.held())return 0;
        return switch(a.site.level()){
            case READY -> 1;
            case VERIFY -> 2;
            default -> 3;
        };
    }
    void sheet(int powder){
        add(SHEET,1,1,Map.of(POWDER,1),Map.of(POWDER,powder),floor.site(Tool.FILL),
                "可自行制板，取成品前重查缺口",2);
    }
    private void add(String id,int units,int runs,Map<String,Integer> needs,Map<String,Integer> stock,
                     Site station,String note,int priority){
        var gap=new TreeMap<String,Integer>();
        int max=runs;
        for(var e:needs.entrySet()){
            int have=stock.getOrDefault(e.getKey(),0);
            int count=e.getValue();
            if(count>have)gap.put(e.getKey(),count-have);
            max=Math.min(max,have/count);
        }
        candidates.add(new Action(id,units,max,runs,SourceBill.positive(needs),SourceBill.positive(gap),station,note,priority));
    }
    private void batch(ForgeSupply.Step step,int runs,Map<String,Integer> stock,List<String> machines,int priority){
        var needs=new TreeMap<String,Integer>();
        for(var f:step.feeds())needs.merge(f.id(),f.count(),Integer::sum);
        for(var label:machines)add(step.product(),step.yield(),runs,needs,stock,floor.site(Tool.machine(label)),"",priority);
    }
    void smelt(SourceBill.Metal metal,int runs,int n,boolean oven,boolean blast){
        if(runs<=0 || n<=0)return;
        var one=Map.of(metal.raw(),1);
        var stock=Map.of(metal.raw(),n);
        if(oven)add(metal.ingot(),1,runs,one,stock,floor.site(Tool.SMELT),"",2);
        if(blast)add(metal.ingot(),1,runs,one,stock,floor.site(Tool.BLAST),"",2);
    }
    void register(String id){
        candidates.add(new Action(id,1,0,0,Map.of(),Map.of(),null,"先拿入背包登记，再继续加工",0));
    }
    void research(MasterPlan.Plan plan){
        new TreeSet<>(plan.held()).forEach(this::register);
        var stock=new TreeMap<String,Integer>();
        plan.input().forEach((id,n)->stock.put(id,n-plan.missing().getOrDefault(id,0)));
        for(var step:plan.steps()){
            var method=step.recipe();
            if(method==null){
                for(var spec:ForgeSupply.STEPS)if(spec.product().equals(step.product()))
                    batch(spec,1,stock,List.of(step.station().split("或")),3);
                continue;
            }
            var needs=new TreeMap<String,Integer>();
            for(String id:method.cells)if(!id.isEmpty())needs.merge(id,1,Integer::sum);
            String note=plan.shareFiber() && method.product.equals(FIBER)?"成品先拿到背包登记":"";
            add(step.product(),method.units,step.units()/method.units,needs,stock,floor.site(Tool.craft(method)),note,3);
        }
    }
    void forge(ForgePlan.Plan plan,ForgeSupply.Allocation allocation){
        var stock=new TreeMap<>(allocation.used());
        // Intermediate inputs may also belong to final equipment, special grids or maintenance.
        plan.use().forEach((id,u)->stock.computeIfPresent(id,(k,n)->Math.max(0,n-u.required())));
        for(var b:allocation.estimate().batches())
            batch(b.step(),b.runs(),stock,b.machines().stream().map(ForgeSupply.Machine::label).toList(),1);
        var free=new HashMap<String,Integer>();
        plan.use().forEach((id,u)->free.put(id,Math.max(0,u.stock()-u.care()-u.buffer()-u.extra())));
        for(var part:PARTS){
            String chosen=plan.choices().get(part);
            if(chosen==null)continue;
            add(part.item(),1,1,Map.of(INGOT,part.cost(),chosen,1),free,floor.site(Tool.TABLE),
                    chosen.equals(part.spare())?"只用多余法石，保留首枚":"",0);
        }
    }
    void side(String product,Map<String,Integer> grid){
        add(product,1,1,grid,grid,floor.site(Tool.TABLE),"附加目标",1);
    }
}
