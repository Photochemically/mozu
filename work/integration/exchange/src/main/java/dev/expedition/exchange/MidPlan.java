package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidRecipe.*;

/** A snapshot for one reader. Mutually exclusive branches quote the same stock, never add their totals. */
final class MidPlan {
    private MidPlan(){}
    enum Way {
        BASE("基地","mid_processing","materials"), INDUSTRY("工业","assembly","tube","component"),
        ARCANA("神秘","arcana","pearl","table"), TRIP("远征","provision","cloth","casing","ration");
        final String title,goal;
        final Set<String> criteria;
        Way(String title,String goal,String... keys){
            this.title=title;this.goal=goal;criteria=Set.of(keys);
        }
        String key(){return name().toLowerCase(Locale.ROOT);}
        boolean matches(List<List<String>> groups){
            return groups.size()==criteria.size() && groups.stream().allMatch(g->g.size()==1)
                    && groups.stream().map(g->g.get(0)).collect(java.util.stream.Collectors.toSet()).equals(criteria);
        }
    }
    record Meal(FieldRation food,FieldRation.Route route){}
    record Stock(Map<String,Integer> items,int biggestFabric,Set<String> devices,
                 Set<MidRecipe> methods,List<Meal> meals,Set<FieldRation> edible,Map<String,WorkFloor.Site> sites,StudyCare care) {
        Stock(Map<String,Integer> items,int biggestFabric,Set<String> devices,Set<MidRecipe> methods,
              List<Meal> meals,Set<FieldRation> edible,Map<String,WorkFloor.Site> sites){
            this(items,biggestFabric,devices,methods,meals,edible,sites,StudyCare.NONE);
        }
        Stock(Map<String,Integer> items,int biggestFabric,Set<String> devices,Set<MidRecipe> methods,
              List<Meal> meals,Set<FieldRation> edible){
            this(items,biggestFabric,devices,methods,meals,edible,Map.of());
        }
        Stock {
            sites=Map.copyOf(sites);
            items=Map.copyOf(items);
            devices=Set.copyOf(devices);
            methods=Set.copyOf(methods);
            meals=List.copyOf(meals);
            edible=Set.copyOf(edible);
        }
        int count(String key){return items.getOrDefault(key,0);}
        boolean has(String key){return count(key)>0;}
        boolean owns(String key){return has(key)||care.urgent().containsKey(key);}
        boolean sees(String key){return devices.contains(key);}
    }

    record Job(String product,int runs,String station,Map<String,Integer> bill){}
    record Quote(Way way,List<Job> jobs,Map<String,Integer> total,Map<String,Integer> missing,
                 Set<String> equipment, List<String> notes,FieldRation meal,int earned,int size,WorkFloor.Level setup) {
        boolean done(){return earned==size;}
        boolean blocked(){return setup.compareTo(WorkFloor.Level.VERIFY)>0;}
        boolean prepared(){return missing.isEmpty() && equipment.isEmpty() && !blocked();}
        int units(){return missing.values().stream().mapToInt(Integer::intValue).sum();}
        int gaps(){return missing.size()+equipment.size()+(blocked()&&equipment.isEmpty()?1:0);}
    }

    // Stable ties keep the authored order. Always prefer an earned branch to unnecessary new work.
    static final Comparator<Quote> ORDER=Comparator.<Quote,Boolean>comparing(Quote::done).reversed()
            .thenComparingInt(Quote::gaps)
            // With one remaining obstacle, setting up owned equipment beats fetching another input.
            .thenComparingInt(q->q.missing.isEmpty()&&q.equipment.isEmpty()?0:1)
            .thenComparing(Quote::setup)
            // One missing plate is less of a detour than an unconfirmed machine.
            .thenComparingInt(q->q.units()+2*q.equipment.size())
            .thenComparingInt(q->-q.earned*6/q.size).thenComparingInt(Quote::units)
            .thenComparingInt(q->q.jobs.size());
    static Quote best(List<Quote> quotes){return quotes.stream().min(ORDER).orElseThrow();}

