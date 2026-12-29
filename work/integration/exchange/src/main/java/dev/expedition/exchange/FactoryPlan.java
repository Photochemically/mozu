package dev.expedition.exchange;

import java.util.*;

/** A bounded, demand-driven bill of materials. One ordinary stock pool per alternative.
 * Process consumers before their suppliers, especially before splitting brass into copper and zinc. */
final class FactoryPlan {
    static final String IE="immersiveengineering:", C="create:", V="minecraft:";
    static final String TUBE=C+"electron_tube", VACUUM=IE+"electron_tube", ADV=IE+"component_electronic_adv";
    static final String POLISHED=C+"polished_rose_quartz", ROSE=C+"rose_quartz", WHISK=C+"whisk";
    static final String BRASS=C+"brass_ingot", WIRE=IE+"wire_copper", ALLOY=C+"andesite_alloy";
    static final String IRON_BITS=V+"iron_nugget", TIMBER="#stripped", GLASS="#forge:glass";
    static final List<String> CASINGS=List.of(C+"andesite_casing",C+"brass_casing",C+"copper_casing");
    static final List<String> METALS=List.of("gold","iron","brass","copper","nickel","steel","aluminum","electrum","lead","constantan");
    static String plate(String metal){return "#forge:plates/"+metal;}
    static String ingot(String metal){
        return switch(metal){
            case "gold","iron","copper" -> V+metal+"_ingot";
            case "brass","zinc" -> C+metal+"_ingot";
            default -> IE+"ingot_"+metal;
        };
    }
    static String sheet(String metal){
        return switch(metal){
            case "gold" -> C+"golden_sheet";
            case "iron","brass","copper" -> C+metal+"_sheet";
            default -> IE+"plate_"+metal;
        };
    }
    static List<String> scrap(String metal){
        return switch(metal){
            case "iron","gold" -> List.of(V+metal+"_nugget");
            case "brass" -> List.of(C+"brass_nugget");
            case "copper" -> List.of(C+"copper_nugget",IE+"nugget_copper");
            default -> List.of(IE+"nugget_"+metal);
        };
    }
    static boolean component(String id){
        return MachinePlan.ALL.containsKey(id) || WirePlan.ASSEMBLIES.contains(id) || WirePlan.metal(id)!=null || CASINGS.contains(id) || List.of(TUBE,VACUUM,ADV,WHISK,POLISHED,ROSE,WIRE,BRASS).contains(id)
            || METALS.stream().anyMatch(m->plate(m).equals(id) || sheet(m).equals(id) || (IE+"plate_"+m).equals(id));
    }
    record Input(String item,int amount){
        Input{if(item.isBlank() || amount<1 || amount>64)throw new IllegalArgumentException("feed");}
    }
    record Method(String label,int energy,int ticks){
        Method(String label){this(label,0,0);}
        Method{if(label.isBlank() || energy<0 || ticks<0 || energy>0 && ticks==0)throw new IllegalArgumentException("machine");}
        String cost(int runs){
            if(label.equals(WirePlan.HAND))return "剪线钳 · 基础磨损 "+runs+" 点";
            return label+(ticks==0?"":" "+LineCost.draw(runs,energy,ticks)+" FE / "+(long)ticks*runs+" 配方刻");
        }
    }
    record Rule(int output,List<Input> inputs,List<Method> ways){
        Rule{
            inputs=List.copyOf(inputs);
            ways=List.copyOf(ways);
            if(output<1 || output>64 || inputs.isEmpty() || ways.isEmpty())throw new IllegalArgumentException("recipe");
        }
    }
    record Batch(String product,Rule rule,int runs,int spare){}
    record Stock(int need,int used){int missing(){return need-used;}}
    record Bill(List<Batch> jobs,Map<String,Stock> raw,Map<String,Integer> consumed){
        // Split an already settled plan. Quoting the sections independently would lose shared batches.
        List<List<Batch>> sections(){
            var pages=new ArrayList<List<Batch>>();
            for(int i=0;i<jobs.size();i+=3)pages.add(List.copyOf(jobs.subList(i,Math.min(i+3,jobs.size()))));
            return List.copyOf(pages);
        }
    }
    interface Routes {
        Rule standard(String id);
        Rule alternate(String id,String feed);
        boolean accepts(String key,String id);
    }
    record Supply(Rule offer,int limit){
        Supply{if(limit<1 || limit>64)throw new IllegalArgumentException("stock limit");}
    }
    enum Variant { NORMAL, HAND, MECHANICAL, BELTS, CRAFTER, WORKBENCH, GRAINS }
    private final Variant variant;
    private final Routes routes;
    private final Map<String,Supply> supplies;
    private final Map<String,Integer> left=new TreeMap<>(),demand=new LinkedHashMap<>(),used=new LinkedHashMap<>();
    private final Map<String,Stock> raw=new LinkedHashMap<>();
    private final List<Batch> jobs=new ArrayList<>();
    private FactoryPlan(Routes routes,Map<String,Supply> supplies,Variant variant){
        this.variant=variant;
        this.routes=routes;
        this.supplies=supplies;
    }

