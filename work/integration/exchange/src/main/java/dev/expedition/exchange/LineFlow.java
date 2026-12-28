package dev.expedition.exchange;

import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

/** Server-side delivery math. No persisted in-flight copy or deferred replay. */
final class LineFlow {
    private LineFlow() {}
    private static final java.util.concurrent.atomic.AtomicBoolean warned = new java.util.concurrent.atomic.AtomicBoolean();
    private static final ThreadLocal<Object> SENDING = new ThreadLocal<>();

    static boolean sending(Object machine) {
        return SENDING.get() == machine;
    }

    // One synchronous commit. A pipe may try to pull again in its insertion callback.
    static int deliver(Object machine, int available, int limit, IntUnaryOperator accept, IntConsumer debit) {
        int offer = Math.min(available, limit);
        if (offer <= 0 || SENDING.get() != null) return 0;
        SENDING.set(machine);
        try {
            int sent = accept.applyAsInt(offer);
            if (sent < 0 || sent > offer) {
                // A broken third-party return must not crash the server or overdraw this slot.
                if (warned.compareAndSet(false, true))
                    System.getLogger("expedition_exchange").log(System.Logger.Level.WARNING,
                            "Automation reported an impossible transfer. Check the connected receiver.");
                sent = Math.max(0, Math.min(offer, sent));
            }
            if (sent > 0) debit.accept(sent);
            return sent;
        } finally {
            SENDING.remove();
        }
    }

    // Count only the part the destination kept, even for requests larger than a legal stack.
    static int remainder(int requested, int offered, int returned) {
        if (offered < 0 || offered > requested || returned < 0 || returned > offered)
            throw new IllegalStateException("Invalid item remainder");
        return requested - (offered - returned);
    }

    static boolean exportable(boolean flush, boolean plainWater, boolean reserved) {
        return !reserved && (flush || !plainWater);
    }

    static int topUp(int present, int batch, int capacity, int incoming) {
        if (batch < 2 || batch > capacity || present <= 0 || present >= capacity || incoming <= 0) return 0;
        int partial = present % batch;
        return partial == 0 || batch - partial > capacity - present ? 0 : Math.min(batch - partial, incoming);
    }
}
