package dev.expedition.bridge.domain;
import static dev.expedition.bridge.domain.GarrisonWake.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class GarrisonWakeTest {
    @Test void adjacentFloorNeedsSightInBothDirections(){
        for(double dy:new double[]{-10,-4,-1.26,1.26,4,10}){
            var s=probe(256,dy);
            assertEquals(VISIBLE,s);
            assertTrue(s.allows(true,true));
            assertFalse(s.allows(true,false));
            assertFalse(s.allows(false,true));
        }
    }
    @Test void stairsAndLocalApproachDoNotRequireVisibility(){
        assertTrue(probe(28*28,1.25).allows(true,false));
        assertTrue(probe(1,-1).allows(true,false));
        assertFalse(probe(1,0).allows(false,true));
        assertFalse(probe(785,0).allows(true,true));
    }
    @Test void distantAtriumAndInvalidCoordinatesStayAsleep(){
        assertEquals(WAIT,probe(257,3));
        assertEquals(WAIT,probe(121,-11));
        assertEquals(WAIT,probe(Double.NaN,0));
        assertEquals(WAIT,probe(64,Double.NaN));
        assertFalse(HIT.allows(true,true));
    }
}
