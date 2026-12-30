package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PumpLedgerTest {
    @Test void forwardingDoesNotDrainTheTankTwice(){
        var p=new PumpLedger();
        p.transfer(true,1000,400);
        p.intake(400,400);
        p.tick();
        assertTrue(p.balanced(150,150));
        assertEquals(400,p.sent());
        assertEquals(1,p.partial);
        assertEquals(0,p.spent());
        assertEquals(1,p.flowTicks);
    }
    @Test void refusalAfterPressurizationStillCostsPower(){
        var p=new PumpLedger();
        p.energy(1,5,5);
        p.transfer(true,500,0);
        p.intake(0,0);
        p.tick();
        assertEquals(1,p.refused);
        assertEquals(5,p.spent());
        assertEquals(1,p.paidIdle);
        assertEquals(0,p.sent());
        assertEquals(0,p.fullStops);
        assertTrue(p.balanced(0,0));
    }
    @Test void worldAndExternalFluidChangesAreIndependentOfPressureServices(){
        var p=new PumpLedger();
        p.world=1000;
        p.entered=80;
        p.extracted=160;
        p.energy(0,250,250);
        p.energy(1,5,5);
        p.energy(2,5,3);
        p.transfer(false,1020,800);
        p.transfer(true,120,120);
        p.intake(120,120);
        p.tick();
        assertTrue(p.balanced(100,220));
        assertEquals(1,p.shortPower);
        assertEquals(258,p.spent());
        assertEquals(920,p.sent());
        assertEquals(0,p.paidIdle);
        assertFalse(p.balanced(100,219));
    }
    @Test void failedPullsAndBrokenReceiptsInvalidateUnitCost(){
        var p=new PumpLedger();
        p.transfer(true,150,120);
        p.intake(120,70);
        assertFalse(p.balanced(0,0));
        p.transfer(false,100,200);
        p.energy(0,5,-1);
        assertEquals(3,p.mismatch);
        assertEquals(120,p.sent());
        assertEquals(0,p.spent());
    }
    @Test void onePauseSpanningSeveralTicksCountsOnce(){
        var p=new PumpLedger();
        for(int n:new int[]{0,1,0,0,0,2,0}){
            p.transfer(false,2,n);
            p.tick();
        }
        assertEquals(2,p.fullStops);
        assertEquals(3,p.peakPause);
        assertEquals(2,p.flowTicks);
        assertTrue(p.balanced(3,0));
    }
}
