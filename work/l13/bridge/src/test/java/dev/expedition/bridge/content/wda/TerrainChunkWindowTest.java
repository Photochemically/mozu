package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BlockBounds;
import dev.expedition.bridge.domain.IslandCursor;
import dev.expedition.bridge.domain.IslandCursor.Chunk;
import dev.expedition.bridge.domain.IslandPlan;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class TerrainChunkWindowTest {
    // 2026-12-13 merchant campsite fixture, translated by whole chunks.
    private static final IslandPlan CAMP = new IslandPlan(new BlockBounds(-66, 32, -66, 69, 61, 58),
            45, 8, 6, 16, IslandPlan.Surface.GRASS);

    private static final class Source implements TerrainChunkWindow.Access {
        final Set<Chunk> held = new LinkedHashSet<>();
        final List<Chunk> requested = new ArrayList<>();
        final List<Chunk> removed = new ArrayList<>();
        boolean cold;
        int refreshes;
        public void request(Chunk chunk) {
            if (held.add(chunk)) requested.add(chunk);
            else refreshes++;
            assertTrue(held.size() <= TerrainChunkWindow.WIDTH);
        }
        public boolean loaded(Chunk chunk) {
            assertTrue(held.contains(chunk));
            return !cold;
        }
        public void release(Chunk chunk) {
            assertTrue(held.remove(chunk));
            removed.add(chunk);
        }
    }

    @Test void delayedChunkDoesNotConsumeWriterOrAcquireUnboundedTickets() {
        var src = new Source();
        src.cold = true;
        var cells = new IslandCursor(CAMP);
        var first = cells.peekChunk();
        try (var window = new TerrainChunkWindow(CAMP, src)) {
            for (int tick = 0; tick < 24; tick++) {
                assertFalse(window.ready(cells.peekChunk(), tick));
                assertFalse(window.canBatch());
            }
            assertEquals(3, src.held.size());
            assertTrue(src.refreshes > 0);
            src.cold = false;
            assertTrue(window.ready(first, 24));
            assertTrue(window.canBatch());
            assertEquals(24, window.waitTicks());
            assertEquals(new IslandCursor(CAMP).next(), cells.next());
        }
        assertEquals(src.requested, src.removed);
    }

    @Test void timeoutReturnsToOriginalPathForEntireJobWithoutReplayingCells() {
        var src = new Source();
        var cells = new IslandCursor(CAMP);
        try (var window = new TerrainChunkWindow(CAMP, src)) {
            assertTrue(window.ready(cells.peekChunk(), 0));
            cells.skipChunk();
            var next = cells.peekChunk();
            src.cold = true;
            for (int tick = 1; tick <= TerrainChunkWindow.WAIT_LIMIT; tick++)
                assertFalse(window.ready(next, tick));
            assertTrue(window.ready(next, TerrainChunkWindow.WAIT_LIMIT + 1));
            assertTrue(window.fallback());
            assertFalse(window.canBatch());
            assertEquals(next, cells.skipChunk());
            assertTrue(window.ready(cells.peekChunk(), 100));
            assertTrue(src.held.isEmpty());
            assertEquals(src.requested, src.removed);
        }
    }

    @Test void emptyCornerChunksWaterBasinsAndVoidRespectTheActualWriteSet() {
        for (var surface : IslandPlan.Surface.values()) {
            var plan = new IslandPlan(new BlockBounds(-7, 4, -10, 22, 30, 14),
                    10, 5, 26, 8, surface, surface == IslandPlan.Surface.WATER ? 3 : 0);
            var src = new Source();
            var expected = new LinkedHashSet<Chunk>();
            var cells = new IslandCursor(plan);
            while (cells.hasNext()) {
                var p = cells.next();
                expected.add(new Chunk(p.x() >> 4, p.z() >> 4));
            }
            var scan = new IslandCursor(plan);
            try (var window = new TerrainChunkWindow(plan, src)) {
                int tick = 0;
                while (scan.hasNext()) assertTrue(window.ready(scan.skipChunk(), tick++));
            }
            assertEquals(List.copyOf(expected), src.requested);
            assertEquals(src.requested, src.removed);
            assertThrows(NoSuchElementException.class, scan::peekChunk);
        }
    }

    @Test void abortAndRepeatedCloseReleaseEveryOutstandingTicket() {
        var src = new Source();
        var window = new TerrainChunkWindow(CAMP, src);
        var cells = new IslandCursor(CAMP);
        assertTrue(window.ready(cells.peekChunk(), 0));
        window.close();
        window.close();
        assertTrue(src.held.isEmpty());
        assertEquals(3, src.removed.size());
    }

    @Test void campReplayPreservesAllCellsInOrderWithFewerSchedulerTicks() {
        int baseline=replay(false);
        int idle=replay(true);
        assertTrue(idle<baseline);
        System.out.println("Stable synthetic island ticks: "+baseline+" -> "+idle);
    }

    private int replay(boolean idle) {
        var src = new Source();
        var cells = new IslandCursor(CAMP);
        var reference = new IslandCursor(CAMP);
        var pacer = new WdaTickPacer();
        var time = new AtomicLong();
        int ticks = 0, count = 0;
        // Simulate fixed cost (728 cells per 4 ms). This is not a Minecraft speed measurement.
        try (var window = new TerrainChunkWindow(CAMP, src)) {
            while (cells.hasNext()) {
                int tick = ticks++;
                time.set(50_000_000L*tick);
                pacer.start(time.get());
                time.addAndGet(6_000_000);
                pacer.run(time::get, () -> true, idle, () -> {
                    var current = cells.peekChunk();
                    assertTrue(window.ready(current, tick));
                    for (int n = 0; n < 728 && cells.hasNext() && cells.peekChunk().equals(current); n++) {
                        var cell=cells.next();
                        assertEquals(reference.next(),cell);
                        assertEquals(CAMP.material(cell.x(),cell.y(),cell.z()),cells.material(cell));
                        time.addAndGet(5_495);
                    }
                    return cells.hasNext() && window.canBatch();
                });
            }
        }
        assertFalse(reference.hasNext());
        var check = new IslandCursor(CAMP);
        while (check.hasNext()) { check.next(); count++; }
        assertEquals(675_332, count);
        assertTrue(ticks < 320, "scheduler ticks: " + ticks);
        assertEquals(src.requested, src.removed);
        System.out.println("Synthetic camp: " + count + " cells, " + src.requested.size()
                + " chunks, " + ((count + 727) / 728) + " baseline ticks, " + ticks + " paced ticks");
        return ticks;
    }
}
