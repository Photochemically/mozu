package dev.expedition.bridge.worldgen;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import java.util.*;

/** First bounded cohort of fresh overworld chunks dequeued in this routed session.
 * Server thread only. A candidate counted here survives departure from the export window. */
final class SettlementCensus {
    private static final int LIMIT=8192;
    private final Set<Long> chunks=new HashSet<>();
    private final Map<UUID,Slot> slots=new HashMap<>();
    private boolean capped;
    private long revision;
    private static final class Slot {
        String state="WAIT";
        String land="UNKNOWN";
        final boolean ticket;
        Slot(boolean ticket){this.ticket=ticket;}
    }
    void accept(long key,List<NaturalEntryPlan.Candidate> candidates){
        if(chunks.contains(key))return;
        if(chunks.size()>=LIMIT){
            if(!capped){capped=true;revision++;}
            return;
        }
        chunks.add(key);
        revision++;
        for(var c:candidates)slots.putIfAbsent(c.id(),new Slot(NaturalEntryPlan.wildernessTicket(c)));
    }
    void note(UUID id,String decision,SettlementSite.Land land){
        Slot slot=slots.get(id);
        if(slot==null||!(slot.state.equals("WAIT")||slot.state.equals("WRITING")))return;
        if(decision.startsWith("WAIT_"))return;
        if(slot.state.equals("WRITING")&&!decision.equals("PLACED")&&!decision.equals("SHIFTED"))return;
        slot.state=decision;
        slot.land=land==null?"UNKNOWN":land.name();
        revision++;
    }
    private static void inc(JsonObject o,String key){
        o.addProperty(key,o.has(key)?o.get(key).getAsInt()+1:1);
    }
    JsonObject snapshot(){
        var out=new JsonObject();
        var byLand=new JsonObject();
        out.addProperty("revision",revision);
        out.addProperty("chunks",chunks.size());
        out.addProperty("capped",capped);
        out.addProperty("candidates",slots.size());
        for(var s:slots.values()){
            if(!byLand.has(s.land))byLand.add(s.land,new JsonObject());
            var row=byLand.getAsJsonObject(s.land);
            inc(row,s.state);
            if(s.ticket&&s.land.equals("WILD"))inc(row,"tickets");
        }
        out.add("byLand",byLand);
        return out;
    }
}
