package dev.expedition.exchange;

import java.util.HashMap;
import java.util.Map;

/** IE accumulates positive traffic on each wire, including opposite directions.
 * These are path readings, never extra bills or additional deliveries. */
final class GridTraffic {
    static final int CAP=128;
    final Map<Object,Segment> segments=new HashMap<>();
    int multiple,parallel;
    private int offering,feeding;
    boolean truncated;

    static final class Segment {
        final int limit;
        int busy,shared,mixed,over;
        double peak,total;
        private double tick;
        private Object first;
        private int stamp=-1;
        private boolean split,second;
        Segment(int limit){this.limit=limit;}
        void visit(int now,Object source,double amount){
            if(now!=stamp){
                tick=0;
                first=source;
                stamp=now;
                busy++;
                split=second=false;
            }else{
                if(!split){shared++;split=true;}
                if(!second && source!=first){mixed++;second=true;}
            }
            if(tick<=limit && tick+amount>limit)over++;
            peak=Math.max(peak,tick+=amount);
            total+=amount;
        }
        double utilization(){return peak/limit;}
    }
    void route(int now,Object source,Object key,int limit,double amount){
        if(amount==0 || truncated)return;
        if(key==null || source==null || limit<=0 || !Double.isFinite(amount) || amount<0){
            truncated=true;return;
        }
        var segment=segments.get(key);
        if(segment==null){
            if(segments.size()>=CAP){truncated=true;return;}
            segments.put(key,segment=new Segment(limit));
        }
        if(segment.limit!=limit){truncated=true;return;}
        segment.visit(now,source,amount);
    }
    boolean offer(){return ++offering==1;}
    void feed(){feeding++;}
    void closeTick(){
        if(offering>1)multiple++;
        if(feeding>1)parallel++;
        offering=feeding=0;
    }
}
