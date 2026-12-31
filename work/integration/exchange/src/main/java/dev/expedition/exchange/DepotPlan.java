package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.RefillPlan.*;
import static dev.expedition.exchange.DepotRules.*;

/** The quote is a per-item ceiling, never a right to extract the same total in substitute goods. */
final class DepotPlan {
    private DepotPlan(){}
    static final int SLOTS=27;
    record Lot(String id,int held,int keep,int send){
        int available(){return Math.max(0,held-keep);}
    }
    static List<Lot> quote(List<Good> goods,List<Cell> bag,int cap){
        if(bag.size()!=SLOTS || cap<1 || cap>64)throw new IllegalArgumentException();
        var totals=new HashMap<String,Integer>();
        for(var c:bag)if(c.kind()==Kind.GOODS)totals.merge(c.id(),c.count(),Integer::sum);
        var rows=new ArrayList<Lot>();
        var seen=new HashSet<String>();
        for(var g:goods){
            if(!seen.add(g.id()) || g.keep()<1)throw new IllegalArgumentException();
            rows.add(new Lot(g.id(),totals.getOrDefault(g.id(),0),g.keep(),0));
        }
        // Round robin over types, not stacks. Splitting a stack cannot jump the queue.
        boolean progress;
        do{
            progress=false;
            for(int i=0;i<rows.size() && cap>0;i++){
                var r=rows.get(i);
                if(r.send()>=r.available())continue;
                rows.set(i,new Lot(r.id(),r.held(),r.keep(),r.send()+1));
                cap--;
                progress=true;
            }
        }while(progress && cap>0);
        return List.copyOf(rows);
    }
    record Receipt(Map<String,Integer> moved,int changed,int blocked,List<Edit> edits){
        int delivered(){return moved.values().stream().mapToInt(Integer::intValue).sum();}
        Outcome apply(Slots slots){return RefillPlan.apply(slots,edits);}
    }

    // Combined list uses actual ChestMenu indices: 0..26 barrel, 27..53 main bag. Never touch the hotbar.
    static Receipt deliver(List<Lot> quote,List<Cell> snapshot){
        if(snapshot.size()!=SLOTS*2)throw new IllegalArgumentException();
        var after=new ArrayList<>(snapshot);
        var due=new LinkedHashMap<String,Integer>();
        int changed=0,requested=0;
        for(var r:quote){
            if(r.send()<0 || r.send()>r.available() || r.keep()<1 || due.containsKey(r.id()))
                throw new IllegalArgumentException();
            int now=0;
            for(int i=SLOTS;i<snapshot.size();i++){
                var c=snapshot.get(i);
                if(c.kind()==Kind.GOODS && c.id().equals(r.id()))now+=c.count();
            }
            int amount=Math.min(r.send(),Math.max(0,now-r.keep()));
            due.put(r.id(),amount);
            changed+=r.send()-amount;
            requested+=r.send();
        }
        if(requested>64)throw new IllegalArgumentException();
        var moved=new LinkedHashMap<String,Integer>();
        for(boolean empty:new boolean[]{false,true}){
            for(int i=SLOTS;i<snapshot.size();i++){
                var source=after.get(i);
                if(source.kind()!=Kind.GOODS)continue;
                int remaining=source.count();
                int wanted=due.getOrDefault(source.id(),0);
                for(int j=0;j<SLOTS && wanted>0 && remaining>0;j++){
                    var dest=after.get(j);
                    if(!(empty?dest.equals(Cell.EMPTY):dest.merges(source)))continue;
                    int count=Math.min(Math.min(remaining,wanted),source.limit()-dest.count());
                    if(count<=0)continue;
                    after.set(j,source.size(dest.count()+count));
                    remaining-=count;
                    wanted-=count;
                    moved.merge(source.id(),count,Integer::sum);
                }
                after.set(i,source.size(remaining));
                if(due.containsKey(source.id()))due.put(source.id(),wanted);
            }
        }
        var edits=new ArrayList<Edit>();
        // Source first. RefillPlan checks every changed slot and reverses destination writes first on failure.
        for(int i=0;i<snapshot.size();i++){
            int slot=(i+SLOTS)%snapshot.size();
            if(!snapshot.get(slot).equals(after.get(slot)))edits.add(new Edit(slot,snapshot.get(slot),after.get(slot)));
        }
        return new Receipt(Collections.unmodifiableMap(moved),changed,due.values().stream().mapToInt(Integer::intValue).sum(),
            List.copyOf(edits));
    }
}
