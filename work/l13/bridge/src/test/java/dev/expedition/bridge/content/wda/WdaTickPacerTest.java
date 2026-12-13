package dev.expedition.bridge.content.wda;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

class WdaTickPacerTest {
    private final WdaTickPacer pacer = new WdaTickPacer();
    private final AtomicLong clock = new AtomicLong();
    private static final long MS = 1_000_000;
    private BooleanSupplier work(long duration) {
        return () -> { clock.addAndGet(duration); return true; };
    }

    @Test void lightServerUsesFourNormalTerrainStepsWithinSixteenMillis() {
        pacer.start(0);
        clock.set(5 * MS);
        assertEquals(new WdaTickPacer.Batch(4, 16 * MS),
                pacer.run(clock::get, () -> true, work(WdaTickPacer.STEP_NANOS)));
    }

    @Test void noStartOrMissedStartNeverReusesLastTicksAllowance() {
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
        pacer.start(0);
        assertEquals(WdaTickPacer.MAX_STEPS, pacer.run(clock::get, () -> true, work(0)).steps());
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
    }

    @Test void lateServerOrForgeBackpressureStillAdvancesOneStep() {
        pacer.start(0);
        clock.set(34 * MS);
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
        pacer.start(clock.get());
        assertEquals(1, pacer.run(clock::get, () -> false, work(1)).steps());
        pacer.start(clock.get());
        assertEquals(2, pacer.run(clock::get, () -> clock.get() < 40 * MS, work(4 * MS)).steps());
    }

    @Test void heavySingleStepAndStageBoundaryBothYieldImmediately() {
        pacer.start(0);
        assertEquals(1, pacer.run(clock::get, () -> true, work(7 * MS)).steps());
        pacer.start(clock.get());
        assertEquals(1, pacer.run(clock::get, () -> true, () -> false).steps());
    }

    @Test void localDeadlineIncludesEarlierServerWorkAndMidBatchSpikes() {
        pacer.start(0);
        clock.set(27 * MS);
        assertEquals(2, pacer.run(clock::get, () -> true, work(4 * MS)).steps());
        pacer.start(clock.get());
        assertEquals(2, pacer.run(clock::get, () -> true, () -> {
            clock.addAndGet(clock.get() == 35 * MS ? MS : 7 * MS);
            return true;
        }).steps());
    }

    @Test void failureIsPropagatedOnceForExistingQuarantineHandler() {
        pacer.start(0);
        assertThrows(IllegalStateException.class, () -> pacer.run(clock::get, () -> true, () -> {
            throw new IllegalStateException("occupied");
        }));
        assertEquals(1, pacer.run(clock::get, () -> true, work(0)).steps());
    }
}
