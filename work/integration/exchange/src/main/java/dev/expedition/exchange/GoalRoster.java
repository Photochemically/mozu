package dev.expedition.exchange;

import com.google.gson.*;
import java.util.*;
import java.util.function.Function;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Bestiary.*;
import static dev.expedition.exchange.Catalog.require;

/** Only direct budget entries count as evidence. Never infer a habitat from a registry or mechanic. */
record GoalRoster(Map<Mode,Map<String,Set<Integer>>> candidates) {
    static final GoalRoster EMPTY=new GoalRoster(Map.of());
    static final Map<String,Mode> MAPS=Map.of(
        "infested_temple",Mode.RUIN,"monastery",Mode.RUIN,"plague_asylum",Mode.RUIN,"shiraz_palace",Mode.RUIN,
        "greenwood_pub",Mode.PATH,"merchant_campsite",Mode.PATH,"thornborn_towers",Mode.PATH,"ceryneian_hind",Mode.PATH);
    GoalRoster {
        var copy=new EnumMap<Mode,Map<String,Set<Integer>>>(Mode.class);
        candidates.forEach((m,rows)->{
            var frozen=new HashMap<String,Set<Integer>>();
            rows.forEach((id,tiers)->frozen.put(id,Set.copyOf(tiers)));
            copy.put(m,Map.copyOf(frozen));
        });
        candidates=Map.copyOf(copy);
    }
    private static int number(JsonElement value){
        require(value!=null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber(),"Expected number");
        return value.getAsBigDecimal().intValueExact();
    }
    static GoalRoster load(Function<String,JsonObject> read){
        var result=new EnumMap<Mode,Map<String,Set<Integer>>>(Mode.class);
        try{
            var settings=read.apply("settings");
            if(settings==null || number(settings.get("schema"))!=1 ||
                !new JsonPrimitive(true).equals(settings.get("enabled")))return EMPTY;
        }catch(RuntimeException malformed){return EMPTY;}
        for(var entry:MAPS.entrySet()){
            try{
                var id=entry.getKey();
                var doc=read.apply(id);
                if(doc==null)continue;
                var parsed=budget(id,doc);
                if(parsed.isEmpty())continue;
                var pool=result.computeIfAbsent(entry.getValue(),k->new HashMap<>());
                parsed.forEach((entity,tiers)->pool.computeIfAbsent(entity,k->new TreeSet<>()).addAll(tiers));
            }catch(RuntimeException malformed){ /* One replaced or broken map cannot contribute a partial list. */ }
        }
        return result.isEmpty()?EMPTY:new GoalRoster(result);
    }
    private static Map<String,Set<Integer>> budget(String id,JsonObject doc){
        var entries=new HashMap<String,Set<Integer>>();
        if(number(doc.get("schema"))!=1 || !new JsonPrimitive("wda").equals(doc.get("provider"))
            || !new JsonPrimitive("dungeons_arise:"+id).equals(doc.get("target")) || number(doc.get("weight"))<=0)return entries;
        var tiers=doc.getAsJsonArray("tiers");
        var weights=doc.getAsJsonArray("tier_weights");
        require(weights.size()==5 && tiers.size()<=5,"Invalid tiers");
        for(var tier:tiers){
            int n=number(tier);
            require(n>0 && n<=5,"Invalid tier");
            if(number(weights.get(n-1))<=0)continue;
            var groups=doc.getAsJsonObject("encounter_budget");
            if(!groups.has(""+n))continue;
            var row=groups.getAsJsonObject(""+n);
            int points=number(row.get("battle_points"));
            for(var role:row.getAsJsonObject("roles").entrySet()){
                var spec=role.getValue().getAsJsonObject();
                int cost=number(spec.get("cost"));
                if(cost<=0 || points<cost || number(spec.get("weight"))<=0 || number(spec.get("cap"))<=0)continue;
                for(var entity:spec.getAsJsonArray("entities")){
                    if(entity.isJsonPrimitive() && entity.getAsJsonPrimitive().isString() && IDS.contains(entity.getAsString()))
                        entries.computeIfAbsent(entity.getAsString(),k->new TreeSet<>()).add(n);
                }
            }
        }
        return entries;
    }
    // No unknown species id or page number leaves the projection. Names are resolved by the UI afterwards.
    record Seen(String id,Set<Integer> tiers){}
    record Study(int unknown,List<Seen> revisit,int done){
        Study {revisit=List.copyOf(revisit);}
        int open(){return unknown+revisit.size();}
        int size(){return open()+done;}
    }
    Study chapter(Section section,Journal j,Set<String> present){
        var subset=new HashSet<>(present);
        subset.retainAll(section.ids);
        return study(null,j,subset);
    }
    boolean local(Mode mode,String id){
        return mode==Mode.MINE && Section.NIGHT.ids.contains(id)
            || !candidates.getOrDefault(mode,Map.of()).getOrDefault(id,Set.of()).isEmpty();
    }
    Study study(Mode mode,Journal j,Set<String> present){
        var known=new ArrayList<Seen>();
        int done=0,unknown=0;
        for(var id:IDS){
            if(!present.contains(id))continue;
            Set<Integer> tiers=mode==null?Set.of():candidates.getOrDefault(mode,Map.of()).getOrDefault(id,Set.of());
            if(mode!=null && !local(mode,id))continue;
            switch(j.rank(id)){
                case UNKNOWN -> unknown++;
                case SEEN -> known.add(new Seen(id,tiers));
                case STUDIED -> done++;
            }
        }
        return new Study(unknown,known,done);
    }
}
