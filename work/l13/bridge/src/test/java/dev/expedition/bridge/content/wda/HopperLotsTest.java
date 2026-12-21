package dev.expedition.bridge.content.wda;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class HopperLotsTest {
    @Test void sealedOnlyAfterTheWholeSlotIncludingLateAdds(){
        var p=new HopperLots.Progress(2);var box=new Object();
        assertTrue(p.add(2,2));
        assertTrue(p.sent(box,3));assertNull(p.complete());
        assertTrue(p.add(6,1));
        for(int left=3;left>0;left--){assertTrue(p.sent(box,left));assertNull(p.complete());}
        assertTrue(p.sent(box,0));
        assertEquals(new DrainPlan(List.of(2,6),2),p.complete());
        assertEquals(5,p.total);
    }
    @Test void noDuplicateNoOverfillNoUnobservedGapOrDifferentDestination(){
        var p=new HopperLots.Progress(62);var box=new Object();
        assertTrue(p.add(2,1));assertFalse(p.add(2,1));assertFalse(p.add(1,1));
        assertTrue(p.add(3,1));assertFalse(p.add(4,1));
        assertFalse(p.sent(box,62));assertTrue(p.sent(box,63));
        assertFalse(p.sent(new Object(),62));assertNull(p.complete());
    }
}
