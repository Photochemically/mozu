package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.DepotRules.MC;

/** An advisory, single-player bill. Bottled intermediates stay in their original bottles.
 * The two plant routes start with water and never assume an existing potion can be decanted. */
final class BrewPlan {
    private BrewPlan(){}
    static final String WATER=MC+"water",AWKWARD=MC+"awkward",BOTTLE=MC+"glass_bottle",
        WART=MC+"nether_wart",FUEL=MC+"blaze_powder",DUST=MC+"redstone";
    static int read(JsonElement data){
        var rules=Catalog.entries(data,"brewing");
        require(rules.size()==1,"One brewing rule");
        var row=rules.get(0).getAsJsonObject();
        Catalog.fields(row,"batch");
        return Catalog.integer(row,"batch",4);
    }

    enum Medicine {
        MINE(FieldRation.MINE,3600,9600),DIVE(FieldRation.DIVE,3600,9600),
        RUIN(FieldRation.RUIN,3600,9600),PATH(FieldRation.PATH,1800,4800),
        SWIFT("迅捷","sugar","swiftness","speed",3600,9600),
        HIDE("隐身","fermented_spider_eye","invisibility","invisibility",3600,9600),
        HEAL("治疗","glistering_melon_slice","healing","instant_health",1,1);
        final String title,ingredient,id,effect;
        final int normal,enhanced;
        final FieldRation ration;
        Medicine(FieldRation r,int normal,int enhanced){
            title=r.label;ingredient=r.hand;id=effect=r.effect;
            this.normal=normal;this.enhanced=enhanced;ration=r;
        }
        Medicine(String title,String ingredient,String id,String effect,int normal,int enhanced){
            this.title=title;this.ingredient=MC+ingredient;this.id=MC+id;this.effect=MC+effect;
            this.normal=normal;this.enhanced=enhanced;ration=null;
        }
        String key(){return name().toLowerCase(Locale.ROOT);}
        String upgraded(){return MC+(this==HEAL?"strong_":"long_")+id.substring(MC.length());}
        String modifier(){return this==HEAL?MC+"glowstone_dust":DUST;}
        String label(boolean plus){
            if(this==HEAL)return title+(plus?" II":" I");
            return title+" "+(plus?enhanced:normal)/20+" 秒";
        }
        boolean matches(String potion,String actual,int ticks,int amp){
            if(!effect.equals(actual))return false;
            if(id.equals(potion))return normal==ticks && amp==0;
            return upgraded().equals(potion) && enhanced==ticks && amp==(this==HEAL?1:0);
        }
    }

    // Ordinary and upgraded bottles include decorated but drinkable stock. Only clean bases may be brewed.
    record Stock(int meals,int ordinary,int upgraded,int clean,int awkward,int water){
        Stock {
            for(int v:new int[]{meals,ordinary,upgraded,clean,awkward,water})require(v>=0 && v<=41*64,"Invalid stock");
            require(clean<=ordinary,"More bases than bottles");
        }
        int available(boolean plus){return upgraded+(plus?0:meals+ordinary);}
    }
    record Step(String from,String ingredient,String to,int volume,int runs){}
    record Bill(int need,int waterBottles,int newBottles,int batches,int surplus,List<Step> steps,Map<String,Integer> demand){
        int operations(){return steps.stream().mapToInt(Step::runs).sum();}
        int waterMB(){return batches*1000;}
    }
    private static int up(int n,int size){return (n+size-1)/size;}
    private static void add(Map<String,Integer> map,String id,int n){
        if(n>0)map.merge(id,n,Integer::sum);
    }
    private static void addStep(List<Step> steps,String from,String ingredient,String to,int count,boolean plant){
        if(count>0)steps.add(new Step(from,ingredient,to,count,up(count,plant?4:3)));
    }
    static Bill plan(Medicine med,Stock s,int goal,boolean plus,boolean plant){
        require(goal>=1 && goal<=8,"Invalid brewing goal");
        int need=Math.max(0,goal-s.available(plus));
        int batches=plant?up(need,4):0;
        int produced=plant?batches*4:need;
        int bases=produced-(plant || !plus?0:Math.min(need,s.clean));
        int fresh=plant?bases:Math.max(0,bases-s.awkward);
        int filled=plant?0:Math.min(fresh,s.water);
        int bottles=plant?need:fresh-filled;
        var steps=new ArrayList<Step>();
        addStep(steps,WATER,WART,AWKWARD,fresh,plant);
        // Night vision already packed for the mine stays reserved. Only convert a fresh batch.
        if(med==Medicine.HIDE){
            addStep(steps,AWKWARD,Medicine.MINE.ingredient,Medicine.MINE.id,bases,plant);
            addStep(steps,Medicine.MINE.id,med.ingredient,med.id,bases,plant);
        }else addStep(steps,AWKWARD,med.ingredient,med.id,bases,plant);
        if(plus)addStep(steps,med.id,med.modifier(),med.upgraded(),produced,plant);
        var bill=new LinkedHashMap<String,Integer>();
        add(bill,BOTTLE,bottles);
        for(var step:steps)add(bill,step.ingredient,step.runs);
        if(!plant)add(bill,FUEL,up(steps.stream().mapToInt(Step::runs).sum(),20));
        return new Bill(need,filled,bottles,batches,(produced-need)*250,List.copyOf(steps),Collections.unmodifiableMap(bill));
    }

