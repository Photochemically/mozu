package dev.expedition.bridge.domain;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.BuildingBudget.Usage;
import java.util.*;

/** A sub-limit of the existing physical budget. Never reserves credit from earlier awards. */
public final class HarvestBudget {
    private HarvestBudget() {}
    public static final int MAX_SOURCES=65536;
    public enum Family { COPPER, FUEL, LIBRARY, OBSERVE }
    public enum Kind {
        COPPER_BLOCK("waxed_cut_copper",9),
        WAXED_COPPER_BLOCK("waxed_cut_copper",9),
        EXPOSED_COPPER("waxed_exposed_cut_copper",9),
        WAXED_EXPOSED_COPPER("waxed_exposed_cut_copper",9),
        WEATHERED_COPPER("waxed_weathered_cut_copper",9),
        WAXED_WEATHERED_COPPER("waxed_weathered_cut_copper",9),
        OXIDIZED_COPPER("waxed_oxidized_cut_copper",9),
        WAXED_OXIDIZED_COPPER("waxed_oxidized_cut_copper",9),
        // Nine raw copper, each with the potential to produce two ingots via the IE arc furnace.
        RAW_COPPER_BLOCK("waxed_cut_copper",18),
        COPPER_ORE("stone",40),
        DEEPSLATE_COPPER_ORE("deepslate",40),
        COAL_BLOCK(Family.FUEL,"blackstone",9),
        COAL_ORE(Family.FUEL,"stone",4),
        DEEPSLATE_COAL_ORE(Family.FUEL,"deepslate",4),
        BOOKSHELF(Family.LIBRARY,"expedition_bridge:archive_shelf",3),
        // These have gameplay functions or unresolved downstream uses. Never quote or replace them.
        QUARTZ_BLOCK, NETHER_QUARTZ_ORE, LAPIS_BLOCK, LAPIS_ORE, DEEPSLATE_LAPIS_ORE,
        AMETHYST_BLOCK, AMETHYST_CLUSTER, BUDDING_AMETHYST,
        SMALL_AMETHYST_BUD, MEDIUM_AMETHYST_BUD, LARGE_AMETHYST_BUD, GLOWSTONE, SEA_LANTERN, HAY_BLOCK;

        public final Family family;
        public final String id, replacement, product;
        public final int count, cost36;
        Kind() {
            id="minecraft:"+name().toLowerCase(Locale.ROOT);
            family=Family.OBSERVE;
            replacement=product=null;
            count=0;
            cost36=-1;
        }
        public boolean watch(){return family==Family.OBSERVE;}
        Kind(String replacement,int count){this(Family.COPPER,replacement,count);}
        Kind(Family family,String replacement,int count) {
            this.family=family;
            this.count=count;
            this.id="minecraft:"+name().toLowerCase(Locale.ROOT);
            this.replacement=replacement.contains(":")?replacement:"minecraft:"+replacement;
            product=switch(family){
                case COPPER -> "minecraft:copper_ingot";
                case FUEL -> "minecraft:coal";
                case LIBRARY -> "minecraft:book";
                case OBSERVE -> throw new IllegalArgumentException("No survey price");
            };
            cost36=BuildingBudget.quote(5,product,0,false,null,true).charge(count).units();
            int points=switch(family){case COPPER -> 3; case FUEL -> 2; case LIBRARY -> 1; case OBSERVE -> throw new IllegalArgumentException();};
            // Books cost one point each. The vanilla enchanted-book limit is unrelated.
            if(cost36!=points*BuildingBudget.UNIT*count)throw new IllegalStateException("Harvest price drift "+id);
        }
    }

    public static int percent(JsonObject json) {
        if(!json.keySet().equals(Set.of("schema","max_percent")))
            throw new IllegalArgumentException("Invalid harvest profile");
        TechSupplies.number(json.get("schema"),1,1);
        return TechSupplies.number(json.get("max_percent"),1,50);
    }

    public record Share(Kind kind,int sources,int kept,boolean settle) {
        public Share {
            if(sources<=0 || kept<0 || kept>sources || (!settle && kept>0) || (kind.watch() && settle))
                throw new IllegalArgumentException("Invalid harvest share");
        }
        public int replaced(){return settle?sources-kept:0;}
        public int debit36(){return settle?kept*kind.cost36:0;}
        // One selection per equal interval, rather than the first row of a large room.
        public boolean keep(int index) {
            if(index<0 || index>=sources)throw new IllegalArgumentException("Invalid harvest slot");
            return settle && ((long)(index+1)*kept+sources/2)/sources!=((long)index*kept+sources/2)/sources;
        }
    }
    public record Plan(int ceiling36,int count,Usage debit,List<Share> shares) {
        public Plan {shares=List.copyOf(shares);}
    }

    public static Plan plan(Map<Kind,Integer> counts,boolean settle,int percent,int total36,int available36) {
        if(total36<0 || total36>720*BuildingBudget.UNIT || available36<0 || available36>total36
                || percent<1 || percent>50)throw new IllegalArgumentException("Invalid harvest balance");
        int count=0;
        for(var entry:counts.entrySet()) {
            int n=entry.getValue();
            if(entry.getKey()==null || n<=0 || n>MAX_SOURCES-count)
                throw new IllegalArgumentException("Invalid harvest quantity");
            count+=n;
        }
        int ceiling=Math.min(total36*percent/100,available36);
        var kept=new EnumMap<Kind,Integer>(Kind.class);
        int[] spent=new int[Family.values().length];
        int paid=0;
        // Equalize paid points across families. An expensive source wins ties only if it fits.
        // Bound by the available credit, never by the number of shelves in a template.
        while(settle) {
            Kind best=null;
            for(var k:Kind.values()) {
                if(k.watch() || kept.getOrDefault(k,0)>=counts.getOrDefault(k,0) || k.cost36>ceiling-paid)continue;
                if(best==null || spent[k.family.ordinal()]<spent[best.family.ordinal()]
                        || (spent[k.family.ordinal()]==spent[best.family.ordinal()] && k.cost36>best.cost36))best=k;
            }
            if(best==null)break;
            kept.merge(best,1,Integer::sum);
            spent[best.family.ordinal()]+=best.cost36;
            paid+=best.cost36;
        }
        var result=new ArrayList<Share>();
        for(var k:Kind.values())if(counts.containsKey(k))
            result.add(new Share(k,counts.get(k),kept.getOrDefault(k,0),settle && !k.watch()));
        return new Plan(ceiling,count,new Usage(paid,0,0,0,0,0,0,0,0),result);
    }
}
