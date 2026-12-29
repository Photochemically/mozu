package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlantMeterTest {
    @Test void acceleratedAndParallelSlotsAreNotExtraWallTicks(){
        var m=new PlantSample();
        m.draw(80);m.draw(240);
        m.finish();m.finish();
        m.fill(16);m.fill(12);
        m.closeTick();
        assertEquals(1,m.busy);
        assertEquals(320,m.used);
        assertEquals(2,m.batches);
        assertEquals(28,m.filledMb);
    }
    @Test void measuredRatesIncludeServerDelayAndUseTheEntireWindow(){
        assertEquals(16.0,PlantSample.rate(480,30000000000L));
        assertEquals(8.0,PlantSample.rate(480,60000000000L));
        assertEquals(0.5,PlantSample.rate(1,2000000000L));
        assertThrows(IllegalArgumentException.class,()->PlantSample.rate(1,0));
    }
    @Test void partialPaymentWindowsIncludeTheInitialCreditAndUnspentEnd(){
        var m=new PlantSample();
        for(int i=0;i<3;i++){m.deliver(4096,4040);m.closeTick();}
        m.deliver(4096,4096);m.closeTick();
        assertEquals(0,m.clockDifference(3,0));
        m.charge(40);m.deliver(4096,0);m.closeTick();
        m.charge(0);
        assertEquals(0,m.clockDifference(3,9));
        assertEquals(40,m.burned);
        assertEquals(1,m.clockDifference(3,8));
        assertEquals(-1,m.clockDifference(2,9));
    }
    @Test void zeroAcceptanceIsNotWasteAndPartialAcceptanceIs(){
        var m=new PlantSample();
        m.deliver(4096,4096);m.closeTick();
        assertEquals(1,m.blocked);
        assertEquals(0,m.busy+m.spill+m.sent);
        m.deliver(4096,4000);m.closeTick();
        assertEquals(96,m.sent);
        assertEquals(4000,m.spill);
        assertEquals(1,m.busy);
        assertThrows(IllegalArgumentException.class,()->m.deliver(4096,-1));
    }
    @Test void idleAtStartAndUnfinishedDowntimeAreNotRestarts(){
        var m=new PlantSample();
        m.closeTick();m.draw(80);m.closeTick();
        assertEquals(0,m.restarts);
        m.closeTick();m.closeTick();m.finish();m.closeTick();
        m.closeTick();m.closeTick();m.closeTick();
        assertEquals(1,m.restarts);
        assertEquals(3,m.longestGap);
        assertEquals(2,m.busy);
    }
    @Test void sharedMachineCountsOncePerWatcherAndCannotMigrateToAnEqualReplacement(){
        var index=new PlantSample.Index();
        var a=new PlantSample();
        var b=new PlantSample();
        var key=new String("machine");
        var other=new String("machine");
        index.add(key,a);index.add(key,b);index.add(key,a);
        assertTrue(index.lookup(other).isEmpty());
        for(var m:index.lookup(key))m.draw(10);
        index.remove(key,b);
        for(var m:index.lookup(key))m.draw(20);
        assertEquals(30,a.used);
        assertEquals(10,b.used);
        index.remove(key,a);
        assertTrue(index.lookup(key).isEmpty());
        index.add(other,b);index.clear();
        assertTrue(index.lookup(other).isEmpty());
    }
}
