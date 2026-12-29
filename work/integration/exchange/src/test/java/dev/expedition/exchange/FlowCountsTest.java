package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlowCountsTest {
    @Test void sameTickEventsAreNotDoubleCounted(){
        var m=new FlowCounts();
        m.advance(3);m.advance(1);m.advance(0);
        m.lowEnergy();m.lowEnergy();m.itemFull();m.itemFull();m.tankFull();
        m.closeTick();m.advance(1);m.closeTick();m.closeTick();
        assertEquals(2,m.peak);
        assertEquals(1,m.parallelTicks);
        assertEquals(3,m.jobs);
        assertEquals(5,m.advanced);
        assertEquals(1,m.accelerated);
        assertEquals(1,m.itemTicks);
        assertEquals(1,m.tankTicks);
        assertEquals(1,m.starvedTicks);
    }
    @Test void absentRejectPartialAndRecoveryDoNotInventThroughput(){
        var m=new FlowCounts();
        m.afterOutlet(90);
        m.openOutlet(90);m.outlet(90,0,90);m.afterOutlet(90);
        m.openOutlet(90);m.outlet(90,32,90);m.afterOutlet(58);
        m.openOutlet(58);m.outlet(58,58,58);m.afterOutlet(0);
        assertEquals(1,m.noOutlet);
        assertEquals(1,m.refused);
        assertEquals(1,m.partial);
        assertEquals(238,m.offered);
        assertEquals(90,m.accepted);
        assertEquals(2,m.peakBlock);
        assertEquals(1,m.pipeRecoveries);
    }
    @Test void emptyOrContainerOnlyIsNotARecoveryAndInvalidReportsAreExcluded(){
        var m=new FlowCounts();
        m.afterOutlet(40);m.afterOutlet(0);
        m.openOutlet(30);m.outlet(30,30,30);m.afterOutlet(0);
        m.openOutlet(80);m.outlet(80,81,80);m.afterOutlet(80);
        m.openOutlet(20);m.outlet(20,-1,20);m.afterOutlet(20);
        assertEquals(2,m.invalid);
        assertEquals(30,m.offered);
        assertEquals(30,m.accepted);
        assertEquals(0,m.pipeRecoveries);
        assertEquals(1,m.noOutlet);
    }
    @Test void containersAndPipeCanDrawInTheSameTick(){
        var m=new FlowCounts();
        m.openOutlet(2600);m.outlet(1000,50,1600);m.afterOutlet(1550);
        m.openOutlet(1550);m.afterOutlet(550);
        m.openOutlet(550);m.outlet(550,550,550);m.afterOutlet(0);
        assertEquals(2000,m.bottled);
        assertEquals(600,m.removed);
        assertEquals(0,m.outletMismatch);
        assertEquals(0,m.otherFluid(2000,600,0));
        assertEquals(30,m.otherFluid(2000,630,0));
        assertEquals(-70,m.otherFluid(2000,600,70));
    }
    @Test void misleadingReceiptDoesNotHideTankDiscrepancies(){
        var m=new FlowCounts();
        m.openOutlet(500);m.outlet(500,100,500);m.afterOutlet(450);
        assertEquals(50,m.removed);
        assertEquals(100,m.accepted);
        assertEquals(1,m.outletMismatch);
        m.openOutlet(450);m.outlet(0,0,0);m.afterOutlet(0);
        assertEquals(450,m.bottled);
        assertEquals(0,m.noOutlet);
        assertEquals(0,m.refused);
    }
    @Test void gridDistinguishesRejectionFromLineLoss(){
        var m=new FlowCounts();
        m.wire(true,500,480);m.wire(true,450,450);m.wire(false,1000,1000);
        assertTrue(m.reliable());
        assertEquals(50,m.loss());assertEquals(20,m.rejected());
        assertEquals(m.wireTaken,m.loss()+m.rejected()+m.wireReceived);
    }
    @Test void unsupportedConnectorsAndShortDebitInvalidateBalance(){
        var m=new FlowCounts();m.wire(true,500,500);
        assertFalse(m.reliable());
        m.wire(false,600,599);
        assertFalse(m.reliable());
        var other=new FlowCounts();other.wire(false,1000,1000);other.wire(true,10,-1);
        assertFalse(other.reliable());
        assertEquals(1,other.unknown);
    }
    @Test void arcOutletIsSeparateFromFreshMetalAndBlockedJobs(){
        var m=new FlowCounts();
        m.noYield();m.noYield();m.closeTick();m.closeTick();
        m.dispatch(false,1);m.dispatch(true,16);m.dispatch(false,0);
        assertEquals(1,m.noYieldTicks);
        assertEquals(1,m.mainSent);
        assertEquals(16,m.slagSent);
        assertEquals(1,m.itemRejected);
        assertEquals(0,m.recycled);
    }
    @Test void longRecoveryReportsStayBoundedAndPerObserver(){
        var m=new FlowCounts();
        for(int i=0;i<100;i++)m.recover("metal"+i,1);
        m.recover("metal1",2);
        assertEquals(13,m.recovered.size());
        assertEquals(3L,m.recovered.get("metal1"));
        assertEquals(102,m.recovered.values().stream().mapToLong(Long::longValue).sum());
        assertTrue(new FlowCounts().recovered.isEmpty());
    }
}