    private int take(String key,int count){
        int remaining=count;
        for(var e:left.entrySet()){
            if(remaining==0)break;
            if(e.getValue()<1 || !(key.equals(e.getKey()) || key.startsWith("#") && routes.accepts(key,e.getKey())))continue;
            int n=Math.min(e.getValue(),remaining);
            e.setValue(e.getValue()-n);
            used.merge(e.getKey(),n,Integer::sum);
            remaining-=n;
        }
        return remaining;
    }
    private void make(String key,int amount,Rule recipe){
        int n=1+(amount-1)/recipe.output();
        jobs.add(new Batch(key,recipe,n,n*recipe.output()-amount));
        for(var input:recipe.inputs())
            demand.merge(input.item(),Math.multiplyExact(n,input.amount()),Math::addExact);
    }
    private void expand(String key,boolean bulk,String metal){
        Integer count=demand.remove(key);
        if(count==null)return;
        int remaining=take(key,count);
        if(remaining==0)return;
        // Each supplier targets only one key. Charge complete orders up to one restock,
        // reserve the fee and grain before scheduling presses on the balance.
        var partner=supplies.get(key);
        if(partner!=null){
            int ordered=Math.min(remaining,partner.limit()*partner.offer().output());
            make(key,ordered,partner.offer());
            remaining-=ordered;
            if(remaining==0)return;
        }
        var device=MachinePlan.ALL.get(key);
        if(device!=null){
            String choice=variant==Variant.WORKBENCH && device.mechanical()?MachinePlan.TABLE:
                variant==Variant.CRAFTER && device.mechanical()?MachinePlan.CRAFTER:
                variant==Variant.GRAINS && device.mechanical()?MachinePlan.GRAIN:
                variant==Variant.BELTS && key.equals(MachinePlan.BELT)?WirePlan.FABRIC:null;
            if(choice!=null){
                var option=routes.alternate(key,choice);
                if(option!=null){make(key,remaining,option);return;}
            }
        }
        // A blueprint order is a separate comparison. No hypothetical leftover tubes in stock.
        if(bulk && (key.equals(TUBE) || key.equals(WHISK))){
            Rule recipe=routes.alternate(key,IRON_BITS);
            if(recipe!=null){make(key,remaining,recipe);return;}
        }
        // Do not combine different nugget IDs into a single press slot, even for a common tag.
        if(metal!=null)for(String grain:scrap(metal)){
            int free=left.getOrDefault(grain,0)-demand.getOrDefault(grain,0);
            int batches=Math.min(remaining,Math.max(0,free)/9);
            if(batches==0)continue;
            var r=routes.alternate(key,grain);
            if(r==null || r.output()!=1 || !r.inputs().equals(List.of(new Input(grain,9))))continue;
            make(key,batches,r);
            remaining-=batches;
            if(remaining==0)return;
        }
        if(key.equals(WirePlan.BASIC) && variant==Variant.MECHANICAL){
            var recipe=routes.alternate(key,TUBE);
            if(recipe!=null){make(key,remaining,recipe);return;}
        }
        String wire=WirePlan.metal(key);
        if(wire!=null){
            if(variant==Variant.HAND){
                var scissors=routes.alternate(key,WirePlan.CUTTER);
                if(scissors!=null){make(key,remaining,scissors);return;}
            }
            String sheet=plate(wire);
            var saw=routes.alternate(key,sheet);
            if(saw!=null && saw.output()==2 && saw.inputs().equals(List.of(new Input(sheet,1)))){
                int free=left.entrySet().stream().filter(e->routes.accepts(sheet,e.getKey()))
                    .mapToInt(e->Math.max(0,e.getValue()-demand.getOrDefault(e.getKey(),0))).sum()-demand.getOrDefault(sheet,0);
                int sawn=(int)Math.min(remaining,2L*Math.max(0,free));
                if(sawn>0)make(key,sawn,saw);
                remaining-=sawn;
                if(remaining==0)return;
            }
            for(String grain:scrap(wire)){
                int free=left.getOrDefault(grain,0)-demand.getOrDefault(grain,0);
                int drawn=Math.min(remaining,2*(Math.max(0,free)/9));
                if(drawn==0)continue;
                var die=routes.alternate(key,grain);
                if(die==null || die.output()!=2 || !die.inputs().equals(List.of(new Input(grain,9))))continue;
                make(key,drawn,die);
                remaining-=drawn;
                if(remaining==0)return;
            }
        }
        var normal=routes.standard(key);
        if(normal==null)raw.put(key,new Stock(remaining,0));
        else make(key,remaining,normal);
    }

