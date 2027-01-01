package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** A provenance hint, never a second inventory or a second reservation. */
final class MasterReturn {
    private MasterReturn(){}
    static Map<String,Integer> match(HaulPlan haul,Map<String,Integer> needed,Map<String,Integer> missing){
        var out=new TreeMap<String,Integer>();
        needed.forEach((id,n)->{
            if(id.startsWith("#"))return;
            int used=n-missing.getOrDefault(id,0);
            int count=Math.min(haul.raw(id),used);
            if(count>0)out.put(id,count);
        });
        return Collections.unmodifiableMap(out);
    }
    static void show(ServerPlayer p,Map<String,Integer> needed,Map<String,Integer> missing){
        if(needed.isEmpty() || !HaulDesk.enabled() || !JourneyLog.eligible(p) || !JourneyDesk.clearHands(p))return;
        try{
            var data=Exchange.ledger(p);
            if(data==null || data.contains(JourneyBook.LIVE) || !data.contains(JourneyBook.LAST))return;
            var trip=JourneyBook.get(data,p.getUUID(),true);
            if(trip==null || trip.start().skipped()!=0 || trip.end().skipped()!=0 ||
                    trip.start().deaths()!=trip.end().deaths())return;
            var bag=HaulBag.inspect(p,trip);
            if(bag.badNotes())return;
            var items=match(bag.plan(),needed,missing);
            if(!items.isEmpty())p.sendSystemMessage(Component.literal("与上趟净增重合（已算入现货） ")
                    .append(MidDesk.bill(items)).append(Exchange.action("看收获","trip sort")));
        }catch(RuntimeException|LinkageError unavailable){
            com.mojang.logging.LogUtils.getLogger().debug("Could not compare last trip with current supplies",unavailable);
        }
    }
}
