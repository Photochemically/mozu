package dev.expedition.exchange;

import java.util.IdentityHashMap;
import java.util.Map;

/** One observer's loaded endpoints. Never traverse network paths during an energy callback. */
final class GridLoad {
    static final int MAX_PORTS=64;
    final Map<Object,Port> ports=new IdentityHashMap<>();
    private Object source;
    final GridTraffic traffic=new GridTraffic();
    boolean incomplete;
    long local,remote,pushed,pulled,deposited;
    int partialInputs,blockedInputs;
    int loaded,interruptions,longest,current;
    long peak;
    private long tick;
    private int elapsed;

    static final class Port {
        final int initialFree,initialPending;
        long deposited;
        long sent,local,remote,pushed,pulled;
        private int last=-1,streak,gaps;
        private long thisTick;
        int loaded,longest;
        int ready,first,feeding,multiReceipt;
        private int offeredAt=-1,paidAt=-1,receivedAt=-1;
        private Object sender;
        void receive(int now,Object source){
            if(receivedAt!=now){receivedAt=now;sender=source;}
            else if(sender!=null && sender!=source){multiReceipt++;sender=null;}
        }
        long peak;
        // Stamp only positive transfers. Repeated pushes and pulls in a tick share one peak.
        void record(int now,int amount){
            if(amount==0)return;
            if(last!=now){
                if(last>=0 && last+1<now){gaps++;streak=0;}
                longest=Math.max(longest,++streak);
                loaded++;
                last=now;
                thisTick=0;
            }
            thisTick+=amount;
            peak=Math.max(peak,thisTick);
        }
        int interruptions(int ticks){return gaps+(last>=0 && last<ticks-1?1:0);}
        Port(int free,int pending){initialFree=free;initialPending=pending;}
        boolean pendingMatches(int now){return now>=0 && deposited-sent==(long)now-initialPending;}
        long received(){return local+remote;}
        long output(){return pushed+pulled;}
        long change(){return received()-output();}
        boolean balanced(int free){return free>=0 && change()==(long)initialFree-free;}
    }
    boolean attach(Object key,int free){return attach(key,free,0);}
    boolean attach(Object key,int free,int pending){
        if(key==null || pending<0 || free<0 || ports.size()>=MAX_PORTS || ports.containsKey(key)){
            incomplete=true;
            return false;
        }
        ports.put(key,new Port(free,pending));
        return true;
    }
    // IE visits the available supply once per source, before listing all of its sinks.
    void begin(Object key){source=key;}
    void begin(Object key,int available){
        source=key;
        if(incomplete || available==0)return;
        var port=ports.get(key);
        if(port==null || available<0 || port.offeredAt==elapsed){incomplete=true;return;}
        port.offeredAt=elapsed;
        port.ready++;
        if(traffic.offer())port.first++;
    }
    void route(Object cable,int limit,double amount){
        if(!incomplete)traffic.route(elapsed,source,cable,limit,amount);
    }
    void wire(Object key,boolean sink,int moved){
        if(incomplete)return;
        var port=ports.get(key);
        if(port==null || moved<0 || !ports.containsKey(source)){
            incomplete=true;
            return;
        }
        if(sink && moved>0)port.receive(elapsed,source);
        if(!sink){
            if(source!=key)incomplete=true;
            if(moved>0 && port.paidAt!=elapsed){
                port.paidAt=elapsed;
                port.feeding++;
                traffic.feed();
            }
            port.sent+=moved;
            source=null;
        }else if(source==key){
            port.local+=moved;
            local+=moved;
        }else{
            port.remote+=moved;
            remote+=moved;
        }
    }
    void deposit(Object key,int offered,int moved){
        var port=ports.get(key);
        if(port==null || offered<=0 || moved<0 || moved>offered){incomplete=true;return;}
        if(moved==0)blockedInputs++;
        else if(moved<offered)partialInputs++;
        port.deposited+=moved;
        deposited+=moved;
    }
    void load(Object key,boolean pull,int offer,int moved){
        var port=ports.get(key);
        if(port==null || moved<0 || moved>offer){incomplete=true;return;}
        if(pull){
            port.pulled+=moved;
            pulled+=moved;
        }else{
            port.pushed+=moved;
            pushed+=moved;
        }
        port.record(elapsed,moved);
        tick+=moved;
    }
    void closeTick(){
        elapsed++;
        traffic.closeTick();
        source=null;
        if(tick>0){
            loaded++;
            longest=Math.max(longest,++current);
            peak=Math.max(peak,tick);
        }else{
            if(current>0)interruptions++;
            current=0;
        }
        tick=0;
    }
    boolean consistent(FlowCounts flow){
        if(incomplete || !flow.reliable() || local+remote!=flow.wireReceived)return false;
        long sent=0;
        for(var port:ports.values())sent+=port.sent;
        return sent==flow.wireTaken;
    }
}
