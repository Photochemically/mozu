package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.TravelReport.Topic;

/** Just enough of the last completed trip to rank already visible leads. Never use it as current inventory. */
record OutlookHistory(Mode previous,Focus focus,Set<String> carried,Set<String> net,
                      Set<String> leads,Set<String> first,boolean active,boolean uncertain) {
    static final OutlookHistory NONE=empty(false,false);
    private static OutlookHistory empty(boolean active,boolean bad){
        return new OutlookHistory(null,Focus.ALL,Set.of(),Set.of(),Set.of(),Set.of(),active,bad);
    }
    OutlookHistory {
        carried=Set.copyOf(carried);net=Set.copyOf(net);leads=Set.copyOf(leads);first=Set.copyOf(first);
    }
    static OutlookHistory read(CompoundTag tag,UUID owner,boolean trips,boolean notes,Discovery data){
        if(!trips)return NONE;
        JourneyBook trip;
        try{
            if(tag.contains(JourneyBook.LIVE))return empty(true,JourneyBook.get(tag,owner,false)==null);
            trip=JourneyBook.get(tag,owner,true);
        }catch(RuntimeException malformed){return empty(tag!=null && tag.contains(JourneyBook.LIVE),true);}
        if(trip==null)return NONE;
        boolean uncertain=trip.start().skipped()+trip.end().skipped()>0 || trip.start().deaths()!=trip.end().deaths();
        var carried=trip.end().items().keySet();
        var net=new HashSet<String>();
        if(!uncertain)for(var id:carried)if(trip.available(id,1,0)>0)net.add(id);
        var leads=new HashSet<String>();
        var first=new HashSet<String>();
        var focus=Focus.ALL;
        if(notes)try{
            var record=TravelRecord.find(tag,trip,true);
            if(record!=null){
                var paper=data.pages().isEmpty()?null:TravelFrame.Paper.of(data);
                var last=TravelView.LAST.report(record,paper,null);
                focus=record.focus();
                uncertain|=!last.warnings().isEmpty();
                for(var row:last.gains()){
                    if(row.topic()==Topic.LEAD || row.topic()==Topic.FOUND || row.topic()==Topic.PRINT)leads.add(row.key());
                    if(row.topic()==Topic.FIRST)first.add(row.key());
                }
            }else if(tag.contains(TravelRecord.RETURNED))uncertain=true;
        }catch(RuntimeException malformed){uncertain=true;}
        return new OutlookHistory(trip.mode(),focus,carried,net,leads,first,false,uncertain);
    }
}
