package dev.leeeonidys.aeronauticsplus.space.cubic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Thread-safe bounded sparse 3D cubic chunk cache with 3D spherical/box loading and farthest-cube
 * eviction.
 *
 * <p>Replaces full-height vanilla chunk columns (which would require 1 250 sections per column
 * for a 20 km 1:1 vertical span) with a strictly bounded 3D active volume around the player.</p>
 */
public final class CubicWorldStorage {
    public static final int DEFAULT_MAX_CUBES = 16_384;
    public static final long DEFAULT_MAX_HEAP_BYTES = 32L * 1024L * 1024L; // 32 MiB

    private final int maxCubes;
    private final long maxHeapBytes;
    private final Map<CubePos, CubicSection> loaded = new ConcurrentHashMap<>();

    public CubicWorldStorage() {
        this(DEFAULT_MAX_CUBES, DEFAULT_MAX_HEAP_BYTES);
    }

    public CubicWorldStorage(int maxCubes, long maxHeapBytes) {
        if (maxCubes <= 0 || maxHeapBytes <= 0L) {
            throw new IllegalArgumentException("Storage limits must be positive");
        }
        this.maxCubes = maxCubes;
        this.maxHeapBytes = maxHeapBytes;
    }

    public CubicSection getOrGenerate(CubePos pos, Function<CubePos, CubicSection> generator) {
        return loaded.computeIfAbsent(pos, generator);
    }

    public CubicSection getIfLoaded(CubePos pos) {
        return loaded.get(pos);
    }

    public int loadedCubeCount() {
        return loaded.size();
    }

    public long estimatedHeapBytes() {
        long sum = 0L;
        for (CubicSection sec : loaded.values()) {
            sum += sec.estimatedHeapBytes();
        }
        return sum;
    }

    /**
     * Load a bounded 3D cubic window around {@code center} ({@code ±horizontalRadius} in X/Z,
     * {@code ±verticalRadius} in Y) and evict farthest cubes if budget is exceeded.
     *
     * @return number of newly generated cubes
     */
    public int ensureWindowAround(
            CubePos center,
            int horizontalRadius,
            int verticalRadius,
            Function<CubePos, CubicSection> generator) {
        int created = 0;
        for (int dy = -verticalRadius; dy <= verticalRadius; dy++) {
            for (int dz = -horizontalRadius; dz <= horizontalRadius; dz++) {
                for (int dx = -horizontalRadius; dx <= horizontalRadius; dx++) {
                    CubePos pos = new CubePos(center.cx() + dx, center.cy() + dy, center.cz() + dz);
                    if (!loaded.containsKey(pos)) {
                        loaded.put(pos, generator.apply(pos));
                        created++;
                    }
                }
            }
        }
        evictIfOverBudget(center);
        return created;
    }

    /** Evict cubes farthest from {@code focus} until both count and heap budgets are satisfied. */
    public int evictIfOverBudget(CubePos focus) {
        long bytes = estimatedHeapBytes();
        if (loaded.size() <= maxCubes && bytes <= maxHeapBytes) {
            return 0;
        }
        List<CubePos> keys = new ArrayList<>(loaded.keySet());
        keys.sort(Comparator.comparingLong((CubePos p) -> p.distanceSquared(focus)).reversed());

        int evicted = 0;
        for (CubePos key : keys) {
            if (loaded.size() <= maxCubes && bytes <= maxHeapBytes) {
                break;
            }
            CubicSection removed = loaded.remove(key);
            if (removed != null) {
                bytes -= removed.estimatedHeapBytes();
                evicted++;
            }
        }
        return evicted;
    }

    public void clear() {
        loaded.clear();
    }
}
