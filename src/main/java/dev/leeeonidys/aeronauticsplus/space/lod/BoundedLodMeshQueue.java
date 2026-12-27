package dev.leeeonidys.aeronauticsplus.space.lod;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToLongFunction;

/**
 * Thread-safe bounded, coalescing dirty-region mesh queue with pre-allocation back-pressure.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>At most one ready mesh is held per region key {@code K}; newer completions replace older
 *       ready meshes so obsolete CPU buffers become immediately eligible for GC and never reach
 *       OpenGL.</li>
 *   <li>Back-pressure is enforced <em>before</em> allocating large vertex arrays, accounting for
 *       both ready ({@code pendingBytes}) and currently building ({@code inFlightBytes}) memory
 *       using 64-bit byte totals plus explicit ready-count and in-flight-count caps.</li>
 *   <li>When budget is full, dirty keys remain queued for later scheduling instead of being
 *       dropped. An oversized single region can still proceed once ready and in-flight sets are
 *       empty, preventing deadlock/starvation.</li>
 *   <li>Monotonic epochs and per-task sequence numbers discard stale async results safely across
 *       dimension changes, LOD shifts, grid-snap transitions, disable, and shutdown.</li>
 * </ul></p>
 */
public final class BoundedLodMeshQueue<K, M> {
    private final long maxTotalBytes;
    private final int maxReadyMeshes;
    private final int maxInFlightTasks;

    private final Object lock = new Object();
    private final Set<K> dirtyKeys = new LinkedHashSet<>();
    private final Map<K, InFlightEntry> inFlightByKey = new HashMap<>();
    private final LinkedHashMap<K, ReadyEntry<M>> readyByKey = new LinkedHashMap<>();

    private long currentEpoch = 1L;
    private long nextSequence = 1L;
    private long pendingBytes = 0L;
    private long inFlightBytes = 0L;
    private long replacedCount = 0L;
    private long staleDroppedCount = 0L;

    public BoundedLodMeshQueue(long maxTotalBytes, int maxReadyMeshes, int maxInFlightTasks) {
        if (maxTotalBytes <= 0L) {
            throw new IllegalArgumentException("maxTotalBytes must be > 0");
        }
        if (maxReadyMeshes <= 0) {
            throw new IllegalArgumentException("maxReadyMeshes must be > 0");
        }
        if (maxInFlightTasks <= 0) {
            throw new IllegalArgumentException("maxInFlightTasks must be > 0");
        }
        this.maxTotalBytes = maxTotalBytes;
        this.maxReadyMeshes = maxReadyMeshes;
        this.maxInFlightTasks = maxInFlightTasks;
    }

    /** Mark a single region dirty; safe to call even if that region is currently in-flight. */
    public void markDirty(K key) {
        if (key == null) {
            return;
        }
        synchronized (lock) {
            dirtyKeys.add(key);
        }
    }

    /** Mark a collection of regions dirty in one lock acquisition. */
    public void markAllDirty(Collection<K> keys) {
        if (keys == null || keys.isEmpty()) {
            return;
        }
        synchronized (lock) {
            for (K key : keys) {
                if (key != null) {
                    dirtyKeys.add(key);
                }
            }
        }
    }

    /**
     * Invalidate all pending and in-flight results by advancing the epoch.
     *
     * @param clearDirty true when switching dimensions, disabling LOD, or shutting down;
     *                   false when keeping currently queued dirty keys for the new epoch.
     * @return the new epoch value
     */
    public long invalidateAll(boolean clearDirty) {
        synchronized (lock) {
            currentEpoch++;
            if (!readyByKey.isEmpty()) {
                staleDroppedCount += readyByKey.size();
                readyByKey.clear();
            }
            pendingBytes = 0L;
            if (clearDirty) {
                dirtyKeys.clear();
            }
            return currentEpoch;
        }
    }

    /**
     * Try to acquire the highest-priority dirty region that is not already in-flight,
     * enforcing byte and count budgets BEFORE the caller allocates vertex arrays.
     */
    public Optional<AcquiredTask<K>> tryAcquireNextDirty(
            Comparator<K> priorityComparator,
            ToLongFunction<K> estimatedBytesFn) {
        Objects.requireNonNull(priorityComparator, "priorityComparator");
        Objects.requireNonNull(estimatedBytesFn, "estimatedBytesFn");

        synchronized (lock) {
            if (dirtyKeys.isEmpty() || inFlightByKey.size() >= maxInFlightTasks) {
                return Optional.empty();
            }

            K bestKey = null;
            for (K candidate : dirtyKeys) {
                if (inFlightByKey.containsKey(candidate)) {
                    continue;
                }
                if (bestKey == null || priorityComparator.compare(candidate, bestKey) < 0) {
                    bestKey = candidate;
                }
            }
            if (bestKey == null) {
                return Optional.empty();
            }

            long estimatedBytes = Math.max(0L, estimatedBytesFn.applyAsLong(bestKey));
            boolean replacingReady = readyByKey.containsKey(bestKey);
            boolean emptyEscapeHatch = readyByKey.isEmpty() && inFlightByKey.isEmpty();

            boolean countWithinBudget = replacingReady
                    || (readyByKey.size() + inFlightByKey.size() < maxReadyMeshes);
            long projectedBytes = safeAdd(safeAdd(pendingBytes, inFlightBytes), estimatedBytes);
            boolean bytesWithinBudget = projectedBytes <= maxTotalBytes;

            if (!emptyEscapeHatch && (!countWithinBudget || !bytesWithinBudget)) {
                // Keep bestKey in dirtyKeys so it is retried after Render thread drains ready meshes
                return Optional.empty();
            }

            dirtyKeys.remove(bestKey);
            long seq = nextSequence++;
            long epoch = currentEpoch;
            inFlightByKey.put(bestKey, new InFlightEntry(epoch, seq, estimatedBytes));
            inFlightBytes = safeAdd(inFlightBytes, estimatedBytes);
            return Optional.of(new AcquiredTask<>(bestKey, epoch, seq, estimatedBytes));
        }
    }

