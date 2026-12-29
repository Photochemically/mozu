package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static dev.expedition.exchange.FactoryPlan.*;

/** The handbook's excavator_full is a diagram. The two real assemblies are verified separately. */
final class PlantPlan {
    private PlantPlan(){}
    static final int LIMIT=64;
    static final Map<String,MachinePlan.Machine> PARTS=MachinePlan.load("/plant-parts.json");
    static final List<String> ORDER=MachinePlan.ordered(PARTS);
    static final Map<String,Site> SITES=load();
    static final Map<String,List<String>> LINES=Map.of(
        "excavator_full",List.of("excavator","bucket_wheel"),
        "fuel",List.of("squeezer","fermenter","refinery","diesel_generator"),
        "arc",List.of("coke_oven","crusher","arcfurnace","metal_press"),
        "steel",List.of("coke_oven","improved_blast_furnace","metal_press"),
        "ore",List.of("excavator","bucket_wheel","crusher","arcfurnace"),
        "shop",List.of("assembler","auto_workbench","metal_press"),
        "liquid",List.of("sheetmetal_tank","mixer","bottling_machine"));
    record Site(String key,String name,int x,int y,int z,Map<String,Integer> blocks){
        Site {
            blocks=Map.copyOf(blocks);
            if(x<1 || y<1 || z<1 || blocks.isEmpty() || blocks.values().stream().anyMatch(n->n<=0)
                    || blocks.values().stream().mapToInt(i->i).sum()>x*y*z)throw new IllegalArgumentException(key);
        }
        boolean matches(int width,int height,int depth,Map<String,Integer> counted){
            return width==x && height==y && depth==z && blocks.equals(counted);
        }
    }
    private static Map<String,Site> load(){
        var rows=new LinkedHashMap<String,Site>();
        try(var in=new InputStreamReader(Objects.requireNonNull(PlantPlan.class.getResourceAsStream("/plant-costs.json")),
                    StandardCharsets.UTF_8)){
            for(var element:JsonParser.parseReader(in).getAsJsonArray()){
                var obj=element.getAsJsonObject();
                var counts=new TreeMap<String,Integer>();
                obj.getAsJsonObject("totals").entrySet().forEach(e->counts.put(e.getKey(),e.getValue().getAsInt()));
                var s=obj.getAsJsonArray("size");
                String key=obj.get("id").getAsString();
                if(rows.put(key,new Site(key,obj.get("title").getAsString(),s.get(0).getAsInt(),
                        s.get(1).getAsInt(),s.get(2).getAsInt(),counts))!=null)throw new IllegalArgumentException(key);
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
        return Collections.unmodifiableMap(rows);
    }
    static String title(String key){
        return switch(key){
            case "fuel" -> "生物柴油线";
            case "arc" -> "电弧炼钢线";
            case "steel" -> "焦钢压板线";
            case "ore" -> "采矿与电弧炉";
            case "shop" -> "装配车间";
            case "liquid" -> "储液、搅拌与灌装";
            default -> SITES.get(key).name();
        };
    }
    static List<Site> units(String key){
        return LINES.getOrDefault(key,List.of(key)).stream().map(id->{
            if(!SITES.containsKey(id))throw new IllegalArgumentException(id);
            return SITES.get(id);
        }).toList();
    }
    static Map<String,Integer> blocks(String key,int count){
        if(count<1 || count>LIMIT)throw new IllegalArgumentException("plant count");
        var out=new TreeMap<String,Integer>();
        for(var unit:units(key))unit.blocks.forEach((id,n)->out.merge(id,n*count,Math::addExact));
        if(key.equals("excavator_full") && count==1 && !SITES.get(key).blocks.equals(out))
            throw new IllegalStateException(key);
        return Collections.unmodifiableMap(out);
    }

    record Salvage(Map<String,Integer> parts,Map<String,Integer> intact,int wear){}
    // Break down exactly one layer. Returned modules are never crushed or stripped again here.
    static Salvage strip(Map<String,Integer> blocks,Set<String> allowed){
        var recovered=new TreeMap<String,Integer>();
        var intact=new TreeMap<>(blocks);
        int wear=0;
        for(var e:blocks.entrySet()){
            var id=e.getKey();
            if(!allowed.contains(id))continue;
            var m=PARTS.getOrDefault(id,MachinePlan.ALL.get(id));
            if(m==null || m.part()==null)continue;
            intact.remove(id);
            wear=Math.addExact(wear,e.getValue());
            recovered.merge(m.part(),Math.multiplyExact(m.returned(),e.getValue()),Math::addExact);
        }
        return new Salvage(Map.copyOf(recovered),Map.copyOf(intact),wear);
    }
    record Move(Map<String,Integer> used,Map<String,Integer> excess,Map<String,Integer> missing){}
    // Closed comparison: do not pool hypothetical demolition proceeds with real backpack items.
    static Move move(Map<String,Integer> from,Map<String,Integer> to){
        var used=new TreeMap<String,Integer>();
        var extra=new TreeMap<>(from);
        var missing=new TreeMap<>(to);
        from.forEach((id,n)->{
            int common=Math.min(n,to.getOrDefault(id,0));
            if(common==0)return;
            used.put(id,common);
            if(n==common)extra.remove(id);else extra.put(id,n-common);
            if(to.get(id)==common)missing.remove(id);else missing.put(id,to.get(id)-common);
        });
        return new Move(used,extra,missing);
    }
}
