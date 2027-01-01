package dev.expedition.exchange;

import java.lang.ref.WeakReference;
import java.util.*;
import static dev.expedition.exchange.DepotRules.*;

/** Binds the quote to one player, one visible barrel and one physical interaction. Never retain a chunk. */
final class DepotTickets {
    record Target(String dimension,long position,String name,WeakReference<Object> instance){
        Target(String dimension,long position,String name,Object barrel){
            this(dimension,position,name,new WeakReference<>(Objects.requireNonNull(barrel)));
        }
        boolean owns(Object barrel){return barrel!=null && instance.get()==barrel;}
        boolean matches(Target other){
            return other!=null && position==other.position && dimension.equals(other.dimension)
                && name.equals(other.name) && owns(other.instance.get());
        }
    }
    sealed interface Request permits Ticket,Inspection,Material {
        Target target();
        long expires();
    }
    static final String MATERIAL_BARREL="工坊备料";
    record Material(Target target,long expires,SupplyJob job,Map<String,Integer> limit,boolean take) implements Request {
        Material {
            Objects.requireNonNull(job);
            limit=SourceBill.positive(limit);
            if(!MATERIAL_BARREL.equals(target.name()) || limit.isEmpty() || !SourceBill.STOCK.containsAll(limit.keySet()))
                throw new IllegalArgumentException("Only approved materials from the dedicated workshop barrel");
        }
    }
    void materials(UUID id,Target target,long now,int seconds,SupplyJob job,Map<String,Integer> limit,boolean take){
        if(seconds<1 || seconds>30)throw new IllegalArgumentException();
        pending.put(id,new Entry(new Material(target,now+seconds*1000L,job,limit,take),null));
    }
    record Inspection(Target target,long expires,StationTrip trip,DepotTask task,BatchPlan batch) implements Request {
        Inspection {
            Objects.requireNonNull(trip);
            if(batch!=null && (task!=null || trip.mode()!=null || !batch.accepts(target.name())))throw new IllegalArgumentException();
            if(task!=null && (!task.trip().equals(trip) || !task.purpose().job.covers(target.name())))throw new IllegalArgumentException();
            if(Arrays.stream(Lane.values()).noneMatch(l->l.accepts(target.name())))throw new IllegalArgumentException();
        }
    }
    record Ticket(Lane lane,Target target,List<DepotPlan.Lot> lots,long expires) implements Request {
        Ticket {
            lots=List.copyOf(lots);
            if(!lane.accepts(target.name()) || lots.stream().noneMatch(l->l.send()>0))
                throw new IllegalArgumentException();
        }
    }
    private record Entry(Request ticket,Integer tick){}
    private final Map<UUID,Entry> pending=new HashMap<>();

    void clear(UUID id){pending.remove(id);}
    void reset(){pending.clear();}
    void arm(UUID id,Lane lane,Target target,List<DepotPlan.Lot> lots,long now,int seconds){
        if(seconds<1 || seconds>30)throw new IllegalArgumentException();
        pending.put(id,new Entry(new Ticket(lane,target,lots,now+seconds*1000L),null));
    }
    void inspect(UUID id,Target target,long now,int seconds){
        inspect(id,target,now,seconds,StationTrip.AUTO);
    }
    void inspect(UUID id,Target target,long now,int seconds,StationTrip trip){
        inspect(id,target,now,seconds,trip,null);
    }
    void inspect(UUID id,Target target,long now,int seconds,StationTrip trip,DepotTask task){
        inspect(id,target,now,seconds,trip,task,null);
    }
    void inspect(UUID id,Target target,long now,int seconds,StationTrip trip,DepotTask task,BatchPlan batch){
        if(seconds<1 || seconds>30)throw new IllegalArgumentException();
        pending.put(id,new Entry(new Inspection(target,now+seconds*1000L,trip,task,batch),null));
    }
    boolean pending(UUID id,long now){
        var e=pending.get(id);
        if(e==null)return false;
        if(now<e.ticket.expires())return true;
        clear(id);
        return false;
    }
    void click(UUID id,Target target,long now,int tick){
        var e=pending.remove(id);
        if(e!=null && e.tick==null && now<e.ticket.expires() && e.ticket.target().matches(target))
            pending.put(id,new Entry(e.ticket,tick));
    }
    Request claim(UUID id,String dimension,long now,int tick){
        var e=pending.remove(id);
        return e!=null && e.tick!=null && e.tick==tick && now<e.ticket.expires()
            && e.ticket.target().dimension().equals(dimension)?e.ticket:null;
    }
}
