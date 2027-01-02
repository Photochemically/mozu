package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import java.util.function.BiConsumer;
import static dev.expedition.exchange.DepotTask.Purpose;
import static dev.expedition.exchange.StationPlan.*;

/** A bounded, immutable list, carried by the chat links. No global order queue or remote inventory. */
record BatchPlan(List<DepotTask> tasks){
    static final int LIMIT=4;
    static int read(JsonElement data){
        var entries=Catalog.entries(data,"batches");
        Catalog.require(entries.size()==1,"Expected one batch rule");
        var rule=entries.get(0).getAsJsonObject();
        Catalog.fields(rule,"limit");
        int limit=Catalog.integer(rule,"limit",LIMIT);
        Catalog.require(limit>=2,"At least two tasks");
        return limit;
    }
    BatchPlan {
        tasks=List.copyOf(tasks);
        if(tasks.size()>LIMIT)throw new IllegalArgumentException("清单最多四项。");
        var seen=EnumSet.noneOf(Purpose.class);
        for(var task:tasks)if(!seen.add(task.purpose()))throw new IllegalArgumentException("重复任务。订单可直接选择两单。");
        if(seen.contains(Purpose.COAST) && tasks.stream().anyMatch(t->t.trip().mode()==FieldKits.Mode.DIVE))
            throw new IllegalArgumentException("潜水清单已含沿海行粮。请选择备餐或潜水。");
        if(seen.contains(Purpose.ROOM) && !Collections.disjoint(seen,List.of(Purpose.BED,Purpose.CARPET,Purpose.FRAME,Purpose.CANDLE)))
            throw new IllegalArgumentException("新屋已含床、地毯、展示框和蜡烛。请选整套或单件。");
    }
    boolean accepts(String address){
        return !tasks.isEmpty() && tasks.stream().allMatch(t->t.purpose().job.covers(address));
    }
    Set<Job> jobs(){
        var receivers=EnumSet.noneOf(Job.class);
        for(var t:tasks)receivers.add(t.purpose().job);
        return receivers;
    }
    BatchPlan first(int index){
        var list=new ArrayList<>(tasks);
        list.add(0,list.remove(index));
        return new BatchPlan(list);
    }
    BatchPlan remove(int index){
        var list=new ArrayList<>(tasks);
        list.remove(index);
        return new BatchPlan(list);
    }
    BatchPlan set(DepotTask task){
        var list=new ArrayList<>(tasks);
        for(int i=0;i<list.size();i++)if(list.get(i).purpose()==task.purpose()){
            list.set(i,task);
            return new BatchPlan(list);
        }
        list.add(task);
        return new BatchPlan(list);
    }
    static String token(DepotTask task){
        if(task.purpose()==Purpose.TRIP)return task.trip().key().replace(' ','.');
        var kind=task.purpose();
        String key=kind.command.substring(kind.command.lastIndexOf(' ')+1);
        return key+(task.rounds()==2?".2":task.colour().isEmpty()?"":"."+task.colour());
    }
    String text(){return String.join(" ",tasks.stream().map(BatchPlan::token).toList());}
    static DepotTask parseOne(String word){
        for(var mode:FieldKits.Mode.values()){
            if(word.equals(mode.key()) || word.equals(mode.key()+".long"))
                return DepotTask.travel(new StationTrip(mode,word.endsWith(".long")));
        }
        int dot=word.indexOf('.');
        String id=dot<0?word:word.substring(0,dot);
        String arg=dot<0?"":word.substring(dot+1);
        for(var kind:Purpose.values())if(kind!=Purpose.TRIP && token(new DepotTask(kind)).equals(id)){
            if(dot<0)return new DepotTask(kind);
            if(kind.order() && arg.equals("2"))return new DepotTask(kind,2,"",StationTrip.AUTO);
            if(kind.coloured() && DepotTask.COLOURS.contains(arg))return new DepotTask(kind,1,arg,StationTrip.AUTO);
        }
        throw new IllegalArgumentException("任务、数量或颜色不正确。请从清单选择。");
    }
    static BatchPlan parse(String text,int limit){
        if(limit<2 || limit>LIMIT || text.length()>96 || text.isBlank())throw new IllegalArgumentException("清单为空或过长。");
        var parts=text.strip().split(" +");
        if(parts.length>limit)throw new IllegalArgumentException("清单最多 "+limit+" 项。");
        return new BatchPlan(Arrays.stream(parts).map(BatchPlan::parseOne).toList());
    }

