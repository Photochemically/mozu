package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BranchPlanTest {
    private static GridPath line(int length){return new GridPath(length,16,2048,256,.05);}
    @Test void defaultWorkshopExampleKeepsStartupAndConnectorBackpressureSeparate(){
        var near=new GridPath(4,16,8192,1024,.025);
        var far=FlowPlanTest.MV;
        var baseline=BranchPlan.run(near,far,512,192,320,200);
        assertEquals(286,baseline.missedA());
        assertEquals(10879,baseline.missedB());
        assertEquals(550400,baseline.missedA()+baseline.missedB()+baseline.delivered());
        var factory=new FlowPlan(PowerCycleTest.LINE,2,50,near,0);
        var diesel=BranchPlan.run(near,far,512,192,320,200,factory);
        assertEquals(43520,diesel.unavailable());
        assertEquals(62233,diesel.refused());
        assertEquals(53750,diesel.missedA()+diesel.missedB());
        assertEquals(550400,diesel.delivered()+diesel.missedA()+diesel.missedB());
        assertEquals(960,factory.burned);
    }
    @Test void twoEqualArmsShareThePowerAndDoNotDuplicateTheSource(){
        var p=new GridPath(1,16,2048,240,0);
        var r=BranchPlan.run(p,p,240,240,240,0);
        // After the 11th tick, each arm requests 240 and home requests 1.
        // 240/481 of that last FE rounds to zero. Each arm gets floor(240*240/481+.01).
        assertEquals(r.first(),r.second());
        assertEquals(240L*1200,r.supplied());
        assertEquals(239,r.returned());
        assertEquals(119,r.bufferedA());
        assertEquals(119,r.bufferedB());
        assertEquals(13+2*(1200-11),r.loss());
        assertEquals(r.supplied(),r.delivered()+r.stored()+r.loss());
        assertEquals(1200,r.shortTicks());
    }
    @Test void smallContinuousLoadsPayColdStartOnlyWhenSufficientlySupplied(){
        var r=BranchPlan.run(line(4),line(16),256,20,30,0);
        assertEquals(20,r.missedA());
        assertEquals(30,r.missedB());
        assertEquals(1,r.shortTicks());
        assertEquals(-1,r.recovery());
        assertTrue(r.loss()>0);
        assertTrue(r.refused()>0);
    }
    @Test void stoppingOneLoadDoesNotRemoveItsBufferOrStarveTheOther(){
        var normal=BranchPlan.run(line(4),line(16),256,220,180,0);
        var paused=BranchPlan.run(line(4),line(16),256,220,180,200);
        assertTrue(paused.first()>normal.first());
        assertEquals(0,paused.recovery());
        assertEquals(180L*1000,paused.second()+paused.missedB());
        assertEquals(220L*1200,paused.first()+paused.missedA());
    }
    @Test void supplyStopsAtTheFullBuffersWhenBothLoadsStop(){
        var p=new GridPath(1,16,2048,240,0);
        var r=BranchPlan.run(p,p,256,0,0,0);
        assertEquals(240*4,r.stored());
        assertEquals(0,r.delivered());
        assertEquals(r.stored(),r.supplied());
        assertEquals(0,r.shortTicks());
    }
    @Test void lossAndBufferConservationAcrossSuppliesLengthsAndPauses(){
        int count=0;
        for(int supply:new int[]{0,1,7,128,256,1024,100000})
        for(int a:new int[]{0,1,192,100000})for(int b:new int[]{0,1,320,100000})
        for(int pause:new int[]{0,200,600})for(int length:new int[]{1,4,16,64,256}){
            var r=BranchPlan.run(line(4),line(length),supply,a,b,pause);
            assertEquals(1200L*supply,r.supplied()+r.refused());
            assertEquals(r.supplied(),r.loss()+r.stored()+r.delivered());
            assertEquals(1200L*a,r.first()+r.missedA());
            assertEquals((1200L-pause)*b,r.second()+r.missedB());
            assertTrue(r.loss()>=0 && r.stored()<=1024 && r.queued()>=0);
            count++;
        }
        assertEquals(1680,count);
    }
    @Test void factorySupplyFeedsTheGridOnlyOnceAndPreservesTheStartupReserve(){
        var line=PowerCycleTest.LINE;
        var mv=FlowPlanTest.MV;
        for(int cap:new int[]{0,512,5000,100000}){
            var plant=new FlowPlan(line,2,50,mv,0);
            var r=BranchPlan.run(new GridPath(4,16,8192,1024,.025),mv,cap,192,320,200,plant);
            assertEquals(1200,plant.ticks);
            assertEquals(plant.gridInput,r.supplied());
            assertEquals(0,plant.delivered);
            assertEquals(1200L*cap,r.unavailable()+r.supplied()+r.refused());
            assertEquals(plant.initial+(long)plant.engineTicks*line.power(),
                plant.draw+plant.spill+plant.stored+r.stored()+r.delivered()+r.loss());
            assertEquals(16L*plant.batches,plant.fuel+plant.diesel+plant.burned);
            assertTrue(plant.first>0 && plant.first<1200);
            if(cap!=0)assertTrue(r.unavailable()>0 && r.delivered()>0);
            assertThrows(IllegalArgumentException.class,()->BranchPlan.run(mv,mv,cap,1,2,0,plant));
        }
    }
    @Test void noSecondDebitOnSingleLineOrColdBattery(){
        var mv=FlowPlanTest.MV;
        var plant=new FlowPlan(PowerCycleTest.LINE,2,50,mv,1);
        assertThrows(IllegalArgumentException.class,()->BranchPlan.run(mv,mv,512,192,320,0,plant));
        var cold=new FlowPlan(PowerCycleTest.LINE,2,50,mv,0);
        assertEquals(0,cold.surplus());
        assertThrows(IllegalArgumentException.class,()->cold.exportToGrid(1));
        assertThrows(IllegalArgumentException.class,()->cold.exportToGrid(-1));
    }
    @Test void unreachableOrDisconnectedBranchHasNoPhantomDelivery(){
        var r=BranchPlan.run(line(4),new GridPath(32,16,2048,256,.5),200,50,100,120);
        assertEquals(0,r.second());
        assertEquals(-1,r.recovery());
        assertEquals(108000,r.missedB());
        assertThrows(IllegalArgumentException.class,()->BranchPlan.run(line(4),line(16),1,1,1,601));
        assertThrows(IllegalArgumentException.class,()->BranchPlan.run(line(4),line(16),1,-1,1,0));
    }
}
