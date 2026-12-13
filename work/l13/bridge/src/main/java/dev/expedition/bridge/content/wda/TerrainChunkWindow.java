package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.IslandCursor;
import dev.expedition.bridge.domain.IslandPlan;

import java.util.ArrayDeque;

/**
 * Keep a rolling, non-ticking window over nonempty solid chunks only.
 * A separate cursor skips columns without advancing or mutating the writer.
 */
final class TerrainChunkWindow implements AutoCloseable {
    interface Access {
        void request(IslandCursor.Chunk chunk);
        boolean loaded(IslandCursor.Chunk chunk);
        void release(IslandCursor.Chunk chunk);
    }

    static final int WIDTH = 3;
    static final int WAIT_LIMIT = 40;
    static final int TICKET_TIMEOUT = 80;
    private final Access source;
    private final IslandCursor upcoming;
    private final ArrayDeque<IslandCursor.Chunk> held = new ArrayDeque<>();
    private int renewedAt;
    private int consecutiveWaits;
    private int waitTicks;
    private boolean fallback;
    private boolean waiting;

    TerrainChunkWindow(IslandPlan plan, Access source) {
        this.source = source;
        this.upcoming = new IslandCursor(plan);
    }

    boolean ready(IslandCursor.Chunk required, int tick) {
        if (fallback) return true;
        if (!held.isEmpty() && !held.getFirst().equals(required)) {
            source.release(held.removeFirst());
            consecutiveWaits = 0;
        }
        if (held.isEmpty() || tick - renewedAt >= TICKET_TIMEOUT / 4) {
            for (var chunk : held) source.request(chunk);
            renewedAt = tick;
        }
        while (held.size() < WIDTH && upcoming.hasNext()) {
            var chunk = upcoming.skipChunk();
            held.addLast(chunk);
            source.request(chunk);
        }
        if (!required.equals(held.peekFirst())) {
            throw new IllegalStateException("WDA terrain cursors out of sync");
        }
        if (source.loaded(required)) {
            waiting = false;
            consecutiveWaits = 0;
            return true;
        }
        if (++consecutiveWaits > WAIT_LIMIT) {
            // Reuse the original synchronous path for this job. Never rewind a partial write.
            fallback = true;
            waiting = false;
            close();
            return true;
        }
        waiting = true;
        waitTicks++;
        return false;
    }

    boolean canBatch() { return !waiting && !fallback; }
    int waitTicks() { return waitTicks; }
    boolean fallback() { return fallback; }

    @Override public void close() {
        while (!held.isEmpty()) source.release(held.removeFirst());
    }
}
