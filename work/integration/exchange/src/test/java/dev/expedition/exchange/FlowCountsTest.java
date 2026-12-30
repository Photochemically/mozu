package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlowCountsTest {
    @Test void directPullAndInputCanNetToZeroWithoutHidingActivity(){
        var f=new FlowCounts();
        f.port(false,1000,900,100,1000);
        f.port(true,1000,900,1000,100);
        f.port(true,1000,0,100,100);
        assertEquals(1,f.partialPulls);assertEquals(1,f.pulls);assertEquals(1,f.emptyPulls);
        assertEquals(900,f.pulled);assertEquals(900,f.injected);
        assertEquals(0,f.otherFluid(100,0,100));
    }
    @Test void downstreamReentryDuringFillIsNotAlsoCountedAsBottlingOrPipeDrain(){
        var f=new FlowCounts();
        f.openOutlet(1300);
        f.port(true,50,50,1300,1250);
        f.beginPipe();
        f.port(true,100,100,250,150);
        f.outlet(250,50,250);
        f.afterOutlet(100);
        assertEquals(0,f.outletMismatch);assertEquals(1000,f.bottled);
        assertEquals(150,f.pulled);assertEquals(50,f.removed);
        assertEquals(0,f.otherFluid(1300,0,100));
    }
    @Test void externalFillDuringPushIsNotAReceiptDiscrepancy(){
        var f=new FlowCounts();
        f.openOutlet(100);f.beginPipe();f.port(false,150,150,100,250);
        f.outlet(100,20,100);f.afterOutlet(230);
        assertEquals(20,f.removed);
        assertEquals(0,f.outletMismatch);assertEquals(0,f.otherFluid(100,0,230));
    }
    @Test void inconsistentInterfaceRemainsUnattributed(){
        var f=new FlowCounts();
        f.port(true,40,40,100,62);
        f.port(false,30,35,62,97);
        assertEquals(2,f.invalidPorts);assertEquals(0,f.pulled);assertEquals(0,f.injected);
        assertEquals(3,f.otherFluid(100,0,97));
    }
    @Test void lvSourceConnectorCanAlsoReceiveOnTheSameGrid(){
        // Two bare LV connectors. In this fixture half the offered FE stayed at the source.
        for(int length:new int[]{4,16}){
            var grid=new GridPath(length,16,2048,256,.05);
            int injected=256,local=128,remote=length==4?126:121;
            var across=grid.send(injected-local,256);
            assertEquals(remote,across.received());
            var m=new FlowCounts();
            m.wire(false,local,local);
            m.wire(true,local,local);
            m.wire(false,across.taken(),across.taken());
            m.wire(true,remote,remote);
            assertTrue(m.reliable());
            assertEquals(injected,m.wireTaken);
            assertEquals(local+remote,m.wireReceived);
            assertEquals(length==4?2:7,m.loss());
            assertEquals(0,m.rejected());
        }
    }
    @Test void eightSlotsAdvancingForEightyTicksMeasureConcurrencyPerTick(){
        var m=new FlowCounts();
        for(int tick=0;tick<80;tick++){
            for(int slot=0;slot<8;slot++)m.advance(1);
            m.closeTick();
        }
        assertEquals(8,m.peak);
        assertEquals(80,m.parallelTicks);
        assertEquals(640,m.advanced);
        assertEquals(0,m.accelerated);
    }
    @Test void partialBarrelThenRefillAndBottleConserveOil(){
        var m=new FlowCounts();
        int left=960;
        // Full barrel, then release 117 mB, block again, empty the barrel.
        for(int room:new int[]{0,117,0,12000}){
            do{
                int accepted=Math.min(50,Math.min(left,room));
                m.openOutlet(left);
                m.outlet(left,accepted,left);
                left-=accepted;
                room-=accepted;
                m.afterOutlet(left);
            }while(left>0&&room>0);
            if(room==0&&left<960)assertEquals(843,left);
        }
        assertEquals(0,left);
        m.openOutlet(1100);m.outlet(100,50,100);m.afterOutlet(50);
        m.openOutlet(50);m.outlet(50,50,50);m.afterOutlet(0);
        assertEquals(2,m.pipeRecoveries);
        assertEquals(20,m.partial);
        assertEquals(1000,m.bottled);
        assertEquals(1060,m.removed);
        assertEquals(m.removed,m.accepted);
        assertEquals(0,m.outletMismatch);
        assertEquals(-1100,m.otherFluid(0,960,0));
    }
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
