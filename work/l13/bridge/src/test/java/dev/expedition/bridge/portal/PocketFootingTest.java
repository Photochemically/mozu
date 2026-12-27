package dev.expedition.bridge.portal;

import static dev.expedition.bridge.portal.PocketImpact.*;
import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class PocketFootingTest {
    private static final AABB PLATFORM=new AABB(214.2,72,229.2,214.8,73.8,229.8);
    @Test void standingOnAndPushedIntoTheSameFloorAreDifferent() {
        for(double offset:new double[]{0,-.00000001,-.3,-2}){
            var actual=scan(PLATFORM.move(0,offset,0),p->p.getY()==71?Body.FULL:Body.AIR);
            assertEquals(offset<-.01?Body.FULL:Body.AIR,actual);
        }
    }
    @Test void centreClearDoesNotRuleOutHeadOrBodyClippingANeighbor() {
        var edge=PLATFORM.move(-214.5,0,0);
        assertEquals(Body.FULL,scan(edge,p->p.getX()==-1&&p.getY()==73?Body.FULL:Body.AIR));
        assertEquals(Body.UNAVAILABLE,scan(edge,p->p.getX()==-1?Body.UNAVAILABLE:Body.MIXED));
        assertEquals(Body.MIXED,scan(edge,p->p.getX()==-1?Body.AIR:Body.MIXED));
    }
    @Test void hugeBodiesDoNotTriggerUnboundedReads() {
        assertEquals(Body.UNAVAILABLE,scan(PLATFORM.inflate(1000),p->fail()));
    }
}
