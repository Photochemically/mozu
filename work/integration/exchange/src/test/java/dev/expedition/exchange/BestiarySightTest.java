package dev.expedition.exchange;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.phys.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.BestiarySight.*;

class BestiarySightTest {
    final Vec3 eye=new Vec3(.5,1.5,.5),forward=new Vec3(0,0,1);
    Body<String> at(double distance,String id){
        return new Body<>(new AABB(.15,0,distance+.5,.85,2,distance+1),id);
    }
    @Test void rangeUsesFirstSurfaceAndRequiresPairBeyondTwentyFour(){
        for(boolean equipped:new boolean[]{false,true}){
            int limit=equipped?32:24;
            assertEquals(new Hit<>("mob",(double)limit),nearest(eye,forward,equipped,List.of(at(limit,"mob")),p->true));
            assertNull(nearest(eye,forward,equipped,List.of(at(limit+.01,"mob")),p->true));
        }
    }
    @Test void nearerBodyWinsEvenWhenNotCollectibleAndOrderIsReversed(){
        var near=at(5,"player");
        var far=at(7,"giant");
        for(var bodies:List.of(List.of(near,far),List.of(far,near)))
            assertEquals("player",nearest(eye,forward,false,bodies,p->true).value());
        assertNull(nearest(eye,forward,false,List.of(near,at(5,"mob")),p->true));
        assertNull(nearest(eye,forward,false,List.of(far,at(-.1,"mount")),p->true));
    }
    @Test void stopAtFirstUnknownOrWallAndNeverQueryPastTheBody(){
        var target=List.of(at(8,"mob"));
        var reads=new AtomicInteger();
        assertNull(nearest(eye,forward,false,target,p->{
            assertTrue(p.getZ()<=3);
            reads.incrementAndGet();
            return p.getZ()!=3;
        }));
        assertEquals(4,reads.get());
        assertNotNull(nearest(eye,forward,false,target,p->{assertTrue(p.getZ()<=8);return true;}));
        assertNull(nearest(eye,forward,false,target,p->p.getZ()!=8));
    }
    @Test void emptyMissInvalidOrOvercrowdedViewsAreNotSampled(){
        for(var v:List.of(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,0,-1),new Vec3(Double.NaN,0,0)))
            assertNull(nearest(eye,v,false,List.of(at(5,"mob")),p->fail("unexpected lookup")));
        assertNull(nearest(eye,forward,false,Collections.nCopies(LIMIT+1,at(5,"mob")),p->fail("over limit")));
    }
    @Test void nearestIsStableAcrossShuffledCrowds(){
        var random=new Random(56056);
        for(int n=0;n<500;n++){
            var bodies=new ArrayList<Body<String>>();
            bodies.add(at(3,"first"));
            for(int i=0;i<90;i++)bodies.add(at(4+random.nextDouble()*20,"other"));
            Collections.shuffle(bodies,random);
            assertEquals("first",nearest(eye,forward,false,bodies,p->true).value());
        }
    }
}
