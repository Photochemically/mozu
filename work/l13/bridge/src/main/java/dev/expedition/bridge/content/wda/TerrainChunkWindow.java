package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.IslandCursor;
import dev.expedition.bridge.domain.IslandCursor.Chunk;
import dev.expedition.bridge.domain.IslandPlan;
import dev.expedition.bridge.domain.StructureIndexGrid;
import java.util.*;
import java.util.function.Supplier;

/** One pass at a time. Look ahead without advancing the writer or loading an entire pocket. */
final class TerrainChunkWindow implements AutoCloseable {
    interface Access {
        void request(Chunk chunk);
        boolean loaded(Chunk chunk);
        void release(Chunk chunk);
    }

    static final int WIDTH = 3;
    static final int WAIT_LIMIT = 40;
    static final int TICKET_TIMEOUT = 80;
    private final Access source;
    private final Supplier<Chunk> upcoming;
    private final ArrayDeque<Chunk> order = new ArrayDeque<>();
    private final Set<Chunk> held = new LinkedHashSet<>();
    private int renewedAt;
    private int consecutiveWaits;
    private int waitTicks;
    private int requests;
    private int syncSteps, resumedSteps;
    private boolean syncNow, polled;
    private int lastPoll;
    private boolean waiting;

    TerrainChunkWindow(IslandPlan plan, Access source) {
        this(plan, source, false);
    }

    TerrainChunkWindow(IslandPlan plan, Access source, boolean fluids) {
        this.source = source;
        var cursor = new IslandCursor(plan, fluids);
        upcoming = () -> cursor.hasNext() ? cursor.skipChunk() : null;
    }

    // The native placement and reference passes each visit the whole rectangle in X-major order.
    TerrainChunkWindow(StructureIndexGrid grid, Access source) {
        this.source = source;
        upcoming = new Supplier<>() {
            private int x = grid.minX(), z = grid.minZ();
            private boolean done;
            @Override public Chunk get() {
                if (done) return null;
                var next = new Chunk(x, z);
                if (x < grid.maxX()) x++;
                else if (z < grid.maxZ()) { x = grid.minX(); z++; }
                else done = true;
                return next;
            }
        };
    }

    boolean ready(Chunk required, int tick) { return ready(required, null, tick); }

    boolean ready(Chunk required, Chunk anchor, int tick) {
        boolean extra = polled && lastPoll == tick;
        lastPoll = tick;
        polled = true;
        syncNow = false;
        if (!order.isEmpty() && !order.getFirst().equals(required)) {
            order.removeFirst();
            consecutiveWaits = 0;
        }
        while (order.size() < WIDTH) {
            var next = upcoming.get();
            if (next == null) break;
            order.addLast(next);
        }
        if (!required.equals(order.peekFirst()))
            throw new IllegalStateException("WDA chunk cursors out of sync");
        // The current index anchor may also be a placement target. Tickets are keyed by
        // chunk, not reference counted. Never drop an anchor still needed by the writer.
        for (var it = held.iterator(); it.hasNext();) {
            var chunk = it.next();
            if (!order.contains(chunk) && !chunk.equals(anchor)) {
                source.release(chunk);
                it.remove();
            }
        }
        if (held.isEmpty() || tick - renewedAt >= TICKET_TIMEOUT / 4) {
            for (var chunk : held) source.request(chunk);
            renewedAt = tick;
        }
        for (var chunk : order) acquire(chunk);
        if (anchor != null) acquire(anchor);
        if (source.loaded(required) && (anchor == null || source.loaded(anchor))) {
            waiting = false;
            consecutiveWaits = 0;
            if (fallback()) resumedSteps++;
            return true;
        }
        // Only the baseline step may ever take a synchronous miss. After a
        // timeout, continue rolling tickets and resume batching on every hit.
        // Don't make every subsequent cold chunk wait a fresh 40 ticks.
        if (!extra && (fallback() || consecutiveWaits >= WAIT_LIMIT)) {
            syncSteps++;
            syncNow = true;
            waiting = false;
            return true;
        }
        consecutiveWaits++;
        waiting = true;
        waitTicks++;
        return false;
    }

    private void acquire(Chunk chunk) {
        if (held.add(chunk)) {
            source.request(chunk);
            requests++;
        }
    }

    boolean canBatch() { return !waiting && !syncNow; }
    int waitTicks() { return waitTicks; }
    int requests() { return requests; }
    boolean fallback() { return syncSteps > 0; }
    int syncSteps() { return syncSteps; }
    int resumedSteps() { return resumedSteps; }

    static void drain(Collection<Chunk> tickets, Access source) {
        RuntimeException failure = null;
        for (var it = tickets.iterator(); it.hasNext();) {
            var ticket = it.next();
            try { source.release(ticket); it.remove(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else if (failure != error) failure.addSuppressed(error);
            }
        }
        // Leave only failed releases for the queue's final cleanup and finite TTL.
        if (failure != null) throw failure;
    }

    @Override public void close() { drain(held, source); }
}