    record Line(DepotTask task,StationPlan plan,Map<String,Integer> loose,Map<String,Integer> boxed){
        Row row(){return plan.rows.get(0);}
    }
    record Overlap(int index,String title,String id,int amount){}
    record Bill(List<Line> lines,Map<String,Integer> remaining){
        // Explain an existing shortage, never promise that a reordering can complete the recipe.
        // Dedicated parcels, prior return holds and speculative outputs cannot be redirected.
        List<Overlap> earlier(int index){
            var row=lines.get(index).row();
            if(index==0 || row.missing.isEmpty())return List.of();
            var open=new LinkedHashMap<>(row.missing);
            row.alternative.forEach((id,n)->open.merge(id,n,Math::max));
            var overlaps=new ArrayList<Overlap>();
            for(int i=0;i<index;i++){
                var line=lines.get(i);
                var other=line.row();
                var prior=new LinkedHashMap<>(line.loose());
                if(row.firstPiece!=null || row.job==Job.TRIP){
                    add(prior,other.inBag);
                    if(other.fromFreeBag)add(prior,other.packing.ingredients());
                }
                for(var entry:prior.entrySet()){
                    var id=entry.getKey();
                    int n=Math.min(open.getOrDefault(id,0),entry.getValue());
                    if(n==0)continue;
                    overlaps.add(new Overlap(i,other.title,id,n));
                    subtract(open,id,n);
                }
            }
            return List.copyOf(overlaps);
        }
        BatchPlan resolved(){return new BatchPlan(lines.stream().map(Line::task).toList());}
        Map<String,Integer> needs(boolean raw){
            var totals=new LinkedHashMap<String,Integer>();
            for(var line:lines){
                var r=line.row();
                add(totals,raw?TaskStock.difference(r.missing,r.replaces):r.missing);
                if(raw)add(totals,r.alternative);
            }
            return totals;
        }
        Map<String,Integer> held(){
            var total=new LinkedHashMap<String,Integer>();
            for(var line:lines)add(total,line.loose());
            return total;
        }
        // Private copy. Later requests see the reduced bag, actual occupied slots and remaining batch cap.
        Map<String,Integer> topUp(List<DepotRules.Good> goods,List<RefillPlan.Cell> cells,int cap,boolean raw){
            if(cap<1 || cap>64 || cells.size()!=54)throw new IllegalArgumentException();
            var stage=new ArrayList<>(cells);
            var keep=StationPlan.protection(lines.stream().map(Line::row).toList());
            var moved=new LinkedHashMap<String,Integer>();
            for(var line:lines){
                if(cap==0)break;
                var receipt=line.plan().topUp(goods,stage,cap,raw,keep);
                add(moved,receipt.moved());
                for(var edit:receipt.edits())stage.set(edit.slot(),edit.after());
                cap-=receipt.delivered();
            }
            return moved;
        }
    }
    private static void add(Map<String,Integer> target,Map<String,Integer> from){
        from.forEach((id,n)->target.merge(id,n,Integer::sum));
    }
    private static void subtract(Map<String,Integer> stock,String id,int n){
        if(n==0)return;
        int left=stock.getOrDefault(id,0)-n;
        if(left<0)throw new IllegalStateException("Stock exhausted");
        if(left==0)stock.remove(id);else stock.put(id,left);
    }
    // Sealed goods stay exclusive to the literal receiver, even when two tasks use identical material.
    // Allocate these first, then debit shared loose stock. Never inject a recipe's projected surplus.
    Bill run(Map<String,Integer> loose,Map<Job,Map<String,Integer>> dedicated,BiConsumer<DepotTask,StationPlan> compute){
        if(tasks.isEmpty())throw new IllegalArgumentException();
        var free=new LinkedHashMap<>(loose);
        var boxes=new EnumMap<Job,Map<String,Integer>>(Job.class);
        dedicated.forEach((job,items)->boxes.put(job,new TreeMap<>(items)));
        var floor=new HashMap<String,Integer>();
        var personal=new HashMap<String,Integer>();
        var lines=new ArrayList<Line>();
        for(var task:tasks){
            var job=task.purpose().job;
            var reserved=boxes.computeIfAbsent(job,k->new TreeMap<>());
            var local=new LinkedHashMap<>(reserved);
            add(local,free);
            var plan=StationPlan.batch(local,floor);
            if(task.purpose().coloured() && task.colour().isEmpty())
                task=new DepotTask(task.purpose(),1,task.palette(plan),StationTrip.AUTO);
            plan.usedEarlier=Map.copyOf(personal);
            compute.accept(task,plan);
            if(plan.rows.size()!=1 || plan.rows.get(0).job!=job)throw new IllegalStateException("Wrong task");
            var row=plan.rows.get(0);
            add(personal,row.inBag);
            if(row.job==Job.TRIP && row.fromFreeBag)add(personal,row.packing.ingredients());
            var shared=new LinkedHashMap<String,Integer>();
            var assigned=new LinkedHashMap<String,Integer>();
            for(var e:row.held.entrySet()){
                String id=e.getKey();
                int boxed=Math.min(e.getValue(),reserved.getOrDefault(id,0));
                int common=e.getValue()-boxed;
                subtract(reserved,id,boxed);
                subtract(free,id,common);
                if(common>0)shared.put(id,common);
                if(boxed>0)assigned.put(id,boxed);
            }
            // A reserved floor may already be quoted in an earlier shortfall. Never order it twice.
            // Expedition processing SPENDS its bread/berries. It does not fund a later kitchen reserve.
            if(job==Job.KITCHEN || job==Job.FARM)for(var amounts:List.of(row.held,row.missing))
                amounts.forEach((id,n)->{
                    int keep=PasturePlan.keep(id);
                    if(keep>0)floor.put(id,Math.min(keep,floor.getOrDefault(id,0)+n));
                });
            lines.add(new Line(task,plan,Collections.unmodifiableMap(shared),Collections.unmodifiableMap(assigned)));
        }
        return new Bill(List.copyOf(lines),Collections.unmodifiableMap(free));
    }
}
