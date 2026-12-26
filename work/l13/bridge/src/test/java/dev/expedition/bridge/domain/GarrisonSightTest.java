package dev.expedition.bridge.domain;
import static dev.expedition.bridge.domain.GarrisonSight.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class GarrisonSightTest {
    private final GarrisonSight q=new GarrisonSight();
    static UUID id(int v){return new UUID(0,v);}
    static Pair pair(int unit,int player){return new Pair(id(unit),id(player));}
    static Eyes at(int v){return new Eyes(1,2,3,4,5,v);}
    static Evaluation visible(){return new Evaluation(Result.VISIBLE,null);}
    @Test void denseKeepAgainstTwoPlayersMakesProgressUnderRecurringOffers(){
        var done=new HashSet<UUID>();
        for(int tick=0;tick<40;tick++){
            if(tick%5==0)for(int n=0;n<72;n++)for(int player=80;player<82;player++){
                var p=pair(n,player);
                if(!done.contains(p.unit()))q.request(id(0),p,at(0),tick);
            }
            int before=done.size();
            q.drain(tick,(key,p)->{assertTrue(done.add(p.unit()));return visible();});
            assertTrue(done.size()-before<=4);
            q.drain(tick,(key,p)->fail("second drain in same tick"));
        }
        assertEquals(72,done.size());
        var stats=q.stats(id(0));
        assertEquals(144,stats.queued());
        assertEquals(72,stats.visible());
        assertEquals(72,stats.invalid());
        assertEquals(4,stats.peak());
        assertTrue(stats.repeated()>0);
        assertEquals(0,stats.outstanding());
    }
    @Test void roundRobinLeavesRoomForNewPocketsAndCapsWorldWork(){
        for(int pocket=0;pocket<12;pocket++)for(int n=0;n<9;n++)q.request(id(pocket),pair(n,9),at(0),0);
        var order=new ArrayList<UUID>();
        q.drain(0,(key,p)->{order.add(key);return visible();});
        assertEquals(32,order.size());
        q.drain(1,(key,p)->{order.add(key);return visible();});
        assertEquals(64,order.size());
        assertEquals(id(8),order.get(32));
        assertEquals(12,new HashSet<>(order).size());
    }
    @Test void onlyStationaryObstructionIsCachedAndAlwaysExpires(){
        var p=pair(1,2);
        for(int tick:new int[]{0,5,10,15,16,17,18}){
            int z=tick<16?0:1;
            q.request(id(3),p,at(z),tick);
            q.drain(tick,(key,subject)->tick<16?new Evaluation(Result.BLOCKED,at(z)):visible());
        }
        var stats=q.stats(id(3));
        assertEquals(2,stats.cached());
        assertEquals(2,stats.blocked());
        assertEquals(3,stats.visible());
    }
    @Test void staleAndUnloadedChecksCannotWakeOrCache(){
        var key=id(4);
        q.request(key,pair(1,2),at(0),1);
        q.drain(6,(k,p)->fail("expired offer"));
        for(int tick=7;tick<=9;tick++){
            q.request(key,pair(1,2),at(0),tick);
            var result=tick==7?Result.UNLOADED:tick==8?Result.INVALID:Result.VISIBLE;
            q.drain(tick,(k,p)->new Evaluation(result,null));
        }
        assertEquals(new Stats(4,0,0,0,0,2,1,0,1,1),q.stats(key));
    }
    @Test void overflowDoesNotDisplaceOlderWork(){
        for(int n=0;n<513;n++)q.request(id(1),pair(n,600),at(0),1);
        assertEquals(512,q.stats(id(1)).outstanding());
        assertEquals(1,q.stats(id(1)).overflow());
        q.drain(1,(k,p)->{assertTrue(p.unit().getLeastSignificantBits()<4);return visible();});
        q.request(id(1),pair(512,600),at(0),2);
        assertEquals(509,q.stats(id(1)).outstanding());
    }

    @Test void blockedPlayerDoesNotHideAnotherAndVisibleCancelsOnlySameUnit(){
        for(int n=0;n<2;n++)for(int p=0;p<20;p++)q.request(id(0),pair(n,p),at(p),0);
        var seen=new ArrayList<Pair>();
        q.drain(0,(k,p)->{
            seen.add(p);
            return p.player().equals(id(0))?new Evaluation(Result.BLOCKED,at(0)):visible();
        });
        assertEquals(List.of(pair(0,0),pair(0,1),pair(1,0),pair(1,1)),seen);
        var stats=q.stats(id(0));
        assertEquals(2,stats.visible());
        assertEquals(36,stats.invalid());
        assertEquals(0,stats.outstanding());
    }
}
