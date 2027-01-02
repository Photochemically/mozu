package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.DepotTask.Purpose;

/** A draft, not a depot request. Never infer a destination from the order of recipe results. */
final class WorkshopFlow {
    private WorkshopFlow(){}
    static StationTrip selected(FieldRation choice,StationTrip active){
        if(choice==null)return active;
        return active!=null && active.mode()==choice.mode?active:new StationTrip(choice.mode,false);
    }
    static StationTrip active(ServerPlayer p){
        if(!JourneyLog.enabled())return null;
        var data=ledger(p);
        if(data==null || !data.contains(JourneyBook.LIVE))return null;
        var j=JourneyBook.get(data,p.getUUID(),false);
        return new StationTrip(j.mode(),j.extended());
    }
    static BatchPlan draft(Quote q,StationTrip trip,int cap){
        var tasks=new ArrayList<DepotTask>();
        var seen=EnumSet.noneOf(Purpose.class);
        for(var job:q.jobs()){
            if(tasks.size()>=cap-(trip==null?0:1))break;
            for(var kind:Purpose.values()){
                if(WorkshopBatch.methods(kind).stream().anyMatch(m->m.product.equals(job.product())) && seen.add(kind)){
                    tasks.add(new DepotTask(kind));
                    break;
                }
            }
        }
        if(!tasks.isEmpty() && trip!=null)tasks.add(DepotTask.travel(trip));
        return new BatchPlan(tasks);
    }
    static void link(ServerPlayer p,MutableComponent head,Quote q,FieldRation target){
        if(!AdventureDesk.assists(p))return;
        if(!BatchDesk.enabled() || TransitDesk.pending(p) || q.jobs().isEmpty())return;
        var trip=TripCrew.enabled()?selected(target,active(p)):null;
        var list=draft(q,trip,loaded.batchLimit());
        if(BatchDesk.available(list))head.append(action(trip==null?"工坊备料":"与"+trip.title()+"合备","depot batch edit "+list.text()));
    }
    static int shortAfter(int ready,int goal){return Math.max(0,goal-Math.max(0,ready-1));}
    static MutableComponent eat(ServerPlayer p,FieldRation meal){
        var line=Component.literal("已有 ").append(MidDesk.name(meal.item));
        if(!AdventureDesk.assists(p) || !loaded.departure().enabled())return line.append("，吃一份后重查。");
        var trip=selected(meal,active(p));
        var mode=meal.mode;
        var bag=DepartureBag.personal(p,mode);
        if(bag.skipped>0 || bag.food(meal)<1)
            return line.append("，先核对能否留够行粮。").append(action("查行装",TripCrew.key(mode,trip.extended())));
        int ready=JourneyLog.stock(bag,mode).meals();
        int goal=bag.target(mode,trip.extended()).meals();
        int gap=shortAfter(ready,goal);
        line.append("，吃一份后"+trip.title()+"补给余 "+(ready-1)+"/"+goal);
        if(gap>0)line.append("，出发前再补 "+gap+" 份").append(action("补行粮","food "+mode.key()));
        else line.append("，够用");
        return line.append(action("查行装",TripCrew.key(mode,trip.extended())));
    }
}
