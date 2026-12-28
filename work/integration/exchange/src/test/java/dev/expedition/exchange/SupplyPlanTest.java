package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.SupplyPlan.*;

class SupplyPlanTest {
    @Test void coldStartVersusContinuous(){
        assertEquals(new Load(1,1200),need(9*1200,12000));
        assertEquals(new Load(1,0),need(10*1200,12000));
        assertEquals(new Load(2,10800),need(11*1200,12000));
        assertEquals(new Capacity(10,0),smelt(1,12000,1200));
        assertEquals(new Capacity(0,900),smelt(3,300,1200));
        assertEquals(new Capacity(1,0),smelt(4,300,1200));
        assertEquals(new Capacity(1,1200),smelt(1,12000,10800));
        assertEquals(new Capacity(9,0),smelt(9,1200,1200));
    }

    @Test void fuelIsMinimalAtEveryStackBoundary(){
        for(int time:new int[]{1200,10800,1199})for(int burn:new int[]{300,1200,12000,737})
            for(int n=1;n<=64;n++){
                var bill=need((long)n*time,burn);
                assertTrue(bill.spareHeat()>=0 && bill.spareHeat()<burn);
                assertEquals((long)n*time,bill.pieces()*burn-bill.spareHeat());
                assertTrue(smelt(bill.pieces(),burn,time).runs()>=n);
                if(bill.pieces()>1)assertTrue(smelt(bill.pieces()-1,burn,time).runs()<n);
            }
    }

    @Test void looseGrainsAreNotRoundedUpOrSpentTwice(){
        assertEquals(new Press(0,0,8,1,0),press(8,2,2400));
        assertEquals(new Press(1,2,0,0,2400),press(9,2,2400));
        assertEquals(new Press(1,1,7,2,0),press(16,1,0));
        for(int n=1;n<=64*64;n++){
            var p=press(n,2,2400);
            assertEquals(n,p.batches()*9+p.loose());
            assertEquals(n,p.output()*4+p.batches()+p.loose());
            assertEquals(2400*p.batches(),p.energy());
            assertEquals(0,(n+p.missing())%9);
            assertTrue(p.missing()<9);
        }
    }

    @Test void sawAppliesIntegerEnergyPerTickBeforeBatching(){
        assertEquals(3200,sawEnergy(4,800,80));
        assertEquals(3200,sawEnergy(4,853,80));
        assertThrows(IllegalArgumentException.class,()->sawEnergy(1,800,0));
    }

    @Test void meanAndCapDescribeWholeStacksPerRoll(){
        assertEquals(" 每批 10% 出 2，平均 2，最多 20",secondary(2,10,.1f));
        assertEquals(" ×128",secondary(2,64,1));
        assertEquals(" 每批 12.5% 出 1，平均 0.125，最多 1",secondary(1,1,.125f));
    }

    @Test void invalidAndExcessiveEstimatesAreRejected(){
        assertThrows(IllegalArgumentException.class,()->need(1,0));
        assertThrows(IllegalArgumentException.class,()->smelt(0,1200,1200));
        assertThrows(IllegalArgumentException.class,()->press(9,0,2400));
        assertThrows(IllegalArgumentException.class,()->secondary(2,10,Float.NaN));
        assertThrows(IllegalArgumentException.class,()->secondary(2,1,1.1f));
        assertThrows(ArithmeticException.class,()->smelt(Long.MAX_VALUE,1200,1200));
        assertThrows(ArithmeticException.class,()->press(Long.MAX_VALUE,2,2400));
        assertEquals(64L*Integer.MAX_VALUE,press(576,1,Integer.MAX_VALUE).energy());
    }
}