    /**
     * Complete an in-flight mesh build, releasing its reserved in-flight bytes and storing the
     * result if still current. Coalesces with any older ready mesh for the same key.
     *
     * @return true if the mesh was accepted into the ready map; false if discarded as stale
     */
    public boolean completeInFlight(AcquiredTask<K> task, M mesh, long actualBytes) {
        Objects.requireNonNull(task, "task");
        long clampedBytes = Math.max(0L, actualBytes);

        synchronized (lock) {
            releaseInFlightLocked(task);

            if (mesh == null || task.epoch() != currentEpoch) {
                staleDroppedCount++;
                return false;
            }

            ReadyEntry<M> existing = readyByKey.get(task.key());
            if (existing != null) {
                if (existing.sequence > task.sequence()) {
                    staleDroppedCount++;
                    return false;
                }
                pendingBytes = Math.max(0L, pendingBytes - existing.bytes);
                replacedCount++;
            }

            readyByKey.put(task.key(), new ReadyEntry<>(mesh, task.epoch(), task.sequence(), clampedBytes));
            pendingBytes = safeAdd(pendingBytes, clampedBytes);
            return true;
        }
    }

    /**
     * Release an in-flight reservation when a task fails or is aborted early.
     */
    public void failInFlight(AcquiredTask<K> task, boolean requeueIfCurrentEpoch) {
        Objects.requireNonNull(task, "task");
        synchronized (lock) {
            releaseInFlightLocked(task);
            if (task.epoch() != currentEpoch) {
                staleDroppedCount++;
            } else if (requeueIfCurrentEpoch) {
                dirtyKeys.add(task.key());
            }
        }
    }

    /**
     * Poll up to {@code maxCount} ready meshes for Render thread upload, subtracting their
     * accounted bytes immediately.
     */
    public List<PolledMesh<K, M>> pollReady(int maxCount) {
        if (maxCount <= 0) {
            return List.of();
        }
        synchronized (lock) {
            if (readyByKey.isEmpty()) {
                return List.of();
            }
            int limit = Math.min(maxCount, readyByKey.size());
            List<PolledMesh<K, M>> out = new ArrayList<>(limit);
            Iterator<Map.Entry<K, ReadyEntry<M>>> it = readyByKey.entrySet().iterator();
            while (it.hasNext() && out.size() < limit) {
                Map.Entry<K, ReadyEntry<M>> entry = it.next();
                ReadyEntry<M> ready = entry.getValue();
                it.remove();
                pendingBytes = Math.max(0L, pendingBytes - ready.bytes);
                out.add(new PolledMesh<>(entry.getKey(), ready.mesh, ready.epoch, ready.sequence, ready.bytes));
            }
            return out;
        }
    }

    public boolean hasDirty() {
        synchronized (lock) {
            return !dirtyKeys.isEmpty();
        }
    }

    public long currentEpoch() {
        synchronized (lock) {
            return currentEpoch;
        }
    }

    public long maxTotalBytes() {
        return maxTotalBytes;
    }

    public int maxReadyMeshes() {
        return maxReadyMeshes;
    }

    public int maxInFlightTasks() {
        return maxInFlightTasks;
    }

    public QueueStats stats() {
        synchronized (lock) {
            return new QueueStats(
                    readyByKey.size(),
                    pendingBytes,
                    inFlightByKey.size(),
                    inFlightBytes,
                    dirtyKeys.size(),
                    replacedCount,
                    staleDroppedCount,
                    currentEpoch);
        }
    }

    private void releaseInFlightLocked(AcquiredTask<K> task) {
        InFlightEntry active = inFlightByKey.get(task.key());
        if (active != null && active.sequence == task.sequence()) {
            inFlightByKey.remove(task.key());
            inFlightBytes = Math.max(0L, inFlightBytes - active.estimatedBytes);
        }
    }

    private static long safeAdd(long a, long b) {
        long sum = a + b;
        return (sum < 0L) ? Long.MAX_VALUE : sum;
    }

    public record AcquiredTask<K>(K key, long epoch, long sequence, long estimatedBytes) {
    }

    public record PolledMesh<K, M>(K key, M mesh, long epoch, long sequence, long bytes) {
    }

    public record QueueStats(
            int readyMeshes,
            long pendingBytes,
            int inFlightTasks,
            long inFlightBytes,
            int dirtyRegions,
            long replacedCount,
            long staleDroppedCount,
            long currentEpoch) {
        public long totalAccountedBytes() {
            return safeAdd(pendingBytes, inFlightBytes);
        }
    }

    private record InFlightEntry(long epoch, long sequence, long estimatedBytes) {
    }

    private record ReadyEntry<M>(M mesh, long epoch, long sequence, long bytes) {
    }
}
