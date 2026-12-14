package dev.expedition.bridge.content.wda;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** One baseline step even when behind, then optional work within the same stage. */
final class WdaTickPacer {
    static final long STEP_NANOS = 4_000_000L;
    static final int MAX_STEPS = 8;
    // Leave space for another normal step and later Forge END listeners.
    private static final long LAST_START = 13_000_000L;
    private static final long SERVER_LAST_START = 34_000_000L;
    private static final long SLOW_STEP = 6_000_000L;

    record Batch(int steps, long nanos) {}
    // Extra solid columns only after a normally paced tick with plenty of headroom.
    private static final long IDLE_LAST_START = 21_000_000L;
    private long tickStart;
    private boolean priorStart, normalCadence;
    private int extraSteps;
    int extraSteps() { return extraSteps; }
    private boolean started;

    void start(long now) {
        long interval = now - tickStart;
        normalCadence = priorStart && interval >= 45_000_000L && interval <= 54_000_000L;
        priorStart = true;
        tickStart = now;
        started = true;
    }

    Batch run(LongSupplier clock, BooleanSupplier haveTime, BooleanSupplier advance) {
        return run(clock, haveTime, false, advance);
    }

    Batch run(LongSupplier clock, BooleanSupplier haveTime, boolean solid, BooleanSupplier advance) {
        long begin = clock.getAsLong();
        extraSteps = 0;
        boolean spare = solid && normalCadence && begin - tickStart <= 10_000_000L;
        long deadline = spare ? IDLE_LAST_START : LAST_START;
        // An entrance can enqueue work after START. Do not guess the spare time of that tick.
        boolean measured = started;
        started = false;
        for (int steps = 1; ; steps++) {
            long before = clock.getAsLong();
            boolean more = advance.getAsBoolean();
            long now = clock.getAsLong();
            if (!more || !measured || steps >= MAX_STEPS || now - before >= SLOW_STEP
                    || now - begin >= deadline || now - tickStart >= SERVER_LAST_START
                    || !haveTime.getAsBoolean()) {
                return new Batch(steps, now - begin);
            }
            if (now - begin >= LAST_START) extraSteps++;
        }
    }
}
