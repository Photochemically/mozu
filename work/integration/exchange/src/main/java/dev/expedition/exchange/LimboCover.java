package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.LimboDuel.Response;

/** Resolve the entire sample before applying damage. No shared pool or carry-over to later strikes. */
final class LimboCover {
    private final Map<UUID,Integer> received=new HashMap<>();
    private int resolved;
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
