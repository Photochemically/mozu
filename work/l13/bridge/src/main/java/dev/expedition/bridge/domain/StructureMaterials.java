package dev.expedition.bridge.domain;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.BuildingBudget.Usage;
import java.util.*;

/** B4 physical sources, v1. No world access, drops or template counts. */
public final class StructureMaterials {
    private StructureMaterials() {}
    public static final int MAX_SOURCES=4096;
    public record Rules(boolean settle,int percent,int harvestPercent) {
        public Rules(boolean settle,int percent){this(settle,percent,0);}
        public Rules {
            if(harvestPercent<0 || harvestPercent>percent)throw new IllegalArgumentException("Invalid harvest share");
            if(percent<1 || percent>50)throw new IllegalArgumentException("Invalid structure share");
        }
        public static Rules read(JsonObject config) {
            if(!config.keySet().equals(Set.of("schema","mode","max_percent"))
                    || !config.get("mode").isJsonPrimitive() || !config.getAsJsonPrimitive("mode").isString())
                throw new IllegalArgumentException("Invalid structure profile");
            TechSupplies.number(config.get("schema"),1,1);
            boolean settle=switch(config.get("mode").getAsString()) {
                case "survey" -> false;
                case "settle" -> true;
                default -> throw new IllegalArgumentException("Invalid structure mode");
            };
            return new Rules(settle,TechSupplies.number(config.get("max_percent"),1,50));
        }
    }

    // Ordinary deposits use inert full cubes. REDSTONE_BLOCK is scoped to verified temple lamp pairs
    // and must preserve power. It is never admitted via the general material palette.
    public enum Kind {
        ANCIENT_DEBRIS("brown_concrete","ancient_debris",1),
        NETHERITE_BLOCK("polished_blackstone","netherite_ingot",9),
        DIAMOND_BLOCK("light_blue_concrete","diamond",9),
        DIAMOND_ORE("stone","diamond",4),
        DEEPSLATE_DIAMOND_ORE("deepslate","diamond",4),
        EMERALD_BLOCK("green_concrete","emerald",9),
        GOLD_BLOCK("yellow_concrete","gold_ingot",9),
        RAW_GOLD_BLOCK("orange_concrete","gold_ingot",9),
        IRON_BLOCK("smooth_stone","iron_ingot",9),
        RAW_IRON_BLOCK("light_gray_concrete","iron_ingot",9),
        GILDED_BLACKSTONE("blackstone","gilded_blackstone",1),
        REDSTONE_BLOCK("expedition_bridge:temple_power","redstone",9);
        public final String id,replacement;
        public final Usage value;
        Kind(String replacement,String unit,int count) {
            id="minecraft:"+name().toLowerCase(Locale.ROOT);
            this.replacement=replacement.contains(":")?replacement:"minecraft:"+replacement;
            // Pin the price before applying the low-tier gate. Diamond ore reserves vanilla Fortune III maximum.
            value=BuildingBudget.quote(5,"minecraft:"+unit,0,false,null,true).charge(count);
            if(value.units()<=0)throw new IllegalStateException("Missing structure price "+id);
        }
        public boolean apex(){return value.apex()>0;}
    }
    public record Point(int x,int y,int z) {}
    public record Source(Point pos,Kind kind) {
        public Source {Objects.requireNonNull(pos);Objects.requireNonNull(kind);}
    }
    public enum Result { OBSERVED, KEEP, TIER, LIMIT, BUDGET }
    public record Row(Source source,Result result) {
        public boolean replace(){return result!=Result.OBSERVED && result!=Result.KEEP;}
    }
    public record Plan(List<Row> rows,Usage debit,int ceiling) {
        public Plan {rows=List.copyOf(rows);}
    }
    private static final Comparator<Source> ORDER=Comparator
            .comparing((Source s)->s.kind==Kind.REDSTONE_BLOCK)
            .thenComparing(s->!s.kind.apex())
            .thenComparingInt(s->-s.kind.value.units())
            .thenComparingInt(s->s.pos.x).thenComparingInt(s->s.pos.z).thenComparingInt(s->s.pos.y);
    public static Plan plan(Rules rules,Collection<Source> actual,int tier,Usage limits,int reserved36) {
        return plan(rules,actual,tier,limits,reserved36,Usage.ZERO);
    }
    public static int ceiling(Rules rules,Usage limits,int reserved36) {
        if(reserved36<0 || reserved36>limits.units())throw new IllegalArgumentException("Invalid structure reservation");
        return Math.min(limits.units()-reserved36,limits.units()*rules.percent/100);
    }
    public static Plan plan(Rules rules,Collection<Source> actual,int tier,Usage limits,int reserved36,Usage displays) {
        if(tier<1 || tier>5 || actual.size()>MAX_SOURCES || reserved36<0 || reserved36>limits.units())
            throw new IllegalArgumentException("Invalid structure allocation");
        int ceiling=ceiling(rules,limits,reserved36);
        if(!displays.fits(limits) || displays.units()>ceiling || (!rules.settle && !displays.equals(Usage.ZERO)))
            throw new IllegalArgumentException("Invalid display reservation");
        Usage paid=Usage.ZERO;
        var rows=new ArrayList<Row>();
        var seen=new HashSet<Point>();
        for(var source:actual.stream().sorted(ORDER).toList()) {
            if(!seen.add(source.pos))throw new IllegalArgumentException("Duplicate structure position");
            var next=paid.plus(source.kind.value);
            Result result;
            if(!rules.settle)result=Result.OBSERVED;
            else if(BuildingBudget.restricted(tier,source.kind.id,true))result=Result.TIER;
            else if(displays.units()+next.units()>ceiling)result=Result.BUDGET;
            else if(!displays.plus(next).fits(limits))result=Result.LIMIT;
            else {result=Result.KEEP;paid=next;}
            rows.add(new Row(source,result));
        }
        return new Plan(rows,paid,ceiling);
    }
}
