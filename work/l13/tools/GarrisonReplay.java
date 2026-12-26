import dev.expedition.bridge.domain.GarrisonSight;
import static dev.expedition.bridge.domain.GarrisonSight.*;
import java.util.*;

/** Deterministic workload for the real queue. All pairs already passed range,
 * identity and chunk checks. These are simulated sight results, not TPS. */
class GarrisonReplay {
    static final int OPEN=100;
    static String run(int pockets,int units,int players,boolean moving){
        var q=new GarrisonSight();
        var woke=new HashSet<UUID>();
        int baseline=0,peak=0,first=-1,last=-1;
        for(int tick=0;tick<OPEN+120;tick++){
            for(int p=1;p<=pockets;p++)for(int u=1;u<=units;u++){
                var unit=new UUID(p,u);
                if((tick+u)%5!=0||woke.contains(unit))continue;
                for(int v=1;v<=players;v++){
                    q.request(new UUID(p,0),new Pair(unit,new UUID(p,-v)),eyes(u,v,tick,moving),tick);
                    if(tick<OPEN)baseline++;
                }
            }
            int now=tick;
            int[] count=new int[1+pockets];
            q.drain(tick,(p,pair)->{
                var unit=pair.unit();
                long i=p.getMostSignificantBits();
                if(i!=unit.getMostSignificantBits()||i!=pair.player().getMostSignificantBits())
                    throw new AssertionError("crossed pocket");
                if(woke.contains(unit))return new Evaluation(Result.INVALID,null);
                count[0]++;count[(int)i]++;
                if(now<OPEN)return new Evaluation(Result.BLOCKED,
                        eyes(unit.getLeastSignificantBits(),-pair.player().getLeastSignificantBits(),now,moving));
                woke.add(unit);
                return new Evaluation(Result.VISIBLE,null);
            });
            if(count[0]>32)throw new AssertionError("world cap");
            for(int p=1;p<=pockets;p++)if(count[p]>4)throw new AssertionError("local cap");
            peak=Math.max(peak,count[0]);
            if(!woke.isEmpty()&&first<0)first=tick;
            if(woke.size()==units*pockets&&last<0)last=tick;
        }
        long blocked=0,cached=0,visible=0;
        for(int p=1;p<=pockets;p++){
            var s=q.stats(new UUID(p,0));
            if(s.overflow()!=0||s.outstanding()!=0||s.queued()!=s.invalid()+s.blocked()+s.visible())
                throw new AssertionError("unfinished or unexpected checks");
            blocked+=s.blocked();cached+=s.cached();visible+=s.visible();
        }
        if(first<OPEN||last<first||last-OPEN>=90||visible!=pockets*units||blocked>=baseline)
            throw new AssertionError("activation or blocked work");
        return String.format(Locale.ROOT,
                "{\"pockets\":%d,\"unitsEach\":%d,\"playersEach\":%d,\"moving\":%b,"
                +"\"priorBlocked\":%d,\"blocked\":%d,\"cached\":%d,\"peak\":%d,"
                +"\"visible\":%d,\"firstDelayTicks\":%d,\"lastDelayTicks\":%d}",
                pockets,units,players,moving,baseline,blocked,cached,peak,visible,first-OPEN,last-OPEN);
    }
    static Eyes eyes(long unit,long player,int tick,boolean moving){
        return new Eyes(unit%8,0,unit/8,player,5,moving?tick%7:0);
    }
    public static void main(String[] args){
        System.out.println("["+String.join(",",run(1,12,1,false),run(1,72,2,false),
                run(1,72,2,true),run(12,72,2,true),run(1,72,6,true))+"]");
    }
}
