package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.RefillPlan.*;

/** Plan against the exact 27+36 vanilla menu. Nothing in transit is stock. */
record MaterialRun(Map<String,Integer> moved,Map<String,Integer> absent,Map<String,Integer> blocked,
                   Map<String,Integer> deferred,List<Edit> edits) {
    private static final int BARREL=DepotPlan.SLOTS;
    static final int MENU_SIZE=BARREL+36;
    static MaterialRun plan(Map<String,Integer> limits,List<Cell> menu,int capacity){
        if(menu.size()!=MENU_SIZE || capacity<1 || capacity>64)throw new IllegalArgumentException();
        var need=SourceBill.positive(limits);
        if(!SourceBill.STOCK.containsAll(need.keySet()))throw new IllegalArgumentException();
        var left=new TreeMap<>(need);
        var absent=new TreeMap<String,Integer>();
        var moved=new TreeMap<String,Integer>();
        var after=new ArrayList<>(menu);
        for(var entry:need.entrySet()){
            int stock=0;
            for(var cell:menu.subList(0,BARREL))if(cell.kind()==Kind.GOODS && entry.getKey().equals(cell.id()))stock+=cell.count();
            if(stock<entry.getValue())absent.put(entry.getKey(),entry.getValue()-stock);
        }
        // Merge before taking empty slots. For ties, the owner can put priority goods first in the barrel.
        for(boolean empty:new boolean[]{false,true}){
            for(int i=0;i<BARREL && capacity>0;i++){
                var source=after.get(i);
                if(source.kind()!=Kind.GOODS)continue;
                String id=source.id();
                int n=Math.min(capacity,Math.min(left.getOrDefault(id,0),source.count()));
                if(n<=0)continue;
                int sent=0;
                for(int j=BARREL;j<menu.size() && sent<n;j++){
                    var dest=after.get(j);
                    // A new stack opened by an earlier source slot can receive later fragments.
                    if(!dest.merges(source) && !(empty && dest.equals(Cell.EMPTY)))continue;
                    int count=Math.min(source.limit()-dest.count(),n-sent);
                    if(count<=0)continue;
                    after.set(j,source.size(dest.count()+count));
                    sent+=count;
                }
                if(sent==0)continue;
                capacity-=sent;
                after.set(i,source.size(source.count()-sent));
                left.put(id,left.get(id)-sent);
                moved.merge(id,sent,Integer::sum);
            }
        }
        var blocked=new TreeMap<String,Integer>();
        var deferred=new TreeMap<String,Integer>();
        for(var entry:left.entrySet()){
            int n=entry.getValue()-absent.getOrDefault(entry.getKey(),0);
            if(n>0)(capacity==0?deferred:blocked).put(entry.getKey(),n);
        }
        var edits=new ArrayList<Edit>();
        for(int i=0;i<menu.size();i++)if(!menu.get(i).equals(after.get(i)))edits.add(new Edit(i,menu.get(i),after.get(i)));
        return new MaterialRun(SourceBill.positive(moved),SourceBill.positive(absent),SourceBill.positive(blocked),
                SourceBill.positive(deferred),List.copyOf(edits));
    }
    Outcome apply(Slots slots){return RefillPlan.apply(slots,edits);}
}
