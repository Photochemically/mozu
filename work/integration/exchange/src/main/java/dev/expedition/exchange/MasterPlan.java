package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MasterCraft.*;
import static dev.expedition.exchange.MidGoods.*;

/** Sum shared consumables first. Advancement checks require seeing a product, not spending it twice. */
final class MasterPlan {
    private MasterPlan(){}
    record Stock(Map<String,Integer> items,Set<MasterCraft> methods,Set<String> devices,
                 Map<String,String> alloys,boolean protect,Set<String> kept){
        Stock(Map<String,Integer> items,Set<MasterCraft> methods,Set<String> devices,Map<String,String> alloys,boolean protect){
            this(items,methods,devices,alloys,protect,Set.of());
        }
        Stock {
            kept=Set.copyOf(kept);
            items=Map.copyOf(items);methods=Set.copyOf(methods);devices=Set.copyOf(devices);alloys=Map.copyOf(alloys);
        }
        int count(String key){return items.getOrDefault(key,0);}
        MidReserve reserve(){return protect?MidReserve.before(count(FABRIC_ID),count(THREAD)):MidReserve.NONE;}
        int free(String id){
            return count(id)-(id.equals(THREAD)?reserve().threads():id.equals(FABRIC_ID)?reserve().fabric():0);
        }
    }
    record Step(String product,int units,String station,MasterCraft recipe){}
    record Plan(Map<String,Integer> input,Map<String,Integer> missing,Set<String> equipment,
                List<Step> steps,Map<String,Integer> leftover,Set<String> pending,Set<String> held,
                Set<String> direct,boolean shareFiber,int lava) {
        boolean done(){return pending.isEmpty();}
        int gaps(){return missing.size()+equipment.size();}
        int units(){return missing.values().stream().mapToInt(Integer::intValue).sum();}
        boolean needs(String id){return input.containsKey(id);}
    }
    static final Comparator<Plan> ORDER=Comparator.<Plan,Boolean>comparing(Plan::done).reversed()
            .thenComparingInt(Plan::gaps).thenComparingInt(p->p.units()+2*p.equipment.size())
            .thenComparingInt(p->p.pending.size()).thenComparingInt(p->p.steps.size())
            .thenComparingInt(p->p.input.values().stream().mapToInt(Integer::intValue).sum());

    // Subtract before classifying the stack into an item tag. Multiple stacks share one reservation.
    static int remaining(Map<String,Integer> blocked,String id,int quantity){
        int n=blocked.getOrDefault(id,0);
        if(n<=0)return quantity;
        blocked.put(id,Math.max(0,n-quantity));
        return Math.max(0,quantity-n);
    }
    static Map<String,String> shared(Set<String> pending,Set<String> planned){
        var out=new TreeMap<String,String>();
        for(var key:pending)for(var product:GOALS.get(key))if(planned.contains(product)){
            out.put(key,product);
            break;
        }
        return Collections.unmodifiableMap(out);
    }

