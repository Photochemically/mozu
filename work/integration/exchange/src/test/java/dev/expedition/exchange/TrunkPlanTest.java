package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TrunkPlanTest {
    private final GridPath line=new GridPath(16,16,8192,1024,.025);
    @Test void priorityChangesGeneratorShareWithoutCreatingEnergy(){
        var a=TrunkPlan.run(line,768,512,256,640,false);
        var b=TrunkPlan.run(line,768,512,256,640,true);
        assertEquals(921600,a.paidA());
        assertEquals(614400,b.paidB());
        assertEquals(395616,a.paidA()-b.paidA());
        assertEquals(37,b.delivered()-a.delivered());
        assertEquals(1959,a.missedA()+a.missedB());
        assertEquals(1922,b.missedA()+b.missedB());
        assertEquals(1200,a.contested());
        assertFalse(a.overloaded());
    }
    @Test void energyAndDemandConservedForBothSourceOrders(){
        for(int length:new int[]{1,16,32,256})
        for(int sourceA:new int[]{0,1,256,768,100000})
        for(int sourceB:new int[]{0,1,512,100000})
        for(int load:new int[]{0,1,1024,100000})
        for(boolean reverse:new boolean[]{false,true}){
            var p=new GridPath(length,16,8192,1024,.025);
            var r=TrunkPlan.run(p,sourceA,sourceB,load,load/2,reverse);
            assertEquals(1200,r.ticks());
            assertEquals(1200L*(sourceA+sourceB),r.supplied()+r.refused());
            assertEquals(r.supplied(),r.loss()+r.delivered()+r.buffered());
            assertEquals(1200L*load,r.takenA()+r.missedA());
            assertEquals(1200L*(load/2),r.takenB()+r.missedB());
            assertTrue(r.loss()>=0 && r.buffered()<=6*1024);
            assertTrue(r.contested()<=r.parallel());
            if(sourceA==0 || sourceB==0)assertEquals(0,r.parallel());
        }
    }
    @Test void fullReceivingBuffersRetainUnusedSupply(){
        var r=TrunkPlan.run(line,1024,1024,0,0,false);
        assertEquals(0,r.delivered());
        assertTrue(r.refused()>0 && r.heldA()>0 && r.heldB()>0);
        assertEquals(6*1024,r.buffered());
    }
    @Test void burnEndsWindowAfterTheOverloadedTick(){
        var r=TrunkPlan.run(new GridPath(16,16,256,256,0),256,256,256,256,false);
        assertTrue(r.overloaded());
        assertEquals(2,r.ticks());
        assertTrue(r.peak()>256);
        assertEquals(512L*r.ticks(),r.supplied()+r.refused());
        assertEquals(r.supplied(),r.delivered()+r.loss()+r.buffered());
    }
    @Test void noRouteToRemoteSinks(){
        var r=TrunkPlan.run(new GridPath(256,16,256,256,.1),256,256,256,256,true);
        assertEquals(0,r.peak());
        assertEquals(0,r.delivered());
        assertEquals(0,r.contested());
        assertEquals(1200L*256,r.missedA());
        assertThrows(IllegalArgumentException.class,()->TrunkPlan.run(line,1,1,-1,1,false));
        assertThrows(IllegalArgumentException.class,()->TrunkPlan.run(new GridPath(8,8,256,256,0),1,1,1,1,true));
    }
}
