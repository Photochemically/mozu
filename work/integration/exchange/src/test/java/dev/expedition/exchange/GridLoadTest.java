package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GridLoadTest {
    @Test void oneSourceCanReceivePartOfItsOwnOfferAcrossTwoBranches(){
        var g=new GridLoad();
        var f=new FlowCounts();
        Object in=new Object(),a=new Object(),b=new Object();
        for(Object port:new Object[]{in,a,b})assertTrue(g.attach(port,256));
        g.begin(in);
        g.wire(in,true,80);g.wire(a,true,79);g.wire(b,true,76);g.wire(in,false,240);
        f.wire(true,235,235);f.wire(false,240,240);
        assertTrue(g.consistent(f));
        assertEquals(80,g.local);
        assertEquals(155,g.remote);
        assertEquals(5,f.loss());
        assertEquals(0,g.pushed+g.pulled);
        g.load(a,false,79,79);g.load(b,true,120,50);g.closeTick();
        assertEquals(129,g.peak);
        assertEquals(1,g.loaded);
        assertTrue(g.ports.get(in).balanced(176));
        assertTrue(g.ports.get(a).balanced(256));
        assertTrue(g.ports.get(b).balanced(230));
        assertFalse(g.ports.get(b).balanced(229));
    }
    @Test void alternatingBranchesCanHideIndividualStopsOnAContinuouslyLoadedNetwork(){
        var g=new GridLoad();
        Object a=new Object(),b=new Object();
        g.attach(a,0);g.attach(b,0);
        for(int t=0;t<8;t++){
            var key=t%2==0?a:b;
            g.load(key,true,25,20);
            g.load(key,false,10,10);
            g.load(key==a?b:a,false,25,0);
            g.closeTick();
        }
        assertEquals(8,g.longest);
        assertEquals(0,g.interruptions);
        for(var port:g.ports.values()){
            assertEquals(4,port.loaded);
            assertEquals(1,port.longest);
            assertEquals(30,port.peak);
            assertTrue(port.balanced(120));
        }
        assertEquals(4,g.ports.get(a).interruptions(8));
        assertEquals(3,g.ports.get(b).interruptions(8));
    }
    @Test void oldStockIsNotCurrentWireTrafficAndGapsCountOnce(){
        var g=new GridLoad();
        Object port=new Object();
        g.attach(port,0);
        for(int n:new int[]{0,32,48,0,0,12,20,24}){
            g.load(port,true,50,n);
            g.closeTick();
        }
        assertEquals(5,g.loaded);
        assertEquals(3,g.longest);
        assertEquals(1,g.interruptions);
        assertEquals(48,g.peak);
        assertEquals(136,g.pulled);
        var detail=g.ports.get(port);
        assertEquals(g.longest,detail.longest);
        assertEquals(g.loaded,detail.loaded);
        assertEquals(g.peak,detail.peak);
        assertEquals(g.interruptions,detail.interruptions(8));
        assertTrue(g.ports.get(port).balanced(136));
        assertTrue(g.consistent(new FlowCounts()));
    }
    @Test void oneReceiverCanAlsoSupplyAnotherSourceInTheSameTick(){
        var g=new GridLoad();
        var f=new FlowCounts();
        Object a=new String("connector"),b=new String("connector");
        g.attach(a,100);g.attach(b,100);
        g.begin(a);g.wire(b,true,31);g.wire(a,false,32);
        g.begin(b);g.wire(a,true,29);g.wire(b,true,10);g.wire(b,false,40);
        f.wire(true,70,70);f.wire(false,72,72);
        assertTrue(g.consistent(f));
        assertEquals(10,g.local);
        assertEquals(60,g.remote);
        assertEquals(41,g.ports.get(b).received());
        assertEquals(29,g.ports.get(a).received());
    }
    @Test void unknownTerminalsAndOutOfOrderEventsDisableBranchClaims(){
        var g=new GridLoad();
        Object p=new Object();
        g.attach(p,256);
        g.wire(p,true,1);
        assertTrue(g.incomplete);
        var second=new GridLoad();
        second.attach(p,256);second.begin(p);
        second.wire(new Object(),true,10);
        assertTrue(second.incomplete);
        var third=new GridLoad();
        third.attach(p,256);third.load(p,true,10,11);
        assertFalse(third.consistent(new FlowCounts()));
    }
    @Test void capStopsBeforeAllocatingAdditionalEndpoints(){
        var g=new GridLoad();
        for(int i=0;i<64;i++)assertTrue(g.attach(new Object(),123));
        assertFalse(g.attach(new Object(),123));
        assertEquals(64,g.ports.size());
        assertTrue(g.incomplete);
    }
    @Test void failedDebitCannotMasqueradeAsWireLoss(){
        var g=new GridLoad();
        Object p=new Object();
        g.attach(p,256);g.begin(p);
        g.wire(p,true,60);g.wire(p,false,60);
        var f=new FlowCounts();
        f.wire(true,60,60);f.wire(false,61,60);
        assertFalse(g.consistent(f));
    }
}