    private static final class Draft {
        final Stock s;
        final Map<String,Integer> bill=new TreeMap<>(),left=new TreeMap<>();
        final List<Step> steps=new ArrayList<>();
        final Set<String> tools=new TreeSet<>(),held=new TreeSet<>(),direct=new TreeSet<>();
        boolean focus;
        int lava;
        Draft(Stock s){this.s=s;}
        void add(String id,int n){if(n>0)bill.merge(id,n,Integer::sum);}
        void device(String id){if(!s.devices.contains(id))tools.add(id);}
        void craft(MasterCraft recipe,int runs,int need,boolean before){
            for(var key:recipe.cells)if(!key.isEmpty())add(key,runs);
            int produced=recipe.units*runs;
            if(produced>need)left.put(recipe.product,produced-need);
            var step=new Step(recipe.product,produced,recipe.label(),recipe);
            if(before)steps.add(0,step);else steps.add(step);
            if(recipe==STURDY){
                lava=500*runs;device(RAM);device("create:spout");
            }else if(recipe.station.endsWith("搅拌")){
                device(BASIN);device(MIXER);
            }else device(recipe.station);
        }
        void expand(String id,MasterCraft recipe){
            int n=bill.getOrDefault(id,0);
            int need=n-s.free(id);
            if(need<=0 || recipe==null)return;
            bill.remove(id);
            add(id,n-need);
            craft(recipe,(need+recipe.units-1)/recipe.units,need,true);
        }
        void goal(String key,String product,MasterCraft recipe){
            if(recipe!=null){craft(recipe,1,1,false);return;}
            if(GOALS.get("alloy").contains(product) && s.alloys.containsKey(product)){
                var batch=ForgeSupply.STEPS.stream().filter(a->a.product().equals(product)).findFirst().orElseThrow();
                batch.feeds().forEach(f->add(f.id(),f.count()));
                steps.add(new Step(product,1,s.alloys.get(product),null));
            }else if(key.equals("focus") && product.equals(FIBER))focus=true;
            else{add(product,1);direct.add(product);}
        }
        Plan finish(Set<String> pending,MasterCraft fiber){
            boolean shared=focus && bill.containsKey(FIBER);
            if(focus && !shared)add(FIBER,1);
            expand(START,s.methods.contains(SIMPLE)?SIMPLE:null);
            expand(BLANK,s.methods.contains(PRESS)?PRESS:null);
            expand(SLATE,s.methods.contains(SLATES)?SLATES:null);
            expand(FIBER,fiber);
            if(focus && !shared && fiber==null)direct.add(FIBER);
            var gap=new LinkedHashMap<String,Integer>();
            bill.forEach((key,n)->{if(n>s.free(key))gap.put(key,n-s.free(key));});
            return new Plan(Collections.unmodifiableMap(new LinkedHashMap<>(bill)),Collections.unmodifiableMap(gap),
                    Set.copyOf(tools),List.copyOf(steps),Map.copyOf(left),Set.copyOf(pending),Set.copyOf(held),
                    Set.copyOf(direct),shared,lava);
        }
    }
    private record Option(String key,String product,MasterCraft method,boolean held){}
    private static List<Option> options(String key,Stock s){
        var list=new ArrayList<Option>();
        var allowed=GOALS.get(key);
        for(var product:allowed)if(s.count(product)>0||s.kept.contains(product))return List.of(new Option(key,product,null,true));
        for(var product:allowed){
            int count=list.size();
            if(!product.equals(FIBER))for(var m:MasterCraft.values())
                if(m.product.equals(product) && s.methods.contains(m))list.add(new Option(key,product,m,false));
            if(count==list.size())list.add(new Option(key,product,null,false));
        }
        // A missing machine recipe must not make a rare finished item look cheaper than its ingredients.
        boolean supported=list.stream().anyMatch(o->known(o,s));
        if(supported)list.removeIf(o->!known(o,s));
        return list;
    }
    private static boolean known(Option o,Stock s){
        return o.method!=null || s.alloys.containsKey(o.product) ||
                o.product.equals(FIBER) && s.methods.stream().anyMatch(m->m.product.equals(FIBER));
    }
    static List<Plan> choices(Stock s,Set<String> pending){
        if(!GOALS.keySet().containsAll(pending))throw new IllegalArgumentException("unknown master objective");
        var selections=new ArrayList<List<Option>>();
        selections.add(List.of());
        for(var key:new TreeSet<>(pending)){
            var next=new ArrayList<List<Option>>();
            for(var o:options(key,s))for(var previous:selections){
                var row=new ArrayList<>(previous);row.add(o);next.add(row);
            }
            selections=next;
        }
        var fiber=s.methods.stream().filter(m->m.product.equals(FIBER)).sorted().toList();
        var plans=new LinkedHashSet<Plan>();
        for(var selection:selections){
            boolean canUseFiber=selection.stream().anyMatch(o->!o.held && (o.product.equals(FIBER)||o.product.equals(WOVEN)));
            for(var m:canUseFiber && !fiber.isEmpty()?fiber:Collections.<MasterCraft>singletonList(null)){
                var d=new Draft(s);
                for(var o:selection)if(o.held)d.held.add(o.product);else d.goal(o.key,o.product,o.method);
                plans.add(d.finish(pending,m));
            }
        }
        return plans.stream().sorted(ORDER).toList();
    }
}
