package dev.expedition.bridge.domain;

import com.google.gson.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Limits only the confirmed child table. Ordinary supplies and first-player rewards are separate. */
public final class CityReward {
    private CityReward(){}
    public static final String DUST="enigmaticlegacy:astral_dust";
    public static final String EYE="enigmaticlegacy:enigmatic_eye", FRUIT="enigmaticlegacy:astral_fruit",
            BOTTLE="enigmaticlegacy:ichor_bottle";
    private static final String PREFIX="expedition:city_wrappers/minecraft/chests/";
    private static final JsonObject RULES=load();
    private static JsonObject load() {
        try(var in=Objects.requireNonNull(CityReward.class.getResourceAsStream("/b4/city-rewards-v1.json"))) {
            var root=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("version").getAsInt()!=1)throw new IllegalArgumentException("Unknown high-value policy");
            return root;
        } catch(IOException e) { throw new UncheckedIOException(e); }
    }
    public static boolean personal(String root,boolean player,String id) {
        return player && root.startsWith("minecraft:chests/") && (id.equals(EYE) || id.equals(BOTTLE)
                || id.equals(FRUIT) && root.equals("minecraft:chests/end_city_treasure"));
    }
    /** Stable ties preserve the original shuffle. The constrained fruit has first claim on a single slot. */
    public static <T> void overflow(List<T> shuffled,int slots,boolean settle,Set<String> candidates,
                                    java.util.function.Function<T,String> id) {
        if(!settle || slots<=0 || shuffled.size()<=slots || candidates.isEmpty())return;
        shuffled.sort(Comparator.comparingInt(item->{
            String key=id.apply(item);
            if(!candidates.contains(key))return 3;
            return FRUIT.equals(key)?0:EYE.equals(key)?1:2;
        }));
    }
    public static String child(String root) {
        if(!root.startsWith(PREFIX))return "";
        String name=root.substring(PREFIX.length());
        return RULES.getAsJsonArray("tables").contains(new JsonPrimitive(name))?"minecraft:chests/"+name:"";
    }
    public static int maxDust(Risk risk){return RULES.getAsJsonObject("families").getAsJsonArray(risk.family()).get(1).getAsInt();}
    public static int ceiling(Risk risk,int allowed){
        return allowed*RULES.getAsJsonObject("families").getAsJsonArray(risk.family()).get(0).getAsInt()/100;
    }
    public record Window(int[] maxima,int limit36,int raw36,int dust) {
        public static final Window NONE=new Window(null,0,0,0);
    }
    public static Window plan(String root,Risk risk,int allowance,List<Row> rows,BitSet source) {
        if(child(root).isEmpty() || risk==null || source==null)return Window.NONE;
        var config=RULES.getAsJsonObject("families").getAsJsonArray(risk.family());
        if(config==null || !risk.equals(ExteriorStructure.city(root,switch(risk.family()){
                case "street"->0;case "upper"->3;default->-1;})))throw new IllegalArgumentException("Invalid city assignment");
        if(rows.size()>512 || source.length()>rows.size() || allowance<0 || allowance>risk.limit36())
            throw new IllegalArgumentException("Invalid child offer");
        int percent=config.get(0).getAsInt(),dustCap=maxDust(risk);
        if(percent<=0 || percent>100 || dustCap<1 || dustCap>64)throw new IllegalArgumentException("Invalid city limits");
        int other=0,dust=0,raw=0;
        var subset=new ArrayList<ExteriorBudget.Line>();
        var indices=new ArrayList<Integer>();
        int[] maxima=new int[rows.size()];
        for(int i=0;i<rows.size();i++){
            Row r=rows.get(i);
            maxima[i]=r.count();
            if(!source.get(i)){other+=r.base36()*r.count();continue;}
            if(r.source()==Source.EXTRA || r.source()==Source.GEM)throw new IllegalArgumentException("Append in child");
            raw+=r.base36()*r.count();
            int n=r.count();
            if(DUST.equals(r.id())) {
                n=Math.min(n,Math.max(0,dustCap-dust));
                dust+=r.count();
            }
            maxima[i]=n;
            if(n>0){indices.add(i);subset.add(new ExteriorBudget.Line(r.id(),r.base36(),n));}
        }
        // The unused part of this cap is not a new reward. The outer account still pays for every retained line.
        int limit=Math.min(ceiling(risk,allowance),Math.max(0,allowance-other));
        var plan=ExteriorBudget.plan(new ExteriorBudget.Rule(risk.family(),limit),subset);
        for(int j=0;j<indices.size();j++)maxima[indices.get(j)]=plan.keep()[j];
        return new Window(maxima,Math.max(limit,plan.exempt36()),raw,dust);
    }
}