    static Way suggest(List<Quote> quotes){
        var base=quotes.stream().filter(q->q.way==Way.BASE).findFirst().orElseThrow();
        var routes=quotes.stream().filter(q->q.way!=Way.BASE).toList();
        if(routes.isEmpty() || routes.stream().anyMatch(Quote::done))return Way.BASE;
        var route=best(routes);
        if(base.done())return route.way;
        if(base.prepared() || !route.prepared())return Way.BASE;
        // A pearl can consume one of the four fabrics still needed in a single stack.
        if(route.way==Way.ARCANA && route.jobs.stream().anyMatch(j->j.product.equals(PEARL_ID)))return Way.BASE;
        return route.way;
    }

    static List<Quote> options(Way way,Set<String> pending,Stock stock,boolean baseDone,FieldRation target){
        if(!way.criteria.containsAll(pending))throw new IllegalArgumentException("unknown progress");
        var list=new ArrayList<Quote>();
        var start=new Draft(way,stock,pending);
        if(pending.isEmpty())return List.of(start.finish());
        switch(way){
            case BASE -> {
                int need=Math.max(0,4-stock.count(FABRIC_ID));
                if(need==0 && stock.biggestFabric<4)start.notes.add("把分散的稳定织物合为一叠，至少 4 个。");
                for(var cloth:available(stock,need>0,PRESS,FABRIC)){
                    for(var metal:available(stock,!stock.has(DARK),SMELT,NUGGETS)){
                        boolean pile=metal==SMELT&&!stock.has(HEAP);
                        for(var compact:available(stock,pile,PILE,PILE_PRESS)){
                            var plan=start.copy();
                            if(need>0)plan.fabric(cloth,need);
                            if(!stock.has(DARK)){
                                if(compact!=null){
                                    plan.add(compact,1);
                                    plan.intermediate(HEAP);
                                }
                                plan.make(metal,DARK,1);
                                if(metal==SMELT)plan.notes.add("高炉另备燃料，清单只计原料。");
                            }
                            list.add(plan.finish());
                        }
                    }
                }
            }
            case INDUSTRY -> {
                if(start.need("tube",TUBE_ID))start.make(TUBE,TUBE_ID,1);
                boolean part=start.need("component",IRON_ID,STEEL_ID);
                for(var method:available(stock,part,IRON_PART,STEEL_PART,AUTO_IRON,AUTO_STEEL,BLUE_IRON,BLUE_STEEL,SCRAP_IRON,SCRAP_STEEL)){
                    var plan=start.copy();
                    if(part){
                        if(method!=null&&method.station.equals(BLUEPRINT)&&!stock.sees(PRINT)
                                &&stock.sees(WORKBENCH)&&stock.methods.contains(PRINT_KIT)){
                            var kit=plan.copy();
                            kit.add(PRINT_KIT,1);
                            kit.make(method,IRON_ID,1);
                            kit.equipment.remove(PRINT);
                            kit.notes.add("先查装配台内有无制作组件蓝图。自制只计一张，另留铜锭做零件。");
                            list.add(kit.finish());
                        }
                        plan.make(method,IRON_ID,1);
                        if((method==AUTO_IRON || method==AUTO_STEEL)&&!stock.sites.containsKey(CRAFTER))
                            plan.notes.add("动力合成按 3×2 图样摆放，另核合成器数量、空位和朝向。");
                    }
                    list.add(plan.finish());
                }
            }
            case ARCANA -> {
                boolean pearl=start.need("pearl",PEARL_ID);
                if(pearl && stock.methods.contains(PEARL)){
                    start.ensureLoom();
                    if(!baseDone)start.notes.add("先拿齐 4 个稳定织物和暗金属锭，确认成熟产线后再取其中 1 个织珍珠。");
                    if(!stock.has(FABRIC_ID) && stock.methods.contains(FABRIC)){
                        start.add(FABRIC,1);
                        start.intermediate(FABRIC_ID);
                    }
                    start.add(PEARL,1);
                }else if(pearl)start.obtain(PEARL_ID,1);
                boolean table=start.need("table",CUTTER,SALVAGE);
                for(var method:available(stock,table,TABLE,SALVAGER)){
                    var plan=start.copy();
                    if(table){
                        plan.make(method,CUTTER,1);
                        plan.notes.add("宝石切割台和回收台只需一座。工具只按普通新品估算。");
                    }
                    list.add(plan.finish());
                }
            }
            case TRIP -> {
                if(start.need("cloth",CLOTH_ID))start.make(CLOTH,CLOTH_ID,1);
                boolean casing=start.need("casing",CASING);
                for(var method:available(stock,casing,LOG,WOOD)){
                    var plan=start.copy();
                    if(casing)plan.make(method,CASING,1);
                    if(!pending.contains("ration")){
                        list.add(plan.finish());
                        continue;
                    }
                    boolean found=false;
                    for(var food:FieldRation.values()){
                        if((target!=null && food!=target) || !stock.edible.contains(food))continue;
                        if(stock.has(food.item)){
                            var held=plan.copy();
                            held.meal=food;
                            list.add(held.finish());
                            found=true;
                            continue;
                        }
                        for(var option:stock.meals){
                            if(option.food!=food)continue;
                            var cook=plan.copy();
                            cook.meal=food;
                            boolean mix=option.route==FieldRation.Route.MIX;
                            cook.job(food.item,1,mix?MIX_LINE:HAND,food.ingredients(option.route));
                            if(mix)cook.notes.add("加热搅拌一批出 2 份，只需吃 1 份。");
                            list.add(cook.finish());
                            found=true;
                        }
                    }
                    if(!found){
                        plan.notes.add("未核到可用行粮或制作方式，先检查行粮模块和配方。");
                        plan.equipment.add("有效行粮");
                        list.add(plan.finish());
                    }
                }
            }
        }
        return list.stream().sorted(ORDER).toList();
    }

