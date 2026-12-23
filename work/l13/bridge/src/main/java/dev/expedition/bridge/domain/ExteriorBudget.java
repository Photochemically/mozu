package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** First-fill experiment. One physical box (or chest vehicle), never an inferred building. */
public final class ExteriorBudget {
    private ExteriorBudget() {}
    private static final JsonObject RULES=read();
    private static JsonObject read() {
        try(var stream=Objects.requireNonNull(ExteriorBudget.class.getResourceAsStream("/b4/exterior-v1.json"))) {
            var json=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            if(json.get("version").getAsInt()!=1 || json.get("scale").getAsInt()!=36)
                throw new IllegalStateException("Unknown exterior budget");
            return json;
        } catch(IOException e){throw new UncheckedIOException(e);}
    }
    public record Rule(String profile,int cap36) {}
    public static Rule find(String host,String table,boolean cart) {
        if(!cart && "minecraft:overworld".equals(host) && FoundryBudget.limit(table)>0)
            return new Rule(FoundryBudget.FAMILY,FoundryBudget.limit(table));
        if(cart!=table.equals("minecraft:chests/abandoned_mineshaft"))return null;
        var row=RULES.getAsJsonObject("roots").getAsJsonObject(table);
        if(row==null || !row.getAsJsonArray("hosts").contains(new JsonPrimitive(host)))return null;
        String key=row.get("profile").getAsString();
        return new Rule(key,RULES.getAsJsonObject("limits").get(key).getAsInt()*36);
    }
    public static int price(String id) {
        var rate=RULES.getAsJsonObject("unit36").get(id);
        return rate==null?0:rate.getAsInt();
    }
    public static boolean preserve(String id) {
        return id.endsWith("_smithing_template") || id.startsWith("minecraft:music_disc_")
            || switch(id) {
                case "minecraft:filled_map","minecraft:map","minecraft:heart_of_the_sea",
                     "minecraft:disc_fragment_5","minecraft:echo_shard","minecraft:goat_horn",
                     "minecraft:piglin_banner_pattern","enigmaticlegacy:thicc_scroll",
                     "enigmaticlegacy:tattered_tome","enigmaticlegacy:lore_fragment" -> true;
                default -> false;
            };
    }
    public record Line(String id,int cost36,int count) {
        public Line {
            if(id.isBlank() || count<=0 || count>64 || cost36<0 || cost36>720*36)
                throw new IllegalArgumentException("Invalid exterior offer");
        }
    }
    public record Plan(int[] keep,int raw36,int kept36,int exempt36,int removed,int unknown,int watch) {}
    public static Plan plan(Rule rule,List<Line> rows) {
        return plan(rule,rows,null,Set.of());
    }
    public static Plan plan(Rule rule,List<Line> rows,int[] maxima,Set<String> protectedIds) {
        if(maxima!=null && maxima.length!=rows.size())throw new IllegalArgumentException("Line count changed");
        if(rows.size()>512)throw new IllegalArgumentException("Oversized roll");
        int[] keep=new int[rows.size()];
        int raw=0,paid=0,unknown=0,watch=0,removed=0;
        var order=new ArrayList<Integer>();
        for(int i=0;i<rows.size();i++) {
            var row=rows.get(i);
            raw+=row.cost36*row.count;
            if(TierCatalog.restricted(row.id))watch+=row.count;
            int ceiling=maxima==null?row.count:maxima[i];
            if(ceiling<0 || ceiling>row.count)throw new IllegalArgumentException("Invalid cap");
            if(row.cost36==0 || preserve(row.id) || protectedIds.contains(row.id)) {
                if(row.cost36==0)unknown+=row.count;
                keep[i]=row.count;
                paid+=row.cost36*row.count;
            } else if(ceiling>0)order.add(i);
            else removed+=row.count;
        }
        int exempt=paid;
        // Prefer one of each valuable find over filling the entire container with a bulk stack.
        order.sort(Comparator.<Integer>comparingInt(i->rows.get(i).cost36).reversed()
                .thenComparing(i->rows.get(i).id));
        var seen=new HashSet<String>();
        for(int i:order) {
            var row=rows.get(i);
            if(seen.add(row.id) && paid+row.cost36<=rule.cap36){keep[i]++;paid+=row.cost36;}
        }
        for(int i:order) {
            var row=rows.get(i);
            int n=Math.min((maxima==null?row.count:maxima[i])-keep[i],Math.max(0,rule.cap36-paid)/row.cost36);
            keep[i]+=n;paid+=n*row.cost36;removed+=row.count-keep[i];
        }
        return new Plan(keep,raw,paid,exempt,removed,unknown,watch);
    }
}