    // Only expand a missing item if its known workbench recipe was verified. Make cream before
    // allocating fuel so its blaze powder cannot pay for a second operation.
    enum Part {
        BUCKET("bucket",1,3,"iron_ingot","iron_ingot","iron_ingot"),
        BOTTLES("glass_bottle",3,3,"glass","glass","glass"),
        CARROT("golden_carrot",1,3,"gold_nugget","gold_nugget","gold_nugget","gold_nugget","carrot",
            "gold_nugget","gold_nugget","gold_nugget","gold_nugget"),
        MELON("glistering_melon_slice",1,3,"gold_nugget","gold_nugget","gold_nugget","gold_nugget","melon_slice",
            "gold_nugget","gold_nugget","gold_nugget","gold_nugget"),
        CREAM("magma_cream",1,0,"blaze_powder","slime_ball"),
        EYE("fermented_spider_eye",1,0,"spider_eye","brown_mushroom","sugar"),
        SUGAR("sugar",1,0,"sugar_cane"),
        POWDER("blaze_powder",2,0,"blaze_rod");
        final String product,recipe;
        final int yield,width;
        final List<String> inputs;
        Part(String id,int amount,int width,String... input){
            product=MC+id;recipe=id.equals("sugar")?MC+"sugar_from_sugar_cane":product;
            yield=amount;this.width=width;
            inputs=Arrays.stream(input).map(s->MC+s).toList();
        }
    }
    // An optional supply route only. It cannot eliminate the material deficit until the crop is harvested.
    record Harvest(int runs,int extra){}
    static Harvest harvest(int missing,int yield){
        require(missing>=0 && missing<=64 && yield>0 && yield<=64,"Invalid harvest");
        int runs=up(missing,yield);
        return new Harvest(runs,runs*yield-missing);
    }
    // One independent stand kit. No water, potion NBT or pocket inventory is credited to the barrel.
    static void starter(StationPlan plan,Set<Part> active){
        var row=plan.row(StationPlan.Job.SHOP);
        row.title=DepotTask.Purpose.BREW.title;
        row.targets.put(BOTTLE,3);
        row.targets.put(WART,2);
        row.targets.put(FUEL,1);
        row.notes.add("三瓶共用一份下界疣，另一份留种。空台另备一份燃料，水和药效主料另取。");
        row.gap(WART,plan.draw(row,WART,2));
        for(var part:List.of(Part.BOTTLES,Part.POWDER)){
            int lack=plan.draw(row,part.product,row.targets.get(part.product));
            if(lack==0)continue;
            if(!active.contains(part)){
                row.gap(part.product,lack);
                continue;
            }
            String raw=part.inputs.get(0);
            int due=plan.draw(row,raw,part.inputs.size());
            row.gap(raw,due);
            if(due==0)row.make("工作台手作",part.product,part.yield,part.yield-lack);
        }
    }
    record Materials(Map<String,Integer> take,Map<String,Integer> missing,Map<String,Integer> make,Map<String,Integer> extra){}
    static Materials materials(Bill bill,Map<String,Integer> raw,Set<Part> routes){
        var demand=new LinkedHashMap<>(bill.demand);
        var taken=new LinkedHashMap<String,Integer>();
        var made=new LinkedHashMap<String,Integer>();
        var extra=new LinkedHashMap<String,Integer>();
        for(var part:Part.values()){
            if(!routes.contains(part))continue;
            int count=demand.getOrDefault(part.product,0);
            if(count==0)continue;
            demand.remove(part.product);
            int used=Math.min(count,raw.getOrDefault(part.product,0));
            add(taken,part.product,used);
            int runs=up(count-used,part.yield);
            add(made,part.product,part.yield*runs);
            add(extra,part.product,part.yield*runs-count+used);
            for(String id:part.inputs)add(demand,id,runs);
        }
        var missing=new LinkedHashMap<String,Integer>();
        demand.forEach((key,need)->{
            int use=Math.min(need,raw.getOrDefault(key,0));
            add(taken,key,use);
            add(missing,key,need-use);
        });
        return new Materials(Map.copyOf(taken),Map.copyOf(missing),Map.copyOf(made),Map.copyOf(extra));
    }
}