    // Combine exactly one optional branch with the common line. Four fabrics are a possession
    // check, not a fee. The first pearl uses one of them after the advancement fires.
    static Quote joint(Quote common,Quote branch,Stock stock){
        if(common.way!=Way.BASE || branch.way==Way.BASE)throw new IllegalArgumentException("one common line and one branch");
        if(common.done())return branch;
        var p=new Draft(branch.way,stock,Set.of());
        p.jobs.addAll(common.jobs);
        p.bill.putAll(common.total);
        p.equipment.addAll(common.equipment);
        p.equipment.addAll(branch.equipment);
        p.notes.addAll(common.notes);
        p.meal=branch.meal;
        var bill=new LinkedHashMap<>(branch.total);
        boolean loomPlanned=common.jobs.stream().anyMatch(job->job.product.equals(LOOM));
        for(var job:branch.jobs){
            boolean staged=job.product.equals(FABRIC_ID) || (loomPlanned && (job.product.equals(LOOM) || job.product.equals(BLACK)));
            if(!staged){p.jobs.add(job);continue;}
            job.bill.forEach((key,n)->bill.computeIfPresent(key,(k,v)->v-n));
        }
        if(branch.jobs.stream().anyMatch(job->job.product.equals(PEARL_ID)))bill.remove(FABRIC_ID);
        bill.forEach((key,n)->p.bill.merge(key,n,Integer::sum));
        for(String note:branch.notes)if(!p.notes.contains(note))p.notes.add(note);
        var both=p.finish();
        return new Quote(branch.way,both.jobs,both.total,both.missing,both.equipment,both.notes,both.meal,
                common.earned+branch.earned,common.size+branch.size,both.setup);
    }

    static Quote together(List<Quote> common,List<Quote> branch,Stock stock){
        return common.stream().flatMap(c->branch.stream().map(b->joint(c,b,stock))).min(ORDER).orElseThrow();
    }

    // Choose one joint bill. Never sum three independent suggestions for the same player.
    static Quote closest(Map<Way,List<Quote>> plans,Stock stock){
        var common=plans.get(Way.BASE);
        return Arrays.stream(Way.values()).filter(way->way!=Way.BASE && plans.containsKey(way))
                .map(way->together(common,plans.get(way),stock)).min(ORDER).orElseThrow();
    }

