package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GridTrafficTest {
    @Test void sharedCableCountsBothDirectionsButNotAsAnotherDelivery(){
        var g=new GridLoad();
        Object a=new Object(),b=new Object(),sink=new Object(),trunk=new Object();
        for(var port:new Object[]{a,b,sink})g.attach(port,256);
        g.begin(a,128);
        g.route(trunk,200,80.5);
        g.wire(sink,true,78);
        g.route(trunk,200,40.5);
        g.wire(b,true,39);
        g.wire(a,false,125);
        g.begin(b,99);
        g.route(trunk,200,80.25);
        g.wire(sink,true,79);
        g.wire(b,false,83);
        g.closeTick();
        var line=g.traffic.segments.get(trunk);
        assertEquals(1,line.shared);
        assertEquals(1,line.mixed);
        assertEquals(1,line.over);
        assertEquals(201.25,line.peak);
        assertEquals(1,g.ports.get(sink).multiReceipt);
        assertEquals(1,g.traffic.parallel);
        assertEquals(1,g.ports.get(a).first);
        assertEquals(196,g.remote);
    }
    @Test void aLaterFeederCanWaitAndAnIdleConnectorDoesNotWin(){
        var g=new GridLoad();
        Object a=new Object(),b=new Object();
        g.attach(a,20);g.attach(b,20);
        g.begin(a,20);g.wire(b,true,20);g.wire(a,false,20);
        g.begin(b,20);g.closeTick();
        g.begin(a,0);g.begin(b,20);g.wire(a,true,20);g.wire(b,false,20);g.closeTick();
        assertEquals(1,g.traffic.multiple);
        assertEquals(0,g.traffic.parallel);
        assertEquals(1,g.ports.get(b).first);
        assertEquals(2,g.ports.get(b).ready);
        assertEquals(1,g.ports.get(b).feeding);
        assertEquals(0,g.ports.get(a).multiReceipt);
    }
    @Test void equalToLimitIsSafeAndDistinctTicksDoNotCreateFalseOverload(){
        var g=new GridTraffic();
        Object source=new Object();
        g.route(0,source,"a",100,50);
        g.route(0,source,new String("a"),100,50);
        g.route(1,new Object(),"a",100,100);
        var s=g.segments.get("a");
        assertEquals(2,s.busy);
        assertEquals(1,s.shared);
        assertEquals(0,s.mixed);
        assertEquals(0,s.over);
        assertEquals(1,s.utilization());
    }
    @Test void preexistingFeederChargeIsNotAnInjectionAndRejectedOffersNeverAccumulate(){
        var g=new GridLoad();
        Object port=new Object();
        g.attach(port,100,50);
        g.begin(port,50);
        g.wire(port,false,45);
        g.deposit(port,100,90);
        g.deposit(port,100,0);
        g.deposit(port,100,0);
        assertEquals(90,g.deposited);
        assertEquals(2,g.blockedInputs);
        assertEquals(1,g.partialInputs);
        assertTrue(g.ports.get(port).pendingMatches(95));
        assertFalse(g.ports.get(port).pendingMatches(90));
        g.deposit(port,1,2);
        assertTrue(g.incomplete);
    }
    @Test void detailsAreBoundedAndFailuresDoNotRemoveEndpointCounters(){
        var g=new GridLoad();
        Object source=new Object();
        g.attach(source,256);
        g.begin(source,256);
        for(int i=0;i<=GridTraffic.CAP;i++)g.route(new Object(),100,5);
        assertTrue(g.traffic.truncated);
        assertEquals(GridTraffic.CAP,g.traffic.segments.size());
        g.wire(source,true,128);
        assertEquals(128,g.local);
        var bad=new GridTraffic();
        bad.route(0,source,"a",100,Double.NaN);
        assertTrue(bad.truncated);
    }
}
