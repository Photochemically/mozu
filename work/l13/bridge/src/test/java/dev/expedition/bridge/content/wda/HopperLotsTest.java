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
    @Test void noDuplicateNoOverfillNoUnobservedGap(){
        var p=new HopperLots.Progress(62);var box=new Object();
        assertTrue(p.add(2,1));assertFalse(p.add(2,1));assertFalse(p.add(1,1));
        assertTrue(p.add(3,1));assertFalse(p.add(4,1));
        assertFalse(p.sent(box,62));assertTrue(p.sent(box,63));
        assertTrue(p.sent(new Object(),62));assertNull(p.complete());
    }
    @Test void anonymousBoxesAreCountedByIdentityNotEquality(){
        var p=new HopperLots.Progress(1);
        var a=new String("box");var b=new String("box");
        assertTrue(p.add(1,2));assertEquals(0,p.beltReceipt());
        assertTrue(p.sent(a,2));assertTrue(p.sent(b,1));assertTrue(p.sent(a,0));
        assertFalse(p.destinations(x->x!=a));assertTrue(p.destinations(x->x==a||x==b));
        assertEquals(List.of(2,1),p.complete().targets());
        assertEquals(p.complete(),DrainPlan.read(p.complete().save()));
        assertThrows(IllegalArgumentException.class,()->new DrainPlan(List.of(2),1,List.of(0,3)));
        assertThrows(IllegalArgumentException.class,()->new DrainPlan(List.of(2),1,List.of(1,64)));
    }
    @Test void partialBeltCannotBeReboundOrMixed(){
        var p=new HopperLots.Progress(0);p.add(4,3);
        assertEquals(4,p.beltReceipt());assertTrue(p.relay(2));
        assertFalse(p.add(5,1));assertFalse(p.sent(new Object(),1));assertFalse(p.relay(0));
        assertTrue(p.relay(1));assertTrue(p.relay(0));assertNull(p.complete());
        var q=new HopperLots.Progress(0);q.add(4,1);q.add(6,1);
        assertFalse(q.relay(1));
    }
}
