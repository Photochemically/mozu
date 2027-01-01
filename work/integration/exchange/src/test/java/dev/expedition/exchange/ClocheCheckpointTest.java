package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClocheCheckpointTest {
    @Test void loadedIdleAndFullMachinesStayClean() {
        var c = new ClocheCheckpoint();
        assertFalse(c.changed(258,5742,4336,3750,0,0,0,0));
        assertFalse(c.changed(258,5742,4336,3750,0,0,0,0));
        assertTrue(c.changed(600,5400,0,3750,64,64,64,64));
        assertFalse(c.changed(600,5400,0,3750,64,64,64,64));
    }

    @Test void productionSurvivesPowerRefillAndOutputRemoval() {
        var c = new ClocheCheckpoint();
        assertFalse(c.changed(599,5401,16000,3750,0,0,0,0));
        assertTrue(c.changed(0,5400,16000,3750,2,0,0,0));
        assertTrue(c.changed(0,5400,16000,3750,0,0,0,0));
        assertTrue(c.changed(0,5399,16000,3750,0,0,0,0));
        assertTrue(c.changed(0.5f,5399,16000,3750,0,0,0,0));
        assertTrue(c.changed(0.5f,5399,15992,3750,0,0,0,0));
        assertTrue(c.changed(0.5f,5399,15992,3500,0,0,0,0));
    }

    @Test void allFourOutputLanesAndNeighbouringMachinesAreIndependent() {
        var left = new ClocheCheckpoint();
        var right = new ClocheCheckpoint();
        assertFalse(left.changed(0,0,0,0,1,0,0,0));
        assertFalse(right.changed(0,0,0,0,1,0,0,0));
        assertTrue(left.changed(0,0,0,0,0,1,0,0));
        assertTrue(left.changed(0,0,0,0,0,0,1,0));
        assertTrue(left.changed(0,0,0,0,0,0,1,1));
        assertTrue(left.changed(0,0,0,0,0,0,1,0));
        assertFalse(right.changed(0,0,0,0,1,0,0,0));
    }
}
