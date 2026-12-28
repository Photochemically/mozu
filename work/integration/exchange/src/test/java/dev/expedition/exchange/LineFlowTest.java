package dev.expedition.exchange;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import net.minecraftforge.common.util.LazyOptional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LineFlowTest {
    private static LazyOptional<BooleanSupplier> master() {
        return LazyOptional.of(() -> () -> true);
    }

    @Test void unloadingOnePortRetiresOnlyItsOwnHandle() {
        var source = master();
        var a = new LineLinks();
        var b = new LineLinks();
        var first = a.view(source, live -> live);
        var other = b.view(source, live -> live);
        assertSame(first, a.view(source, live -> fail("already cached")));
        var stale = first.resolve().orElseThrow();
        assertTrue(stale.getAsBoolean());
        AtomicInteger invalidations = new AtomicInteger();
        first.addListener(value -> {
            invalidations.incrementAndGet();
            assertFalse(a.view(source, live -> live).isPresent());
        });
        a.clear();
        a.clear();
        assertFalse(stale.getAsBoolean());
        assertFalse(first.isPresent());
        assertTrue(source.isPresent());
        assertTrue(other.resolve().orElseThrow().getAsBoolean());
        var fresh = a.view(source, live -> live);
        assertNotSame(first, fresh);
        assertTrue(fresh.resolve().orElseThrow().getAsBoolean());
        assertFalse(stale.getAsBoolean());
        source.invalidate();
        assertFalse(fresh.isPresent());
        assertFalse(other.isPresent());
        assertEquals(1, invalidations.get());
    }

    @Test void replacedMasterCannotReviveRetainedViewsOrUnresolvedSiblings() {
        var old = master();
        var part = new LineLinks();
        var held = part.view(old, live -> live).resolve().orElseThrow();
        var pending = new LineLinks().view(old, live -> fail("must not resolve on unload"));
        old.invalidate();
        assertFalse(pending.isPresent());
        assertFalse(part.view(old, live -> live).isPresent());
        var replacement = master();
        var fresh = part.view(replacement, live -> live).resolve().orElseThrow();
        assertFalse(held.getAsBoolean());
        assertTrue(fresh.getAsBoolean());
        part.clear();
        assertFalse(fresh.getAsBoolean());
    }

    @Test void unloadedThenFullThenPartialThenReloadedDoesNotReplay() {
        var source = new Object();
        int[] stock = {41}, saved = {0}, received = {0};
        for (int room : new int[]{0, 0, 3, 0, 200, 200, 200, 200}) {
            int n = LineFlow.deliver(source, stock[0], 16, offer -> {
                assertTrue(offer <= 16 && offer <= stock[0]);
                int accepted = Math.min(room, offer);
                received[0] += accepted;
                return accepted;
            }, paid -> { stock[0] -= paid; saved[0]++; });
            assertTrue(n <= room);
            assertEquals(41, stock[0] + received[0]);
        }
        assertEquals(4, saved[0]);
        assertEquals(41, received[0]);
    }

    @Test void reentrantExtractionBlockedOnlyForSourceAndLockClearsOnFailure() {
        Object source = new Object(), other = new Object();
        assertThrows(IllegalArgumentException.class, () ->
            LineFlow.deliver(source, 1, 1, n -> {
                assertTrue(LineFlow.sending(source));
                assertFalse(LineFlow.sending(other));
                assertEquals(0, LineFlow.deliver(source, 3, 1, i -> fail(), i -> fail()));
                throw new IllegalArgumentException();
            }, i -> fail()));
        assertFalse(LineFlow.sending(source));
        assertEquals(1, LineFlow.deliver(source, 50, 1, n -> n, n -> assertEquals(1, n)));
    }

    @Test void allPressureAndStackCombinationsConserveStockAcrossReconnect() {
        for (int cap : new int[]{1, 16, 1000}) for (int stock = 1; stock <= 1200; stock += 7) {
            for (int free = 0; free <= 1200; free += 11) {
                int[] left = {stock};
                int room = free;
                int accepted = LineFlow.deliver(this, stock, cap, n -> Math.min(n, room), n -> left[0] -= n);
                assertEquals(Math.min(free, Math.min(stock, cap)), accepted);
                assertEquals(stock - accepted, left[0]);
                assertEquals(0, LineFlow.deliver(this, left[0], cap, n -> 0, n -> fail()));
                int after = LineFlow.deliver(this, left[0], cap, n -> n, n -> left[0] -= n);
                assertEquals(stock, accepted + after + left[0]);
            }
        }
    }

    @Test void malformedReceiptsCannotOverdrawOrCrashTheServer() {
        assertEquals(0, LineFlow.deliver(this, 20, 16, n -> -1, n -> fail()));
        assertEquals(16, LineFlow.deliver(this, 20, 16, n -> 17, n -> assertEquals(16,n)));
        assertFalse(LineFlow.sending(this));
        assertThrows(IllegalStateException.class, () -> LineFlow.remainder(2, 2, 3));
    }

    @Test void taggedOrStackLimitedFeedReturnsEveryUnacceptedUnit() {
        for (int requested : new int[]{1, 12, 64, 127, Integer.MAX_VALUE}) {
            for (int limit : new int[]{1, 16, 64}) {
                int offered = Math.min(requested, limit);
                for (int returned = 0; returned <= offered; returned++)
                    assertEquals(requested, LineFlow.remainder(requested, offered, returned) + (offered - returned));
            }
        }
    }

    @Test void singlesCompletePartialMultiItemJobsWithoutMergingReadyBatches() {
        assertEquals(0, LineFlow.topUp(1, 1, 64, 64));
        assertEquals(0, LineFlow.topUp(4, 4, 64, 1));
        assertEquals(1, LineFlow.topUp(7, 4, 64, 8));
        assertEquals(0, LineFlow.topUp(62, 5, 64, 6));
        int present = 1;
        for (int i=0;i<3;i++) present += LineFlow.topUp(present, 4, 64, 1);
        assertEquals(4, present);
    }

    @Test void extractionAndFlushRespectActiveAndInterruptedInputs() {
        for (boolean flush : new boolean[]{true,false}) {
            assertFalse(LineFlow.exportable(flush, false, true));
            assertFalse(LineFlow.exportable(flush, true, true));
            assertTrue(LineFlow.exportable(flush, false, false));
            assertEquals(flush, LineFlow.exportable(flush, true, false));
        }
    }

    @Test void mixedOutletRespectsSharedThroughputAndPartialReceipt() {
        int[] layers = {400, 750, 700};
        int sent = 0;
        for(int i=0;i<layers.length;i++) {
            if(!LineFlow.exportable(true, i==0, i==0)) continue;
            int layer=i;
            sent += LineFlow.deliver(this, layers[i], 1000-sent, n -> Math.min(n, 600), n -> layers[layer]-=n);
        }
        assertEquals(1000, sent);
        assertArrayEquals(new int[]{400,150,300}, layers);
    }
}
