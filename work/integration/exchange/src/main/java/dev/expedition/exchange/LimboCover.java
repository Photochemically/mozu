package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.LimboDuel.Response;

/** Resolve the entire sample before applying damage. No shared pool or carry-over to later strikes. */
final class LimboCover {
    private final Map<UUID,Integer> received=new HashMap<>();
    private int resolved;
    static String report(Map<UUID,UUID> aid,UUID id,LimboEncounter fight,boolean perfect){
        UUID ally=aid.get(id);
        if(ally!=null)return fight.number(ally)+" 号替你挡下落笔";
        for(var e:aid.entrySet())if(e.getValue().equals(id)){
            return (perfect?"截墨":"反击")+" · 已掩护 "+fight.number(e.getKey())+" 号";
        }
        return perfect?"截墨成功":"反击成功";
    }
    Map<UUID,UUID> pair(int page,Map<UUID,Response> impacts){
        if(page<=resolved || page>LimboEncounter.ROUNDS || page%2!=0)return Map.of();
        resolved=page;
        var guards=new ArrayList<UUID>();
        var exposed=new ArrayList<UUID>();
        impacts.forEach((id,result)->{
            if(result==Response.PARRY)guards.add(id);
            if(result==Response.HIT)exposed.add(id);
        });
        Collections.sort(guards);
        exposed.sort(Comparator.<UUID>comparingInt(id->received.getOrDefault(id,0)).thenComparing(UUID::compareTo));
        var helped=new HashMap<UUID,UUID>();
        for(int i=0;i<Math.min(guards.size(),exposed.size());i++){
            UUID target=exposed.get(i);
            helped.put(target,guards.get(i));
            received.merge(target,1,Integer::sum);
        }
        return Map.copyOf(helped);
    }
}
