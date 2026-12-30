package dev.expedition.exchange;

import java.util.*;

/** One real machine, one observer. Multiple slots and acceleration still share one busy tick. */
final class PlantSample {
    final FlowCounts flow=new FlowCounts();
    GridLoad grid;
    PumpLedger pump;
    ArcReceipt.Snapshot arc;
    long used,sent,spill,filledMb,burned,inputA,inputB;
    int busy,batches,dry,blocked,debits;
    void charge(int amount){
        if(amount>0){burned+=amount;debits++;}
    }
    int clockDifference(int before,int after){return before+debits*10-busy-after;}
    static double rate(long count,long nanos){
        if(nanos<=0 || count<0)throw new IllegalArgumentException("sample");
        return count*1e9/nanos;
    }
    int gap,longestGap,restarts;
    private boolean active;
    void draw(int fe){
        if(fe>0){used+=fe;active=true;}
    }
    void finish(){batches++;active=true;}
    void fill(int amount){if(amount>0)filledMb+=amount;}
    void deliver(int max,int left){
        if(left==max){blocked++;return;}
        if(left<0 || left>max)throw new IllegalArgumentException("invalid distribution");
        sent+=max-left;
        spill+=left;
        active=true;
    }
    void closeTick(){
        flow.closeTick();
        if(pump!=null)pump.tick();
        if(grid!=null)grid.closeTick();
        if(active){
            if(gap>0 && busy>0)restarts++;
            gap=0;
            busy++;
        }else longestGap=Math.max(longestGap,++gap);
        active=false;
    }

    // Keep one identity lookup per real event, no full player scan in the machine loop.
    static final class Index {
        private final Map<Object,List<PlantSample>> sinks=new IdentityHashMap<>();
        void add(Object machine,PlantSample sample){
            var list=sinks.computeIfAbsent(machine,k->new ArrayList<>());
            if(!list.contains(sample))list.add(sample);
        }
        void remove(Object machine,PlantSample sample){
            var list=sinks.get(machine);
            if(list==null)return;
            list.remove(sample);
            if(list.isEmpty())sinks.remove(machine);
        }
        List<PlantSample> lookup(Object machine){return sinks.getOrDefault(machine,List.of());}
        void clear(){sinks.clear();}
    }
}
