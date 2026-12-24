package dev.leeeonidys.aeronauticsplus.space.lod;

import dev.leeeonidys.aeronauticsplus.space.core.SolarSystem;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-function, thread-safe planetary relief and optical surface sampler for background
 * parallel LOD batch generation, with a lock-free real-world (TFC / modded terrain) cache.
 *
 * <p>When real chunks have been observed (e.g. TerraFirmaCraft mountains, rivers, and oceans),
 * their true elevation and surface colour are cached per coarse cell so distant LOD cubes
 * preserve the exact modded world terrain you flew over instead of replacing it with noise.
 * Computes planetary curvature drop {@code Δy = -d_h² / (2 R_body)} directly from the body's
 * physical radius.</p>
 */
public final class PlanetaryReliefSampler {
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;
    private static final double INV_2_53 = 0x1.0p-53;
    private static final int CACHE_CELL_METERS = 32;
    private static final int MAX_CACHED_CELLS = 65_536;
    private static final ConcurrentHashMap<Long, ReliefSample> REAL_WORLD_CACHE = new ConcurrentHashMap<>();

    private PlanetaryReliefSampler() {
    }

    /** Record an observed real-world terrain point (e.g. from TFC or vanilla loaded chunks). */
    public static void recordObservedSurface(double x, double z, ReliefSample sample) {
        if (sample == null) {
            return;
        }
        if (REAL_WORLD_CACHE.size() >= MAX_CACHED_CELLS) {
            REAL_WORLD_CACHE.clear();
        }
        REAL_WORLD_CACHE.put(cacheKey(x, z), sample);
    }

    /** Clear cached real-world surface observations (called on dimension change / logout). */
    public static void clearObservedCache() {
        REAL_WORLD_CACHE.clear();
    }

    /** Number of cached real-world terrain cells (for diagnostics & tests). */
    public static int observedCacheSize() {
        return REAL_WORLD_CACHE.size();
    }

    private static long cacheKey(double x, double z) {
        int gx = Math.floorDiv((int) Math.floor(x), CACHE_CELL_METERS);
        int gz = Math.floorDiv((int) Math.floor(z), CACHE_CELL_METERS);
        return (((long) gx) << 32) ^ (gz & 0xFFFFFFFFL);
    }

    /** Sample surface elevation (m) and physical surface RGB reflectance at world (x, z). */
    public static ReliefSample sample(String bodyId, long seed, double x, double z) {
        ReliefSample observed = REAL_WORLD_CACHE.get(cacheKey(x, z));
        if (observed != null) {
            return observed;
        }
        if ("moon".equalsIgnoreCase(bodyId)) {
            double h = 62.0
                    + 9.5 * fbm(seed, x * 0.0031, z * 0.0031, 4)
                    + 7.5 * fbm(seed ^ 11L, x * 0.017, z * 0.017, 4);
            float shade = (float) clamp01(0.46 + (h - 62.0) * 0.004);
            return new ReliefSample(h, shade, shade, shade * 1.02f, false);
        }
        if ("mars".equalsIgnoreCase(bodyId)) {
            double h = 70.0
                    + 11.0 * fbm(seed, x * 0.0022, z * 0.0022, 4)
                    + 3.6 * fbm(seed ^ 23L, x * 0.011, z * 0.055, 3);
            float r = (float) clamp01(0.66 + (h - 70.0) * 0.003);
            float g = (float) clamp01(0.36 + (h - 70.0) * 0.002);
            float b = (float) clamp01(0.22 + (h - 70.0) * 0.001);
            return new ReliefSample(h, r, g, b, false);
        }
        // Earth macro-relief: continuous continental shelf, abyssal ocean, and alpine ranges
        double continent = fbm(seed, x * 0.00018, z * 0.00018, 5);
        double ridgeRaw = 1.0 - Math.abs(fbm(seed ^ 37L, x * 0.00055, z * 0.00055, 4));
        double mountain = Math.pow(Math.max(0.0, ridgeRaw - 0.35) / 0.65, 2.2) * 4_500.0;
        double detail = 65.0 * fbm(seed ^ 71L, x * 0.0035, z * 0.0035, 3);
        double elev = (continent > 0.0)
                ? 62.0 + continent * 1_600.0 + mountain * continent + detail
                : 62.0 + continent * 5_500.0;

        boolean submerged = elev < 62.0;
        if (submerged) {
            double depthFrac = clamp01((62.0 - elev) / 4_000.0);
            float r = (float) lerp(0.10, 0.03, depthFrac);
            float g = (float) lerp(0.34, 0.11, depthFrac);
            float b = (float) lerp(0.56, 0.28, depthFrac);
            return new ReliefSample(62.0, r, g, b, true);
        }
        double altAboveSea = elev - 62.0;
        if (altAboveSea > 2_800.0) {
            // Snow-capped high peaks (Everest / alpine zone)
            return new ReliefSample(elev, 0.90f, 0.92f, 0.96f, false);
        }
        if (altAboveSea > 1_200.0) {
            // Exposed alpine rock
            double t = clamp01((altAboveSea - 1_200.0) / 1_600.0);
            return new ReliefSample(elev,
                    (float) lerp(0.42, 0.62, t),
                    (float) lerp(0.40, 0.60, t),
                    (float) lerp(0.38, 0.62, t),
                    false);
        }
        // Temperate lowland / highland vegetation
        double t = clamp01(altAboveSea / 1_200.0);
        return new ReliefSample(elev,
                (float) lerp(0.24, 0.38, t),
                (float) lerp(0.48, 0.42, t),
                (float) lerp(0.22, 0.28, t),
                false);
    }

