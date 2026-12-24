package dev.leeeonidys.aeronauticsplus.space.lod;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Parallel batch/group LOD generator with main-thread bounded commit queue.
 *
 * <p>Solves the Minecraft threading constraint cleanly: pure-function terrain/LOD proxy
 * generation (heightfield, surface normal, albedo, ocean depth) runs in parallel across
 * worker threads in spatial batches/groups with zero shared mutable {@code Level} state,
 * while completed immutable {@link CubicLodSample} batches are committed on the main
 * server/render thread under a strict per-tick budget. Stale cubes that fell behind a
 * Mach 3+ aircraft are cancelled before committing.</p>
 */
public final class ParallelLodBatchStreamer implements AutoCloseable {
    private final ExecutorService workers;
    private final Function<CubicSectionKey, CubicLodSample> generator;
    private final int batchSize;

    private final ConcurrentHashMap<CubicSectionKey, Future<?>> inFlight = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<CubicSectionKey, CubicLodSample> committed = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<CubicLodSample> readyToCommit = new ConcurrentLinkedQueue<>();
    private final AtomicInteger completedGenerations = new AtomicInteger();
    private final AtomicLong commitVersion = new AtomicLong();

    public ParallelLodBatchStreamer(
            int workerThreads,
            int batchSize,
            Function<CubicSectionKey, CubicLodSample> generator) {
        if (workerThreads < 1) {
            throw new IllegalArgumentException("workerThreads must be >= 1");
        }
        if (batchSize < 1) {
            throw new IllegalArgumentException("batchSize must be >= 1");
        }
        if (generator == null) {
            throw new IllegalArgumentException("generator is required");
        }
        this.batchSize = batchSize;
        this.generator = generator;
        AtomicInteger threadId = new AtomicInteger(1);
        this.workers = Executors.newFixedThreadPool(workerThreads, r -> {
            Thread t = new Thread(r, "ap-lod-worker-" + threadId.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Submit a prioritized list of 3D cubic sections in parallel batches/groups.
     * Already-committed or already-in-flight keys are skipped; keys not in {@code desiredKeys}
     * are cancelled/evicted so fast-moving craft never waste CPU on cubes left behind.
     */
    public int scheduleBatches(List<CubicSectionKey> desiredKeys) {
        Set<CubicSectionKey> desiredSet = Set.copyOf(desiredKeys);

        // Cancel stale in-flight tasks and evict out-of-range committed cubes
        for (Map.Entry<CubicSectionKey, Future<?>> e : inFlight.entrySet()) {
            if (!desiredSet.contains(e.getKey())) {
                e.getValue().cancel(false);
                inFlight.remove(e.getKey(), e.getValue());
            }
        }
        if (committed.keySet().removeIf(k -> !desiredSet.contains(k))) {
            commitVersion.incrementAndGet();
        }

        List<CubicSectionKey> toGenerate = new ArrayList<>();
        for (CubicSectionKey key : desiredKeys) {
            if (!committed.containsKey(key) && !inFlight.containsKey(key)) {
                toGenerate.add(key);
            }
        }

        int batchesSubmitted = 0;
        for (int i = 0; i < toGenerate.size(); i += batchSize) {
            List<CubicSectionKey> group = List.copyOf(
                    toGenerate.subList(i, Math.min(i + batchSize, toGenerate.size())));
            Future<?> future = workers.submit(() -> {
                for (CubicSectionKey key : group) {
                    if (Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    CubicLodSample sample = generator.apply(key);
                    if (sample != null) {
                        readyToCommit.add(sample);
                        completedGenerations.incrementAndGet();
                    }
                    inFlight.remove(key);
                }
            });
            for (CubicSectionKey key : group) {
                inFlight.put(key, future);
            }
            batchesSubmitted++;
        }
        return batchesSubmitted;
    }

    /**
     * Drain up to {@code maxCommitsPerTick} finished LOD samples onto the main thread.
     * Guarantees bounded frame/tick time even during supersonic flight.
     */
    public int commitBudget(int maxCommitsPerTick) {
        if (maxCommitsPerTick < 0) {
            throw new IllegalArgumentException("maxCommitsPerTick must be >= 0");
        }
        int committedNow = 0;
        while (committedNow < maxCommitsPerTick) {
            CubicLodSample sample = readyToCommit.poll();
            if (sample == null) {
                break;
            }
            committed.put(sample.key(), sample);
            committedNow++;
        }
        if (committedNow > 0) {
            commitVersion.incrementAndGet();
        }
        return committedNow;
    }

    /** Monotonic version incremented whenever committed LOD geometry changes (drives GPU VBO rebuilds). */
    public long commitVersion() {
        return commitVersion.get();
    }

    /** Read-only view of committed 3D cubic LOD samples. */
    public Map<CubicSectionKey, CubicLodSample> committedSamples() {
        return Collections.unmodifiableMap(committed);
    }

    /** Number of individual cubic sections currently queued or running in worker batches. */
    public int inFlightCount() {
        return inFlight.size();
    }

    /** Number of finished samples waiting for main-thread commit. */
    public int readyCount() {
        return readyToCommit.size();
    }

    /** Total number of cubic LOD samples generated since startup. */
    public int completedGenerations() {
        return completedGenerations.get();
    }

    /** Wait for all currently in-flight batches to finish (primarily for tests/shutdown). */
    public void awaitInFlight(long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        Collection<Future<?>> futures = new ArrayList<>(inFlight.values());
        for (Future<?> f : futures) {
            long remainMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()));
            try {
                f.get(remainMs, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
                // Cancelled or timed out
            }
        }
    }

    @Override
    public void close() {
        workers.shutdownNow();
    }

    /** Immutable generated LOD proxy data for one 3D cubic section (safe to build off-thread). */
    public record CubicLodSample(
            CubicSectionKey key,
            double meanSurfaceElevationMeters,
            double minElevationMeters,
            double maxElevationMeters,
            boolean containsSurface,
            boolean submerged) {
    }
}
