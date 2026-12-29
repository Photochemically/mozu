package dev.expedition.exchange;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static dev.expedition.exchange.FactoryPlan.*;

/** A small allow-list of cost signatures, not an alternate recipe manager.
 * Only the live crafting recipes can authorise a job or a reusable part. */
final class MachinePlan {
    private MachinePlan(){}
    static final String ACID=IE+"redstone_acid_bucket", HAMMER=IE+"hammer";
    static final String IRON=IE+"component_iron", STEEL=IE+"component_steel", BELT=IE+"conveyor_basic";
    static final String TABLE="workbench", CRAFTER="mechanical_part", GRAIN="grain_blueprint";
    record Machine(String group,String id,String recipe,int width,int height,int output,
                   Map<String,Integer> inputs,String part,int returned){
        Machine {
            inputs=Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
            int total=inputs.values().stream().mapToInt(Integer::intValue).sum();
            if(output<1 || output>64 || width<0 || width>3 || height<0 || height>3 || (width==0)!=(height==0)
                || total<1 || total>(width==0?9:width*height) || inputs.values().stream().anyMatch(i->i<=0)
                || returned<0 || (part==null)!=(returned==0) || part!=null && inputs.getOrDefault(part,0)<returned*output)
                throw new IllegalArgumentException("Invalid equipment signature "+id);
        }
        String key(){return id.substring(id.indexOf(':')+1);}
        String command(){return id.startsWith(C)?"create_"+key():key();}
        String recovery(){return "expedition:strip_machine_"+key();}
        boolean mechanical(){return id.equals(IRON) || id.equals(STEEL);}
        Rule bench(){
            return new Rule(output,inputs.entrySet().stream().map(e->new Input(id.equals(IE+"wooden_barrel") && e.getKey().equals(WirePlan.SLAB)?IE+"slab_treated_wood_horizontal":bind(e.getKey()),e.getValue())).toList(),
                List.of(new Method(inputs.containsKey("@acid")?"工作台，每台一桶红石酸":"工作台")));
        }
    }
    static String bind(String key){
        return switch(key){
            case "#forge:sheetmetals/steel" -> IE+"sheetmetal_steel";
            case "#forge:sheetmetals/iron" -> IE+"sheetmetal_iron";
            case "#forge:wires/copper" -> WIRE;
            case "#forge:wires/aluminum" -> WirePlan.wire("aluminum");
            case "#forge:fabric_hemp" -> WirePlan.FABRIC;
            case "#forge:ingots/brass" -> BRASS;
            case "@acid" -> ACID;
            case "@water" -> V+"water_bucket";
            default -> key;
        };
    }
    static final Map<String,Machine> ALL=load("/machine-costs.json");
    static final List<String> ORDER=ordered(ALL);
    static Map<String,Machine> load(String resource){
        var rows=new LinkedHashMap<String,Machine>();
        try(var in=new InputStreamReader(Objects.requireNonNull(MachinePlan.class.getResourceAsStream(resource)),
                    StandardCharsets.UTF_8)){
            for(var element:JsonParser.parseReader(in).getAsJsonArray()){
                var obj=element.getAsJsonObject();
                var costs=new LinkedHashMap<String,Integer>();
                obj.getAsJsonObject("inputs").entrySet().forEach(e->costs.put(e.getKey(),e.getValue().getAsInt()));
                var m=new Machine(obj.get("group").getAsString(),obj.get("id").getAsString(),obj.get("recipe").getAsString(),
                    obj.get("width").getAsInt(),obj.get("height").getAsInt(),obj.get("output").getAsInt(),costs,
                    obj.has("part")?obj.get("part").getAsString():null,obj.has("returned")?obj.get("returned").getAsInt():0);
                if(rows.put(m.id(),m)!=null)throw new IllegalArgumentException(m.id());
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
        return Collections.unmodifiableMap(rows);
    }
    // Expand every consumer before a shared supplier, including the two unrelated pipe families.
    static List<String> ordered(Map<String,Machine> machines){
        var left=new LinkedHashSet<>(machines.keySet());
        var order=new ArrayList<String>();
        while(!left.isEmpty()){
            Set<String> feeds=new HashSet<>();
            for(String id:left)for(var need:machines.get(id).bench().inputs())feeds.add(need.item());
            var ready=left.stream().filter(id->!feeds.contains(id)).toList();
            if(ready.isEmpty())throw new IllegalArgumentException("Cyclic equipment costs");
            order.addAll(ready);
            left.removeAll(ready);
        }
        return List.copyOf(order);
    }
    static Map<String,Integer> kits(String key){
        return switch(key){
            case "wind" -> Map.of(IE+"windmill",1,IE+"dynamo",1,IE+"windmill_sail",8);
            case "water" -> Map.of(IE+"watermill",1,IE+"dynamo",1);
            case "grid" -> Map.of(IE+"transformer",1,IE+"transformer_hv",1,
                IE+"connector_lv",2,IE+"connector_mv",2,IE+"connector_hv",2);
            case "line" -> Map.of(BELT,8,IE+"conveyor_vertical",3,IE+"conveyor_splitter",3,
                IE+"conveyor_extract",1,IE+"sorter",1);
            case "pump" -> Map.of(IE+"fluid_pump",1,IE+"fluid_pipe",5);
            case "chutes" -> Map.of(C+"chute",3,C+"smart_chute",1,C+"chain_conveyor",2,C+"depot",1);
            default -> throw new IllegalArgumentException(key);
        };
    }
    record Replacement(Bill fresh,Bill reuse,int recovered,int used){}
    /** Compare a new unit with dismantling ONE old unit. No other ready-made target may hide the cost. */
    static Replacement replace(Machine old,Machine target,Map<String,Integer> bag,Routes recipes,boolean salvage){
        var stock=new TreeMap<>(bag);
        stock.remove(target.id());
        if(!old.id().equals(target.id()))stock.computeIfPresent(old.id(),(k,n)->n<=1?null:n-1);
        var goal=Map.of(target.id(),1);
        var fresh=plan(goal,stock,recipes,false);
        if(!salvage || old.part()==null || !target.inputs().containsKey(old.part()))
            return new Replacement(fresh,null,0,0);
        int used=Math.min(target.inputs().get(old.part()),old.returned());
        stock.merge(old.part(),old.returned(),Integer::sum);
        return new Replacement(fresh,plan(goal,stock,recipes,false),old.returned(),used);
    }
}