    static Bill plan(Map<String,Integer> requested,Map<String,Integer> stock,Routes routes,boolean bulk){
        return plan(requested,stock,routes,bulk,Map.of());
    }
    static Bill plan(Map<String,Integer> requested,Map<String,Integer> stock,Routes routes,boolean bulk,
                     Map<String,Supply> supplies){
        return plan(requested,stock,routes,bulk,supplies,Variant.NORMAL);
    }
    static Bill plan(Map<String,Integer> requested,Map<String,Integer> stock,Routes routes,boolean bulk,
                     Map<String,Supply> supplies,Variant variant){
        var p=new FactoryPlan(routes,supplies,variant);
        requested.forEach((id,n)->{
            if(n<1 || n>16384 || id.isBlank())throw new IllegalArgumentException("demand");
            p.demand.put(id,n);
        });
        stock.forEach((id,n)->{
            if(n<0 || id.startsWith("#"))throw new IllegalArgumentException("stock");
            if(n>0)p.left.put(id,n);
        });
        for(String id:PlantPlan.ORDER)if(p.demand.containsKey(id))p.expand(id,false,null);
        for(String id:MachinePlan.ORDER)if(p.demand.containsKey(id))p.expand(id,false,null);
        for(String id:WirePlan.ASSEMBLIES)p.expand(id,false,null);
        p.expand(ADV,false,null);
        for(String id:CASINGS)p.expand(id,false,null);
        for(String id:List.of(TUBE,WHISK,VACUUM,POLISHED,ROSE))p.expand(id,bulk,null);
        for(String m:WirePlan.METALS)p.expand(WirePlan.wire(m),false,null);
        for(String m:METALS){
            p.expand(sheet(m),false,m);
            if(!sheet(m).equals(IE+"plate_"+m))p.expand(IE+"plate_"+m,false,m);
            p.expand(plate(m),false,m);
        }
        p.expand(BRASS,false,null);
        // Pay exact raw materials before spending the same stack on a more permissive tag.
        for(var e:p.demand.entrySet().stream().sorted(Comparator.comparing(x->x.getKey().startsWith("#"))).toList()){
            int n=e.getValue();
            p.raw.put(e.getKey(),new Stock(n,n-p.take(e.getKey(),n)));
        }
        Collections.reverse(p.jobs);
        return new Bill(List.copyOf(p.jobs),Collections.unmodifiableMap(p.raw),Map.copyOf(p.used));
    }
}
