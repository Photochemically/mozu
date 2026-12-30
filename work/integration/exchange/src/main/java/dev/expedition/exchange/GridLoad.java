package dev.expedition.exchange;

import java.util.IdentityHashMap;
import java.util.Map;

/** One observer's loaded endpoints. Never traverse network paths during an energy callback. */
final class GridLoad {
    static final int MAX_PORTS=64;
    final Map<Object,Port> ports=new IdentityHashMap<>();
    private Object source;
    boolean incomplete;
    long local,remote,pushed,pulled;
    int loaded,interruptions,longest,current;
    long peak;
    private long tick;
    private int elapsed;

    static final class Port {
        final int initialFree;
        long sent,local,remote,pushed,pulled;
        private int last=-1,streak,gaps;
        private long thisTick;
        int loaded,longest;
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
        Port(int free){initialFree=free;}
        long received(){return local+remote;}
        long output(){return pushed+pulled;}
        long change(){return received()-output();}
        boolean balanced(int free){return free>=0 && change()==(long)initialFree-free;}
    }
    boolean attach(Object key,int free){
        if(key==null || free<0 || ports.size()>=MAX_PORTS || ports.containsKey(key)){
            incomplete=true;
            return false;
        }
        ports.put(key,new Port(free));
        return true;
    }
    // IE visits the available supply once per source, before listing all of its sinks.
    void begin(Object key){source=key;}
    void wire(Object key,boolean sink,int moved){
        if(incomplete)return;
        var port=ports.get(key);
        if(port==null || moved<0 || !ports.containsKey(source)){
            incomplete=true;
            return;
        }
        if(!sink){
            if(source!=key)incomplete=true;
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
