package dev.expedition.bridge.portal;

import static dev.expedition.bridge.portal.GarrisonRoute.*;
import java.util.*;

/** Feed the shipping request queue without loading Minecraft. One wave of already
 * stalled units per pocket. First player has the first N-P+1 requests, each
 * remaining player has just one. All pending requests stay valid and refresh
 * before dispatch every ten ticks. Does not measure ticks per second or movement. */
public final class PursuitReplay {
    static final int UNITS=72;
    static String replay(int pockets,int players){
        if(pockets!=1&&pockets%GLOBAL!=0||players<1||players>UNITS)throw new IllegalArgumentException();
        var queue=new GarrisonRoute.Queue();
        var pending=new LinkedHashMap<UUID,Ticket>();
        var first=new HashMap<UUID,Integer>();
        var fifo=new HashMap<UUID,Integer>();
        int stride=Math.max(1,pockets/GLOBAL);
        for(int p=1;p<=pockets;p++)for(int u=1;u<=UNITS;u++){
            var unit=new UUID(p,u);
            var target=new UUID(p,-Math.max(1,u-UNITS+players));
            pending.put(unit,new Ticket(new UUID(p,0),unit,target,0));
            // Old FIFO in each pocket, same world cap and round-robin between pockets.
            fifo.putIfAbsent(target,(p-1)/GLOBAL+(u-1)*stride);
        }
        int peak=0,done=0;
        for(int tick=0;tick<UNITS*stride&&!pending.isEmpty();tick++){
            if(tick%10==0)for(var t:pending.values())
                queue.offer(new Ticket(t.pocket(),t.unit(),t.target(),tick));
            int now=tick;
            var active=new HashSet<UUID>();
            queue.run(now,t->{
                var original=pending.remove(t.unit());
                if(original==null||!original.target().equals(t.target())||!original.pocket().equals(t.pocket())
                        ||!active.add(t.pocket()))throw new AssertionError("wrong owner or duplicate dispatch");
                first.putIfAbsent(t.target(),now);
                return Outcome.STARTED;
            });
            if(active.size()>GLOBAL)throw new AssertionError("world budget");
            peak=Math.max(peak,active.size());
            done=now;
        }
        for(int p=1;p<=pockets;p++){
            var row=queue.stats(new UUID(p,0));
            if(row.pending()!=0||row.stale()!=0||row.overflow()!=0||row.offered()!=UNITS||row.started()!=UNITS)
                throw new AssertionError("unfinished wave");
        }
        int latency=Collections.max(first.values());
        if(!pending.isEmpty()||!first.keySet().equals(fifo.keySet())||latency!=players*stride-1||done!=UNITS*stride-1)
            throw new AssertionError("fairness");
        return String.format(Locale.ROOT,
                "{\"pockets\":%d,\"unitsEach\":%d,\"playersEach\":%d,\"peak\":%d,"
                +"\"fifoLastPlayerFirstTick\":%d,\"lastPlayerFirstTick\":%d,\"allServedTick\":%d}",
                pockets,UNITS,players,peak,Collections.max(fifo.values()),latency,done);
    }
    public static void main(String[] args){
        for(int pockets:new int[]{1,12})for(int players:new int[]{1,3,6})
            System.out.println(replay(pockets,players));
    }
}
