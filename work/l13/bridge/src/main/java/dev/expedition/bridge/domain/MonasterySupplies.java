package dev.expedition.bridge.domain;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.TechSupplies.Award;
import dev.expedition.bridge.domain.TechSupplies.Site;
import java.util.*;

/** Version 1 of the monastery pilot. All amounts are in 1/36 point units.
 * An unopened site can never lend its share to a different site. */
public final class MonasterySupplies {
    public static final String TARGET="dungeons_arise:monastery";
    private static final String PREFIX="dungeons_arise:chests/monastery/monastery_";
    static final int UNIT=36;
    // 75th percentiles of native managed value in the pinned sample. Maps never receive bonuses.
    static int nativeReserve(Site site) {
        return UNIT*switch(site.table()) {
            case PREFIX+"map"->17;
            case PREFIX+"bridges"->28;
            case PREFIX+"barrels"->6;
            default->throw new IllegalArgumentException("Unknown monastery source");
        };
    }
    private static final Map<String,Integer> MATERIALS=Map.of(
            "create:brass_sheet",7,"immersiveengineering:plate_steel",10,
            "immersiveengineering:component_iron",12,"create:electron_tube",16,
            "immersiveengineering:component_steel",20,"create:sturdy_sheet",18);
    // The exact managed subset of the two original tables including their village children.
    private static final Map<String,Integer> MANAGED=Map.ofEntries(
            Map.entry("chorus_fruit",4),Map.entry("wet_sponge",8),Map.entry("golden_apple",4),
            Map.entry("golden_carrot",2),Map.entry("emerald",6),Map.entry("coal",2),
            Map.entry("leather_helmet",5),Map.entry("leather_boots",4),Map.entry("leather_leggings",7),
            Map.entry("leather_chestplate",8),Map.entry("crossbow",11),Map.entry("book",1),
            Map.entry("lapis_lazuli",4),Map.entry("gold_ingot",6),Map.entry("slime_ball",2),
            Map.entry("iron_ingot",4));
    private static final Set<String> PRESERVED=Set.of("cod","cooked_cod","cooked_salmon","pufferfish",
            "salmon","tropical_fish","milk_bucket","mushroom_stew","brown_mushroom","red_mushroom",
            "honeycomb","honey_bottle","potato","baked_potato","bread","water_bucket","barrel",
            "wheat_seeds","porkchop","wheat","beef","mutton","rose_bush","blue_orchid","bucket",
            "feather","dandelion","poppy","apple","oak_sapling");

    public static boolean applies(String target,int tier) {
        return TARGET.equals(target) && tier>=3 && tier<=5;
    }
    public static boolean observes(String table) {
        return TechSupplies.eligible(TARGET,table) || (PREFIX+"map").equals(table);
    }
    static int cap(int tier) {
        return UNIT*switch(tier) {case 3->135;case 4->225;case 5->360;default->0;};
    }
    private static int limit(int tier) {
        return switch(tier) {case 3->3;case 4->4;case 5->6;default->0;};
    }
    public static int nativeUnits(String id) {
        if(id==null || !id.startsWith("minecraft:"))return -1;
        String name=id.substring(10);
        if(name.equals("gold_nugget"))return 6*UNIT/9;
        if(name.equals("enchanted_book"))name="book";
        return PRESERVED.contains(name)?0:MANAGED.getOrDefault(name,-1)*UNIT;
    }
    public record Reservation(Award award,int allowance) {
        public int cost(){return MATERIALS.getOrDefault(award.item(),0)*UNIT;}
        public boolean valid(int tier) {
            return applies(TARGET,tier) && TechSupplies.eligible(TARGET,award.site().table())
                    && award.count()==1 && TechSupplies.accepts(award.item(),1,tier)
                    && cost()>0 && nativeReserve(award.site())+cost()<=allowance && allowance<=cap(tier);
        }
        public boolean affordable(int nativeCost){return nativeCost>=0 && nativeCost<=allowance-cost();}
    }

    /** Inspect only slots already filled by vanilla and Forge. An unfamiliar injection cannot be priced at zero. */
    public record Settlement(int slot,int nativeCost,String outcome) {}
    public static Settlement settle(Reservation quote,int size,java.util.function.IntFunction<String> item,
                                    java.util.function.IntUnaryOperator count) {
        int free=-1;
        long cost=0;
        for(int i=0;i<size;i++) {
            int n=count.applyAsInt(i);
            if(n==0){if(free<0)free=i;continue;}
            var id=item.apply(i);
            int price=nativeUnits(id);
            if(n<0 || price<0)return new Settlement(-1,-1,"unpriced "+id);
            cost+=(long)price*n;
            if(cost>Integer.MAX_VALUE)return new Settlement(-1,-1,"overflow");
        }
        if(free<0)return new Settlement(-1,(int)cost,"full");
        if(!quote.affordable((int)cost))return new Settlement(-1,(int)cost,"over-share");
        return new Settlement(free,(int)cost,"ready");
    }