    /**
     * Curvature vertical drop {@code Δy = -d_h² / (2 R_body)} in metres for horizontal
     * distance {@code horizontalDistanceMeters} on celestial body {@code bodyId}.
     */
    public static double curvatureDropMeters(String bodyId, double horizontalDistanceMeters) {
        double radius = bodyRadiusMeters(bodyId);
        if (!(radius > 0.0)) {
            return 0.0;
        }
        return -(horizontalDistanceMeters * horizontalDistanceMeters) / (2.0 * radius);
    }

    /** Physical mean radius of the body in metres (derived from {@link SolarSystem}). */
    public static double bodyRadiusMeters(String bodyId) {
        try {
            return SolarSystem.body(bodyId).radiusMeters();
        } catch (IllegalArgumentException ignored) {
            return SolarSystem.earth().radiusMeters();
        }
    }

    /** Build a {@link ParallelLodBatchStreamer.CubicLodSample} for one 3D cube in a worker thread. */
    public static ParallelLodBatchStreamer.CubicLodSample generateCubicSample(
            String bodyId, long seed, CubicSectionKey key) {
        double size = key.sizeMeters();
        double minX = key.cx() * size;
        double minY = key.cy() * size;
        double minZ = key.cz() * size;
        double cx = minX + 0.5 * size;
        double cz = minZ + 0.5 * size;

        ReliefSample center = sample(bodyId, seed, cx, cz);
        ReliefSample c0 = sample(bodyId, seed, minX, minZ);
        ReliefSample c1 = sample(bodyId, seed, minX + size, minZ);
        ReliefSample c2 = sample(bodyId, seed, minX, minZ + size);
        ReliefSample c3 = sample(bodyId, seed, minX + size, minZ + size);

        double minE = Math.min(center.elevationMeters(),
                Math.min(Math.min(c0.elevationMeters(), c1.elevationMeters()),
                        Math.min(c2.elevationMeters(), c3.elevationMeters())));
        double maxE = Math.max(center.elevationMeters(),
                Math.max(Math.max(c0.elevationMeters(), c1.elevationMeters()),
                        Math.max(c2.elevationMeters(), c3.elevationMeters())));
        boolean containsSurface = maxE >= minY && minE <= (minY + size);
        return new ParallelLodBatchStreamer.CubicLodSample(
                key, center.elevationMeters(), minE, maxE, containsSurface, center.submerged());
    }

    private static double fbm(long seed, double x, double z, int octaves) {
        double sum = 0.0;
        double amp = 1.0;
        double norm = 0.0;
        double freq = 1.0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * value2(seed + i * 1013L, x * freq, z * freq);
            norm += amp;
            amp *= 0.5;
            freq *= 2.0;
        }
        return sum / norm;
    }

    private static double value2(long seed, double x, double z) {
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        double fx = smooth(x - xi);
        double fz = smooth(z - zi);
        double a = unit(seed, xi, zi);
        double b = unit(seed, xi + 1, zi);
        double c = unit(seed, xi, zi + 1);
        double d = unit(seed, xi + 1, zi + 1);
        return lerp(lerp(a, b, fx), lerp(c, d, fx), fz) * 2.0 - 1.0;
    }

    private static double unit(long seed, int x, int z) {
        long h = seed ^ (x * GOLDEN) ^ (z * 0x165667B19E3779F9L);
        h += GOLDEN;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h = h ^ (h >>> 31);
        return (h >>> 11) * INV_2_53;
    }

    private static double smooth(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    /** Surface elevation and optical RGB colour at a planetary coordinate. */
    public record ReliefSample(
            double elevationMeters,
            float r,
            float g,
            float b,
            boolean submerged) {
    }
}
