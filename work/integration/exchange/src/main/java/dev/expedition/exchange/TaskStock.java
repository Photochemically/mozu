package dev.expedition.exchange;

import java.util.*;

/** One menu snapshot only. Never add old observations, promised orders or fragment context to this stock. */
record TaskStock(Map<String,Integer> sealed,int barrel,int carried,int ignored,int conflicts) {
    static final int SLOTS=27, SIZE=9, MAX_TYPES=SLOTS+2*SLOTS*SIZE;
    record Part(int order,int link,int index) {
        Part {if(link<0 || index<0)throw new IllegalArgumentException();}
    }
    record Parcel(int slot,String address,Part part,Map<String,Integer> items){
        Parcel {
            if(slot<0 || slot>=SLOTS*2 || items.size()>SIZE)throw new IllegalArgumentException();
            int n=0;
            for(int qty:items.values()){
                if(qty<1 || qty>SIZE*64)throw new IllegalArgumentException();
                n+=(qty+63)/64;
            }
            if(n>SIZE)throw new IllegalArgumentException();
            items=Map.copyOf(items);
        }
    }
    static TaskStock count(StationPlan.Job receiver,List<Parcel> parcels){
        return count(Set.of(receiver),parcels);
    }
    static TaskStock count(Set<StationPlan.Job> receivers,List<Parcel> parcels){
        var seen=new HashSet<Integer>();
        var copies=new HashMap<Part,Integer>();
        for(var box:parcels){
            if(!seen.add(box.slot()))throw new IllegalArgumentException("Repeated physical slot");
            if(box.part()!=null)copies.merge(box.part(),1,Integer::sum);
        }
        var goods=new LinkedHashMap<String,Integer>();
        int here=0,bag=0,ignored=0,conflicts=0;
        for(var box:parcels){
            if(box.part()!=null && copies.get(box.part())>1){conflicts++;continue;}
            if(receivers.stream().noneMatch(job->job.address.equals(box.address())) || box.items().isEmpty()){ignored++;continue;}
            if(box.slot()<SLOTS)here++;else bag++;
            box.items().forEach((id,n)->goods.merge(id,n,Integer::sum));
        }
        return new TaskStock(Map.copyOf(goods),here,bag,ignored,conflicts);
    }

    // Loose stacks can absorb like items. Only valid boxes already in the barrel release slots.
    int extraSlots(int empty,Map<String,Integer> merge,java.util.function.ToIntFunction<String> capacity){
        if(empty<0 || empty+barrel>SLOTS)throw new IllegalArgumentException();
        int required=0;
        for(var e:sealed.entrySet()){
            int size=capacity.applyAsInt(e.getKey());
            if(size<1 || size>64)throw new IllegalArgumentException();
            int left=Math.max(0,e.getValue()-merge.getOrDefault(e.getKey(),0));
            required+=(left+size-1)/size;
        }
        return Math.max(0,required-empty-barrel);
    }

    // Re-run the same production planner rather than subtracting shipment totals from finished goods.
    // This handles mixed materials, overlapping alternatives, seed floors and non-unit recipe yields.
    Map<String,Integer> after(Map<String,Integer> loose){
        var joined=new LinkedHashMap<>(loose);
        sealed.forEach((id,n)->joined.merge(id,n,Integer::sum));
        return Collections.unmodifiableMap(joined);
    }
    static Map<String,Integer> difference(Map<String,Integer> a,Map<String,Integer> b){
        var result=new LinkedHashMap<String,Integer>();
        a.forEach((id,n)->{
            int d=n-b.getOrDefault(id,0);
            if(d>0)result.put(id,d);
        });
        return Collections.unmodifiableMap(result);
    }
    record Delta(Map<String,Integer> fewer,Map<String,Integer> more,Map<String,Integer> rawFewer,Map<String,Integer> rawMore){}
    // At most one short-lived comparison point per online player, never a source of inventory.
    static final class History {
        private record Prior(DepotTickets.Target target,BatchPlan tasks,long expires,Map<String,Integer> needs,Map<String,Integer> raw){}
        private final Map<UUID,Prior> prior=new HashMap<>();
        void reset(){prior.clear();}
        void clear(UUID id){prior.remove(id);}
        Delta compare(UUID id,DepotTickets.Target target,DepotTask task,long now,int minutes,StationPlan.Row row){
            if(minutes<1 || minutes>10 || task.purpose().job!=row.job || !row.job.covers(target.name()))throw new IllegalArgumentException();
            return compare(id,target,new BatchPlan(List.of(task)),now,minutes,row.missing,row.alternative);
        }
        Delta compare(UUID id,DepotTickets.Target target,BatchPlan tasks,long now,int minutes,Map<String,Integer> needs,Map<String,Integer> raw){
            if(minutes<1 || minutes>10 || !tasks.accepts(target.name()))throw new IllegalArgumentException();
            var last=prior.put(id,new Prior(target,tasks,now+minutes*60_000L,Map.copyOf(needs),Map.copyOf(raw)));
            if(last==null || last.expires()<=now || !last.target().matches(target) || !tasks.equals(last.tasks()))return null;
            return new Delta(difference(last.needs(),needs),difference(needs,last.needs()),
                difference(last.raw(),raw),difference(raw,last.raw()));
        }
    }
}
