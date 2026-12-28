package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.LineCost.*;

class LineCostTest {
    @Test void idleStalledAndOrdinaryPowerAreNotChargedAgain() {
        assertFalse(missedWear(false, 0));
        assertFalse(missedWear(false, 512));
        assertFalse(missedWear(true, 1));
        assertTrue(missedWear(true, 0));
    }

    @Test void synchronizedInputsShareTicksButStillPayForEachProcess() {
        var a = arc(13, 1, 204800, 400, 64);
        assertEquals(512, a.perTick());
        assertEquals(2662400, a.power());
        assertEquals(5200, a.serial());
        assertEquals(800, a.parallel());
        assertEquals(3, ELECTRODES);
        assertEquals(1, a.sets(a.parallel(), 800));
        assertEquals(7, a.sets(a.serial(), 800));
    }

    @Test void inputAndAdditiveBottlenecksLeaveRemainders() {
        assertEquals(new Arc(3, 9, 153600, 512, 300, 100), arc(21, 4, 51200, 100, 3, 6));
        assertEquals(0, arc(64, 1, 153600, 200, 16, 0, 3).runs());
        assertEquals(1, arc(21, 4, 51200, 100, 25, 25).spare());
        assertEquals(2, arc(16, 1, 153600, 200, 8, 2, 9).runs());
    }

    @Test void floorDrawPerTickBeforeMultiplying() {
        var a = arc(3, 1, 107, 10);
        assertEquals(300, a.power());
        assertEquals(10, a.perTick());
        assertEquals(0, arc(1, 1, 9, 10).power());
    }

    @Test void liquidEnergyUsesWholeStepsEvenWhenTheMixerAccelerates() {
        assertEquals(3000, draw(1,3200,500));
        assertEquals(4500, draw(3,1600,250));
        assertEquals(12800, draw(2,6400,80));
        assertThrows(IllegalArgumentException.class, () -> draw(1,3200,0));
    }

    @Test void finalPartPrecedesBladeBreak() {
        assertEquals(0, cuts(0, 5));
        assertEquals(1, cuts(1, 5));
        assertEquals(2, cuts(10, 5));
        assertEquals(3, cuts(11, 5));
        assertEquals(0, replacements(2, 10, 11, 5));
        assertEquals(2, replacements(6, 10, 11, 5));
        assertEquals(2, replacements(6, 0, 11, 5));
    }

    @Test void oilSpaceIsRequiredBeforeEveryBatch() {
        assertEquals(new Oven(32000, 24, 20000), oven(TANK, 0, 0, 64, 500));
        assertEquals(new Oven(320000, 2, 308000), oven(TANK, 64, 5000, 0, 0));
        assertEquals(new Oven(35500, 2, 23500), oven(TANK, 7, 5000, 1, 500));
        assertEquals(new Oven(12500, 6, 500), oven(TANK, 2, 5000, 5, 500));
        assertEquals(new Oven(5500, 0, 501), oven(4999, 1, 5000, 1, 500));
        assertEquals(new Oven(0, 2, 0), oven(0, 1, 0, 1, 0));
    }

    @Test void invalidBudgetsNeverIssueFreeProduct() {
        assertThrows(IllegalArgumentException.class, () -> arc(8, 4, 200, 0));
        assertThrows(IllegalArgumentException.class, () -> arc(8, 4, 200, 1, -1));
        assertThrows(IllegalArgumentException.class, () -> oven(TANK, 1, TANK+1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> replacements(5, 300, 100, 5));
        assertThrows(IllegalArgumentException.class, () -> cuts(100, 0));
        assertEquals(Long.MAX_VALUE, ceil(Long.MAX_VALUE, 1));
    }
}
