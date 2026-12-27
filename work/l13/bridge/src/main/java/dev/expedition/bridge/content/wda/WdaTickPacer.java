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
    enum Stop { STEP_BOUNDARY, NO_START, COUNT, SLOW_STEP, SERVER_TIME, BATCH_TIME, BACKPRESSURE }
    private Stop stop;
    Stop stop() { return stop; }
    // Extra solid columns only after a normally paced tick with plenty of headroom.
    private static final long IDLE_LAST_START = 21_000_000L;
    private long tickStart;
    private boolean priorStart,priorSolidBatch,priorServerLimit;
    private static final long STEADY_LAST_START=40_000_000L;
    private int stable;
    private int extraSteps;
    int extraSteps() { return extraSteps; }
    private boolean started;
    private int recovered;
    private long beforeBatch=-1;
    int recoveredSteps(){return recovered;}
    long serverBeforeBatch(){return beforeBatch;}

    void start(long now) {
        long interval = now - tickStart;
        stable = priorStart && interval >= 45_000_000L && interval <= 54_000_000L ? Math.min(3, stable+1) : 0;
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
        // A moderately busy but steady server may also spend its spare time on stone.
        // The absolute server deadline and Forge backpressure always win.
        long elapsed = begin - tickStart;
        boolean spare = solid && stable > 0 && (elapsed <= 10_000_000L || stable == 3 && priorSolidBatch && elapsed <= 16_000_000L);
        // On a busy server the foundation dominated wall time. The previous tick
        // must have hit the time cap with Forge time left and then actually
        // completed on cadence. Drop the extension immediately on a late tick.
        boolean steady=solid && started && stable>0 && priorServerLimit
                && elapsed>=21_000_000L && elapsed<36_000_000L;
        beforeBatch=started ? elapsed : -1;
        recovered=0;
        long serverLimit=steady?STEADY_LAST_START:SERVER_LAST_START;
        priorServerLimit=false;
        priorSolidBatch = false;
        long deadline = spare ? IDLE_LAST_START : LAST_START;
        // An entrance can enqueue work after START. Do not guess the spare time of that tick.
        boolean measured = started;
        started = false;
        for (int steps = 1; ; steps++) {
            long before = clock.getAsLong();
            boolean more = advance.getAsBoolean();
            long now = clock.getAsLong();
            stop = !more ? Stop.STEP_BOUNDARY
                    : !measured ? Stop.NO_START
                    : steps >= MAX_STEPS ? Stop.COUNT
                    : now - before >= SLOW_STEP ? Stop.SLOW_STEP
                    : now - tickStart >= serverLimit ? Stop.SERVER_TIME
                    : now - begin >= deadline ? Stop.BATCH_TIME
                    : !haveTime.getAsBoolean() ? Stop.BACKPRESSURE : null;
            if (stop != null) {
                priorServerLimit=solid && stop==Stop.SERVER_TIME && now-tickStart<45_000_000L && haveTime.getAsBoolean();
                priorSolidBatch = solid && (stop == Stop.BATCH_TIME || stop == Stop.COUNT || stop == Stop.SERVER_TIME);
                return new Batch(steps, now - begin);
            }
            if(now - tickStart >= SERVER_LAST_START) recovered++;
            if (now - begin >= LAST_START) extraSteps++;
        }
    }
}
