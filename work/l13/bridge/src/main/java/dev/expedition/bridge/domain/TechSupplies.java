package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.util.*;

/** A finite number of draws per new building. Never consumes native loot or encounter RNG. */
public final class TechSupplies {
    private TechSupplies() {}

    public static final String DIMENSION="dimdoors:dungeon_pockets";
    private static final String WDA="dungeons_arise:";
    private static final Map<String,Set<String>> TABLES=Map.of(
            WDA+"merchant_campsite",Set.of("tent","supply"),
            WDA+"monastery",Set.of("bridges","barrels"),
            WDA+"thornborn_towers",Set.of("barrels","rooms","top_rooms"));
    // Strict pilot allowlist. The pack may change weights but never lower a material's floor.
    private static final Map<String,Integer> FLOOR=Map.ofEntries(
            Map.entry("create:zinc_ingot",1),Map.entry("immersiveengineering:coal_coke",1),
            Map.entry("create:cogwheel",1),Map.entry("immersiveengineering:wire_copper",1),
            Map.entry("create:iron_sheet",2),Map.entry("immersiveengineering:ingot_aluminum",2),
            Map.entry("create:brass_ingot",3),Map.entry("immersiveengineering:component_iron",3),
            Map.entry("create:brass_sheet",3),Map.entry("immersiveengineering:plate_steel",3),
            Map.entry("create:electron_tube",4),Map.entry("immersiveengineering:component_steel",4),
            Map.entry("create:sturdy_sheet",5),Map.entry("immersiveengineering:plate_electrum",5));

    public static boolean eligible(String target,String table) {
        if(target==null || table==null || !TABLES.containsKey(target))return false;
        String name=target.substring(WDA.length());
        String prefix=WDA+"chests/"+name+"/"+name+"_";
        return table.startsWith(prefix) && TABLES.get(target).contains(table.substring(prefix.length()));
    }

    public static boolean accepts(String item,int count,int tier) {
        int floor=FLOOR.getOrDefault(item,6);
        return tier>=floor && tier<=5 && count>=1 && count<=(floor>=3?1:3);
    }

    public record Site(int x,int y,int z,String table) {}
    public record Award(Site site,String item,int count) {}
    private record Option(String item,int count,int weight) {}

    // A coordinate is one physical source, even if several template pieces reported it.
    static List<Site> ordered(Collection<Site> candidates, java.util.function.Predicate<Site> eligible) {
        var sites=candidates.stream().filter(eligible).distinct().sorted(Comparator.comparingInt(Site::x)
                .thenComparingInt(Site::y).thenComparingInt(Site::z)).toList();
        for(int i=1;i<sites.size();i++){
            var a=sites.get(i-1);var b=sites.get(i);
            if(a.x()==b.x() && a.y()==b.y() && a.z()==b.z())return List.of();
        }
        return sites;
    }

    public static final class Rules {
        private final Map<String,List<Integer>> limits;
        private final List<List<Option>> pools;
        private Rules(Map<String,List<Integer>> limits,List<List<Option>> pools) {
            this.limits=Map.copyOf(limits);
            this.pools=List.copyOf(pools);
        }

        public int cap(String target,int tier) {
            return limits.containsKey(target) && tier>=1 && tier<=5?limits.get(target).get(tier-1):0;
        }

        public List<Award> plan(String target,int tier,long seed,Collection<Site> candidates) {
            int cap=cap(target,tier);
            if(cap==0)return List.of();
            var sites=new ArrayList<>(ordered(candidates,s->eligible(target,s.table())));
            var rng=new SplittableRandom(seed ^ 0x53c2b6a6097f17e9L ^ target.hashCode() ^ ((long)tier<<48));
            var options=new ArrayList<>(pools.get(tier-1));
            var result=new ArrayList<Award>();
            while(result.size()<cap && !sites.isEmpty() && !options.isEmpty()) {
                var site=sites.remove(rng.nextInt(sites.size()));
                int roll=rng.nextInt(options.stream().mapToInt(Option::weight).sum());
                int selected=0;
                while(roll>=options.get(selected).weight()) {
                    roll-=options.get(selected).weight();
                    selected++;
                }
                var choice=options.get(selected);
                result.add(new Award(site,choice.item(),choice.count()));
                // Even disconnected towers share one high-value bonus limit.
                if(FLOOR.get(choice.item())>=4)options.removeIf(o->FLOOR.get(o.item())>=4);
            }
            return List.copyOf(result);
        }
    }

    public static Rules read(JsonObject root) {
        if(!root.keySet().equals(Set.of("schema","limits","tiers")))
            throw new IllegalArgumentException("Invalid tech supply schema");
        number(root.get("schema"),1,1);
        var limits=new HashMap<String,List<Integer>>();
        for(var entry:root.getAsJsonObject("limits").entrySet()) {
            if(!TABLES.containsKey(entry.getKey()))throw new IllegalArgumentException("Unreviewed structure");
            var caps=new ArrayList<Integer>();
            for(var value:entry.getValue().getAsJsonArray())caps.add(number(value,0,3));
            if(caps.size()!=5)throw new IllegalArgumentException("Expected five tier limits");
            limits.put(entry.getKey(),List.copyOf(caps));
        }
        var pools=new ArrayList<List<Option>>();
        for(var tier:root.getAsJsonArray("tiers")) {
            var options=new ArrayList<Option>();var seen=new HashSet<String>();
            for(var row:tier.getAsJsonArray()) {
                var obj=row.getAsJsonObject();
                if(!obj.keySet().equals(Set.of("item","count","weight")))throw new IllegalArgumentException("Invalid option");
                String id=obj.getAsJsonPrimitive("item").getAsString();
                int count=number(obj.get("count"),1,3);
                if(!accepts(id,count,pools.size()+1) || !seen.add(id))
                    throw new IllegalArgumentException("Unreviewed, over-tier or duplicate option: "+id);
                options.add(new Option(id,count,number(obj.get("weight"),1,10000)));
            }
            if(options.isEmpty())throw new IllegalArgumentException("Empty tech supply tier");
            pools.add(List.copyOf(options));
        }
        if(pools.size()!=5)throw new IllegalArgumentException("Expected five tech supply tiers");
        return new Rules(limits,pools);
    }

    static int number(JsonElement value,int min,int max) {
        if(value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Expected numeric field");
        int n;
        try {n=value.getAsBigDecimal().intValueExact();}
        catch(ArithmeticException invalid) {throw new IllegalArgumentException("Expected integer field",invalid);}
        if(n<min || n>max)throw new IllegalArgumentException("Tech supply value out of range");
        return n;
    }
}
