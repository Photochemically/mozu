package dev.expedition.exchange;

import java.util.*;

/** A proposed order with constant per-slot power, integer ticks and six initially empty output slots.
 * Simultaneous completions settle in lane order. Pauses for manual emptying have no assigned duration. */
final class ArcSchedule {
    record Product(String id,int count,int max){
        Product{
            if(id.isBlank() || count<0 || max<1 || count>max)throw new IllegalArgumentException("invalid product");
        }
    }
    record Lot(int runs,int ticks,int perTick,List<Product> products){
        Lot{
            if(ticks<=0 || perTick<=0 || runs<1 || runs>64 || products.isEmpty() ||
                products.stream().anyMatch(p->p.count==0))throw new IllegalArgumentException("invalid arc order");
            products=List.copyOf(products);
        }
    }
    private record Active(int lane,long until,Lot lot){}
    record Summary(int runs,long ticks,long work,long peak,int unloads,Map<String,Long> totals){}
    private static final List<Product> EMPTY=Collections.nCopies(6,new Product("empty",0,64));
    private final PriorityQueue<Active> queue=new PriorityQueue<>(Comparator.comparingLong(Active::until)
        .thenComparingInt(Active::lane));
    private final Map<String,Long> metals=new TreeMap<>();
    private List<Product> bins=EMPTY;
    private long time,work,draw,peak;
    private int unloads,runs;
    private List<Product> pack(List<Product> before,Lot lot){
        return ArcSpace.place(before,lot.products,Product::count,Product::max,i->64,
            (a,b)->a.id.equals(b.id) && a.max==b.max && a.max>1,(p,n)->new Product(p.id,n,p.max));
    }
    private void finish(){
        var job=queue.remove();
        time=job.until;
        draw-=job.lot.perTick;
        var next=pack(bins,job.lot);
        if(next==null){
            unloads++;
            next=pack(EMPTY,job.lot);
            if(next==null)throw new IllegalArgumentException("batch cannot fit");
        }
        bins=next;
        for(var p:job.lot.products)metals.merge(p.id,(long)p.count,Long::sum);
    }
    static Summary plan(List<Lot> lots,int lanes,int budget){
        if(lanes<1 || lanes>12 || budget<1 || lots.size()>9)throw new IllegalArgumentException("schedule size");
        var s=new ArcSchedule();
        for(var lot:lots){
            if(lot.perTick>budget)throw new IllegalArgumentException("one job exceeds available power");
            for(int n=0;n<lot.runs;n++){
                while(s.queue.size()>=lanes || s.draw+lot.perTick>budget)s.finish();
                while(!s.queue.isEmpty() && s.queue.peek().until==s.time)s.finish();
                int lane=0;
                int used=0;
                for(var job:s.queue)used|=1<<job.lane;
                while((used&(1<<lane))!=0)lane++;
                s.draw+=lot.perTick;
                s.peak=Math.max(s.peak,s.draw);
                s.queue.add(new Active(lane,s.time+lot.ticks,lot));
                s.work=Math.addExact(s.work,(long)lot.ticks*lot.perTick);
                s.runs++;
            }
        }
        while(!s.queue.isEmpty())s.finish();
        return new Summary(s.runs,s.time,s.work,s.peak,s.unloads,Collections.unmodifiableMap(s.metals));
    }
}
