package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.DepotRules.MC;
import static dev.expedition.exchange.FieldRation.DIVE;
import static dev.expedition.exchange.MarketGoods.FISH;

/** A single shore run. Physical provisions have already been counted, new meals are never credited as stock. */
final class CoastPlan {
    private CoastPlan(){}
    static final String COD=MC+"cod", SALMON=MC+"salmon", COOKED_COD=MC+"cooked_cod", COOKED_SALMON=MC+"cooked_salmon";
    static final String KELP=MC+"kelp", DRY=MC+"dried_kelp", BLOCK=MC+"dried_kelp_block", BERRY=MC+"sweet_berries";
    static final Set<String> LIVE=Set.of(COD+"_bucket",SALMON+"_bucket",FISH+"_bucket",MC+"tropical_fish_bucket");
    static final Set<String> IMPORTS=Set.of(DIVE.food,DIVE.basin,FieldRation.WRAP);
    static final int COD_MIN=3, BUCKET_MIN=2, LEAVES=2;
    static boolean read(JsonElement data){
        var rows=entries(data,"coast");
        require(rows.size()==1,"Expected one coast policy");
        var r=rows.get(0).getAsJsonObject();
        fields(r,"cod","bucket","kelp");
        require(integer(r,"cod",15)==COD_MIN && integer(r,"bucket",3)==BUCKET_MIN &&
            integer(r,"kelp",8)==LEAVES,"Unexpected coast terms");
        return true;
    }
    record Routes(boolean cod,boolean salmon,boolean smokeCod,boolean smokeSalmon,boolean smokeKelp,
                  boolean split,boolean hand,boolean mix){
        Routes local(){return new Routes(cod,salmon,smokeCod,smokeSalmon,smokeKelp,split,false,false);}
    }
    record Request(int target,int packed,Routes routes){
        Request{
            require(target>=1 && target<=32 && packed>=0,"Invalid coast target");
        }
        int need(){return Math.max(0,target-packed);}
        Plan plan(Map<String,Integer> stock){
            var p=new Plan(stock);
            int n=need();
            if(n==0)return p;
            require(routes.cod || routes.salmon,"No verified shore recipe");
            // Only switch to an existing recipe for complete batches already on hand.
            var prior=Departure.cook(new FieldRation.Stock(0,p.have(DIVE.food),p.have(FISH),p.have(DIVE.basin),
                routes.hand,routes.mix),p.have(FieldRation.WRAP),n);
            p.pairs=prior.mix();
            p.hand=prior.hand();
            p.take(DIVE.basin,p.pairs);
            p.take(DIVE.food,prior.total());
            p.take(FieldRation.WRAP,p.pairs);
            n=Math.max(p.hand,n-2*p.pairs);
            p.need(FISH,n);
            p.need(FieldRation.WRAP,n);
            n-=p.hand;
            if(n==0)return p;
            p.need(BERRY,n);
            int fish=n;
            if(routes.cod)fish-=p.take(COOKED_COD,fish);
            if(routes.salmon)fish-=p.take(COOKED_SALMON,fish);
            if(routes.cod && routes.smokeCod)fish-=p.process(COD,fish);
            if(routes.salmon && routes.smokeSalmon)fish-=p.process(SALMON,fish);
            if(fish>0)p.missing.put(routes.cod?COOKED_COD:COOKED_SALMON,fish);
            p.cod=p.used(COOKED_COD)+p.used(COD)+(routes.cod?fish:0);
            p.salmon=n-p.cod;
            int leaves=n*LEAVES;
            leaves-=p.take(DRY,leaves);
            if(routes.split && leaves>0){
                int count=p.process(BLOCK,(leaves+8)/9);
                p.spare=Math.max(0,count*9-leaves);
                leaves=Math.max(0,leaves-count*9);
            }
            if(routes.smokeKelp && leaves>0){
                p.seed=p.take(KELP,1);
                leaves-=p.process(KELP,leaves);
            }
            if(leaves>0)p.missing.put(DRY,leaves);
            return p;
        }
    }
    // Once the old recipes have claimed their costs, fit complete local runs BEFORE any conditional fluid run.
    // At most four travellers, eight meals each. No inventory-size search or cross-player mutation.
    static Plan ready(Routes routes,Map<String,Integer> stock,int gap){
        var none=new Plan(stock);
        if(gap<=0 || routes==null || !routes.cod && !routes.salmon)return none;
        int fish=(routes.cod?none.have(COOKED_COD)+(routes.smokeCod?none.have(COD):0):0)
            +(routes.salmon?none.have(COOKED_SALMON)+(routes.smokeSalmon?none.have(SALMON):0):0);
        int leaves=none.have(DRY)+(routes.split?9*none.have(BLOCK):0)
            +(routes.smokeKelp?Math.max(0,none.have(KELP)-1):0);
        int n=Math.min(gap,Math.min(fish,leaves/LEAVES));
        for(var key:List.of(BERRY,FISH,FieldRation.WRAP))n=Math.min(n,none.have(key));
        if(n==0)return none;
        var plan=new Request(n,0,routes.local()).plan(stock);
        require(plan.missing.isEmpty(),"Incomplete seafood batch");
        return plan;
    }
    static void kitchen(StationPlan station,Routes recipes,int target){
        var row=station.row(StationPlan.Job.KITCHEN);
        row.title=DepotTask.Purpose.COAST.title;
        row.targets.put(DIVE.item,target);
        int needed=station.draw(row,DIVE.item,target);
        if(needed==0)return;
        if(!recipes.cod && !recipes.salmon){
            row.gap(DIVE.item,needed);
            row.notes.add("沿海配方未核实，只列成品缺口。");
            return;
        }
        var batch=new Request(needed,0,recipes.local()).plan(station.remaining());
        batch.held.forEach((id,n)->station.hold(row,id,n));
        batch.missing.forEach(row::gap);
        row.notes.add("只备本桶的沿海配方，按补齐后计。"+batch.instructions()+"。");
        if(recipes.cod && recipes.salmon && batch.missing.containsKey(COOKED_COD))
            row.notes.add("缺的熟鳕鱼可用等量熟鲑鱼替代。");
        batch.processes(row);
        row.make("加热搅拌",DIVE.item,needed,0);
    }
    static final class Plan {
        private final Map<String,Integer> stock;
        final Map<String,Integer> held=new LinkedHashMap<>(),missing=new LinkedHashMap<>(),convert=new LinkedHashMap<>();
        int pairs,hand,cod,salmon,seed,spare;
        Plan(Map<String,Integer> stock){this.stock=Map.copyOf(stock);}
        int used(String key){return held.getOrDefault(key,0);}
        int have(String key){return stock.getOrDefault(key,0)-used(key);}
        private int take(String key,int n){
            int m=Math.min(have(key),n);
            if(m>0)held.merge(key,m,Integer::sum);
            return m;
        }
        private void need(String key,int n){
            int gap=n-take(key,n);
            if(gap>0)missing.put(key,gap);
        }
        private int process(String key,int n){
            int count=take(key,n);
            if(count>0)convert.put(key,count);
            return count;
        }
        int local(){return cod+salmon;}
        void processes(StationPlan.Row row){
            row.make("烟熏",COOKED_COD,used(COD),0);
            row.make("烟熏",COOKED_SALMON,used(SALMON),0);
            row.make("烟熏",DRY,convert.getOrDefault(KELP,0),0);
            row.make("拆块",DRY,9*used(BLOCK),spare);
        }
        String instructions(){
            var steps=new StringJoiner("，");
            if(pairs>0)steps.add("贪食鱼之眼加热搅拌 "+pairs+" 批（每批两包）");
            if(hand>0)steps.add("巧克力浆果手作 "+hand+" 包");
            if(cod>0)steps.add("熟鳕鱼加热搅拌 "+cod+" 包");
            if(salmon>0)steps.add("熟鲑鱼加热搅拌 "+salmon+" 包");
            if(seed>0)steps.add("海带留种一株");
            if(spare>0)steps.add("拆块后余干海带 "+spare+" 片");
            return steps.toString();
        }
    }
}