    // One empty option means "already finished" or "obtain the product", never a free recipe.
    private static List<MidRecipe> available(Stock stock,boolean needed,MidRecipe... methods){
        var options=Arrays.stream(methods).filter(stock.methods::contains).toList();
        return !needed || options.isEmpty()?Collections.singletonList(null):options;
    }

    private static final class Draft {
        final Way way;
        final Stock stock;
        final Set<String> pending;
        final List<Job> jobs=new ArrayList<>();
        final Map<String,Integer> bill=new LinkedHashMap<>();
        final Set<String> equipment=new LinkedHashSet<>();
        final List<String> notes=new ArrayList<>();
        FieldRation meal;
        boolean loom;
        Draft(Way way,Stock stock,Set<String> pending){
            this.way=way;this.stock=stock;this.pending=pending;
        }
        Draft copy(){
            var draft=new Draft(way,stock,pending);
            draft.jobs.addAll(jobs);draft.bill.putAll(bill);draft.equipment.addAll(equipment);
            draft.notes.addAll(notes);draft.loom=loom;
            return draft;
        }
        boolean need(String key,String... choices){
            return pending.contains(key)&&Arrays.stream(choices).noneMatch(stock::owns);
        }
        void fabric(MidRecipe method,int n){
            if(method==FABRIC)ensureLoom();
            make(method,FABRIC_ID,n);
        }
        void ensureLoom(){
            if(loom || stock.sees(LOOM))return;
            if(stock.methods.contains(LOOM_KIT)){
                if(!stock.has(BLACK) && stock.methods.contains(DYE)){
                    add(DYE,1);
                    intermediate(BLACK);
                }
                add(LOOM_KIT,1);
                notes.add("未见维度门织机，含一次建机用料。已有织机可走近再查。");
                loom=true;
            }else equipment.add(LOOM);
        }
        void intermediate(String item){
            // The immediately following operation spends this staged unit, not another inventory item.
            bill.merge(item,-1,Integer::sum);
        }
        void obtain(String item,int n){
            bill.merge(item,n,Integer::sum);
            notes.add("未核到对应配方，按直接取得成品计算。");
        }
        void make(MidRecipe method,String product,int n){
            if(method==null || !stock.methods.contains(method))obtain(product,n);
            else add(method,n);
        }
        void add(MidRecipe method,int n){job(method.product,n,method.station,method.cells);}
        void device(String id){
            if(!stock.sees(id))equipment.add(id);
        }
        void job(String product,int n,String station,List<String> cells){
            var inputs=new LinkedHashMap<String,Integer>();
            for(String cell:cells)if(!cell.isEmpty())inputs.merge(cell,n,Integer::sum);
            inputs.forEach((k,v)->bill.merge(k,v,Integer::sum));
            jobs.add(new Job(product,n,station,Collections.unmodifiableMap(inputs)));
            switch(station){
                case HAND -> {}
                case LOOM -> { if(!loom)device(LOOM); }
                case PRESS_LINE -> { device(RAM);device(BASIN); }
                case MIX_LINE -> { device(MIXER);device(BASIN); }
                case BLUEPRINT -> { device(WORKBENCH);device(PRINT); }
                default -> device(station);
            }
        }
        Quote finish(){
            // Fiber used by a meal also fits the cloth recipe. Reserve the exact meal input first.
            var total=new LinkedHashMap<>(bill);
            total.values().removeIf(i->i==0);
            var missing=new LinkedHashMap<String,Integer>();
            total.forEach((id,n)->{
                if(n<0)throw new IllegalStateException("unspent intermediate");
                int have=stock.count(id);
                if(id.equals(HEMP))have+=Math.max(0,stock.count(FieldRation.WRAP)-total.getOrDefault(FieldRation.WRAP,0));
                if(n>have)missing.put(id,n-have);
            });
            var size=way.criteria.size();
            return new Quote(way,List.copyOf(jobs),Collections.unmodifiableMap(total),Collections.unmodifiableMap(missing),
                    Collections.unmodifiableSet(equipment),List.copyOf(notes),meal,size-pending.size(),size,MidWorkshop.setup(stock,jobs));
        }
    }
}
