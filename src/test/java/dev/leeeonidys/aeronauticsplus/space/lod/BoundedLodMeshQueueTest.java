package dev.leeeonidys.aeronauticsplus.space.lod;

import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoundedLodMeshQueueTest {

    @Test
    void coalescesSameRegionKeyReplacingOlderMeshAndAccountingOnlyLatestBytes() {
        BoundedLodMeshQueue<String, String> queue = new BoundedLodMeshQueue<>(10_000L, 16, 4);

        // First build for region A
        queue.markDirty("r:0,0");
        var t1 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L).orElseThrow();
        assertTrue(queue.completeInFlight(t1, "mesh-v1", 1_000L));
        assertEquals(1, queue.stats().readyMeshes());
        assertEquals(1_000L, queue.stats().pendingBytes());
        assertEquals(0L, queue.stats().replacedCount());

        // Second build for the same region A before Render thread drains v1 -> replaces v1
        queue.markDirty("r:0,0");
        var t2 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L).orElseThrow();
        assertTrue(queue.completeInFlight(t2, "mesh-v2", 1_400L));

        var stats = queue.stats();
        assertEquals(1, stats.readyMeshes(), "At most one ready mesh per RegionKey");
        assertEquals(1_400L, stats.pendingBytes(), "Old mesh bytes must be released on replacement");
        assertEquals(1L, stats.replacedCount());

        // Poll delivers only v2; v1 never reaches OpenGL
        List<BoundedLodMeshQueue.PolledMesh<String, String>> polled = queue.pollReady(6);
        assertEquals(1, polled.size());
        assertEquals("mesh-v2", polled.get(0).mesh());
        assertEquals(0, queue.stats().readyMeshes());
        assertEquals(0L, queue.stats().pendingBytes());
    }

    @Test
    void enforcesByteAndCountBackPressureBeforeAllocationIncludingInFlightBytes() {
        // Budget: 2000 bytes total (pending + in-flight), max 3 ready, max 2 in-flight
        BoundedLodMeshQueue<String, String> queue = new BoundedLodMeshQueue<>(2_000L, 3, 2);
        queue.markAllDirty(List.of("r1", "r2", "r3", "r4"));

        // Acquire r1 (est 900 B) and r2 (est 900 B) -> inFlightBytes = 1800 B, inFlightTasks = 2
        var t1 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 900L).orElseThrow();
        var t2 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 900L).orElseThrow();
        assertEquals(2, queue.stats().inFlightTasks());
        assertEquals(1_800L, queue.stats().inFlightBytes());

        // r3 blocked by in-flight count limit (and byte limit 1800 + 900 > 2000)
        assertTrue(queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 900L).isEmpty());
        assertEquals(2, queue.stats().dirtyRegions(), "Deferred dirty regions must not be lost");

        // Complete r1 with actual 1200 B -> pending=1200, inFlight=900 -> total=2100 > 2000
        assertTrue(queue.completeInFlight(t1, "m1", 1_200L));
        assertEquals(1_200L, queue.stats().pendingBytes());
        assertEquals(900L, queue.stats().inFlightBytes());
        assertEquals(2_100L, queue.stats().totalAccountedBytes());

        // Even though inFlightTasks == 1 (< 2), r3 is STILL blocked by byte budget (2100 + 500 > 2000)
        assertTrue(queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L).isEmpty());

        // Complete r2 with actual 700 B -> pending=1900, inFlight=0
        assertTrue(queue.completeInFlight(t2, "m2", 700L));
        assertTrue(queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L).isEmpty());

        // Render thread drains 1 mesh (r1: 1200 B) -> pending=700 B -> r3 (est 500 B) can now proceed!
        var drained = queue.pollReady(1);
        assertEquals(1, drained.size());
        assertEquals("r1", drained.get(0).key());
        assertEquals(700L, queue.stats().pendingBytes());

        var t3 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L);
        assertTrue(t3.isPresent(), "Deferred dirty region must be scheduled once budget frees");
        assertEquals("r3", t3.get().key());
    }

    @Test
    void enforcesReadyCountLimitEvenWhenBytesAreSmall() {
        BoundedLodMeshQueue<String, String> queue = new BoundedLodMeshQueue<>(1_000_000L, 2, 4);
        queue.markAllDirty(List.of("r1", "r2", "r3"));

        var t1 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 100L).orElseThrow();
        var t2 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 100L).orElseThrow();
        // ready(0) + inFlight(2) == maxReadyMeshes(2) -> r3 deferred
        assertTrue(queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 100L).isEmpty());

        assertTrue(queue.completeInFlight(t1, "m1", 100L));
        assertTrue(queue.completeInFlight(t2, "m2", 100L));
        assertTrue(queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 100L).isEmpty());

        // Drain 1 -> r3 acquires
        assertEquals(1, queue.pollReady(1).size());
        assertEquals("r3", queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 100L).orElseThrow().key());
    }

    @Test
    void oversizedRegionDoesNotDeadlockWhenQueueAndInFlightAreEmpty() {
        // Max budget is 1000 B, but a single complex region estimates 5000 B
        BoundedLodMeshQueue<String, String> queue = new BoundedLodMeshQueue<>(1_000L, 4, 2);
        queue.markAllDirty(List.of("huge", "small"));

        var huge = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> k.equals("huge") ? 5_000L : 200L);
        assertTrue(huge.isPresent(), "Oversized region must proceed when ready and in-flight are empty");
        assertEquals("huge", huge.get().key());

        // While huge is in-flight, small is blocked by byte budget
        assertTrue(queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 200L).isEmpty());

        // After huge completes and is drained by Render thread, small proceeds cleanly
        assertTrue(queue.completeInFlight(huge.get(), "huge-mesh", 4_800L));
        assertEquals(1, queue.pollReady(1).size());
        assertEquals("small", queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 200L).orElseThrow().key());
    }

    @Test
    void discardsStaleResultsAfterInvalidateAllAndPreventsOlderSequenceOverwrite() {
        BoundedLodMeshQueue<String, String> queue = new BoundedLodMeshQueue<>(100_000L, 16, 4);
        queue.markDirty("r0");
        var oldTask = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 1_000L).orElseThrow();

        // Simulate dimension/baseLod/snap change -> epoch advances
        long newEpoch = queue.invalidateAll(true);
        assertTrue(newEpoch > oldTask.epoch());

        // Re-dirty r0 in the new epoch and complete it
        queue.markDirty("r0");
        // Wait until oldTask finishes (in-flight key protection) OR test stale completion directly:
        assertFalse(queue.completeInFlight(oldTask, "stale-mesh", 1_000L),
                "Completion from an old epoch must be discarded");
        assertEquals(0, queue.stats().readyMeshes());
        assertEquals(0L, queue.stats().pendingBytes());
        assertEquals(0, queue.stats().inFlightTasks());
        assertEquals(1L, queue.stats().staleDroppedCount());

        // Now new-epoch task acquires and completes cleanly
        var newTask = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 1_000L).orElseThrow();
        assertEquals(newEpoch, newTask.epoch());
        assertTrue(queue.completeInFlight(newTask, "fresh-mesh", 1_200L));
        assertEquals("fresh-mesh", queue.pollReady(1).get(0).mesh());
    }

    @Test
    void reDirtyDuringInFlightIsNotLostAndReschedulesAfterCompletion() {
        BoundedLodMeshQueue<String, String> queue = new BoundedLodMeshQueue<>(100_000L, 16, 4);
        queue.markDirty("r0");
        var t1 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L).orElseThrow();

        // New patch arrives for r0 while t1 is still building on worker thread
        queue.markDirty("r0");
        assertEquals(1, queue.stats().dirtyRegions());
        // Cannot start a duplicate concurrent build for r0 while t1 is in-flight
        assertEquals(Optional.empty(), queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L));

        // t1 finishes -> r0 is still dirty and can now be acquired for fresh rebuild
        assertTrue(queue.completeInFlight(t1, "v1", 500L));
        var t2 = queue.tryAcquireNextDirty(Comparator.naturalOrder(), k -> 500L);
        assertTrue(t2.isPresent());
        assertTrue(t2.get().sequence() > t1.sequence());
        assertTrue(queue.completeInFlight(t2.get(), "v2", 600L));

        var polled = queue.pollReady(6);
        assertEquals(1, polled.size());
        assertEquals("v2", polled.get(0).mesh());
        assertEquals(1L, queue.stats().replacedCount());
    }
}
