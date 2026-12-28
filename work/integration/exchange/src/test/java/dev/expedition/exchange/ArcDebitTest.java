package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArcDebitTest {
    @Test void acceptsOnlyTheNativeFeedPositionsAndPrimaryBatch() {
        var slots = new int[]{11,12,13,14,15};
        var due = new int[]{4,2,0,1,0};
        assertTrue(ArcDebit.layout(slots, due, 4));
        assertFalse(ArcDebit.layout(slots, due, 1));
        assertFalse(ArcDebit.layout(new int[]{12,12,13,14,15}, due, 4));
        assertFalse(ArcDebit.layout(new int[]{0,12,14,13,15}, due, 4));
        assertFalse(ArcDebit.layout(slots, new int[]{4,2,0,1,-1}, 4));
        assertFalse(ArcDebit.layout(slots, null, 4));
    }

    @Test void neitherAFreeStackNorAnotherJobsMaterialsCanCoverTheReservedSlot() {
        var due = new int[]{4,2,0,1,0};
        assertTrue(ArcDebit.matches(due, new int[]{2,0,1,0}));
        assertFalse(ArcDebit.matches(due, new int[]{0,2,1,0}));
        assertFalse(ArcDebit.matches(due, new int[]{1,0,2,0}));
        assertFalse(ArcDebit.matches(due, new int[]{2,0,1,1}));
        assertFalse(ArcDebit.matches(due, new int[0]));
        assertFalse(ArcDebit.matches(due, null));
    }
}