    private record Option(String item,int weight) {}
    private record Tier(int positions,int premiumPercent,List<Option> ordinary,List<Option> premium) {}
    private final Map<Integer,Tier> tiers;

    private MonasterySupplies(Map<Integer,Tier> tiers){this.tiers=Map.copyOf(tiers);}

    public static MonasterySupplies read(JsonObject root) {
        if(!root.keySet().equals(Set.of("schema","tiers")))throw new IllegalArgumentException("Invalid monastery rules");
        TechSupplies.number(root.get("schema"),1,1);
        var rows=root.getAsJsonObject("tiers");
        if(!rows.keySet().equals(Set.of("3","4","5")))throw new IllegalArgumentException("Expected monastery III-V");
        var tiers=new HashMap<Integer,Tier>();
        for(int i=3;i<=5;i++) {
            var row=rows.getAsJsonObject(Integer.toString(i));
            if(!row.keySet().equals(Set.of("positions","premiumPercent","ordinary","premium")))
                throw new IllegalArgumentException("Invalid monastery tier");
            int positions=TechSupplies.number(row.get("positions"),1,limit(i));
            int chance=TechSupplies.number(row.get("premiumPercent"),0,i==3?0:100);
            var ordinary=pool(row.getAsJsonObject("ordinary"),i,false);
            var premium=pool(row.getAsJsonObject("premium"),i,true);
            if(ordinary.isEmpty() || (chance>0 && premium.isEmpty()))throw new IllegalArgumentException("Empty monastery pool");
            tiers.put(i,new Tier(positions,chance,ordinary,premium));
        }
        return new MonasterySupplies(tiers);
    }

    private static List<Option> pool(JsonObject row,int tier,boolean premium) {
        var list=new ArrayList<Option>();
        for(String id:new TreeSet<>(row.keySet())) {
            if(!MATERIALS.containsKey(id) || !TechSupplies.accepts(id,1,tier)
                    || premium==TechSupplies.accepts(id,1,3))
                throw new IllegalArgumentException("Unreviewed monastery material or group: "+id);
            list.add(new Option(id,TechSupplies.number(row.get(id),1,10000)));
        }
        return List.copyOf(list);
    }

    private static String select(List<Option> pool,SplittableRandom random) {
        int roll=random.nextInt(pool.stream().mapToInt(Option::weight).sum());
        for(var o:pool)if((roll-=o.weight())<0)return o.item();
        throw new IllegalStateException("Invalid monastery weights");
    }

    public List<Reservation> plan(int tier,long seed,Collection<Site> candidates) {
        var rules=tiers.get(tier);
        if(rules==null)return List.of();
        var sorted=TechSupplies.ordered(candidates,s->observes(s.table()));
        var bridges=new ArrayList<Site>();var barrels=new ArrayList<Site>();
        long available=cap(tier);
        for(var site:sorted) {
            available-=nativeReserve(site);
            if(site.table().equals(PREFIX+"bridges"))bridges.add(site);
            else if(site.table().equals(PREFIX+"barrels"))barrels.add(site);
        }
        if((bridges.isEmpty() && barrels.isEmpty()) || available<=0)return List.of();
        var rng=new SplittableRandom(seed ^ 0xd6368db601bf3129L ^ ((long)tier<<48));
        boolean premium=rng.nextInt(100)<rules.premiumPercent();
        var reserved=new ArrayList<Reservation>();
        // Prioritise one bridge, then scatter the remainder. Roll exactly once per selected position.
        var order=new ArrayList<Site>();
        if(!bridges.isEmpty())order.add(bridges.remove(rng.nextInt(bridges.size())));
        var rest=new ArrayList<>(barrels);
        rest.addAll(bridges);
        while(order.size()<rules.positions() && !rest.isEmpty())order.add(rest.remove(rng.nextInt(rest.size())));
        // Hold the actual quotes first. Equal division before the draw can lose every position
        // in a larger layout even when there is enough left for one or two whole stacks.
        var funded=new ArrayList<Award>();
        for(int i=0;i<order.size();i++) {
            var site=order.get(i);
            var item=select(i==0 && premium?rules.premium():rules.ordinary(),rng);
            int cost=MATERIALS.get(item)*UNIT;
            if(cost>available)continue;
            funded.add(new Award(site,item,1));
            available-=cost;
        }
        if(funded.isEmpty())return List.of();
        int slack=(int)(available/funded.size());
        for(var award:funded) {
            int allowance=nativeReserve(award.site())+MATERIALS.get(award.item())*UNIT+slack;
            reserved.add(new Reservation(award,allowance));
        }
        return List.copyOf(reserved);
    }
}
