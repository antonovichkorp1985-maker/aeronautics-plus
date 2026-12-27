package dev.leeeonidys.aeronauticsplus.space.lod;

/**
 * Pure-Java altitude & speed profile for client LOD detail selection, atmospheric horizon fade,
 * and VRAM/range budgeting.
 *
 * <p>Keeps fine detail near the ground and progressively coarsens minimum LOD with altitude and
 * speed so high-altitude flight and hot-air balloon ascent stay smooth within strict CPU/VRAM
 * budgets, while dissolving the outer LOD boundary smoothly into horizon haze (no hard square
 * cut-off).</p>
 */
public final class LodAltitudeProfile {
    /** Current server-streamed outer square half-extent (LOD 8 = 45,056 m). */
    public static final double CURRENT_MAX_HORIZON_METERS = 45_056.0;

    private LodAltitudeProfile() {
    }

    /**
     * Select the finest client LOD level to render for the current altitude above sea level (m)
     * and horizontal speed (m/s).
     *
     * <ul>
     *   <li>Walking / low ground ({@code alt < 180 m, speed < 30 m/s}): {@code LOD 3} (8 m cells)</li>
     *   <li>Low flight ({@code alt < 450 m, speed < 80 m/s}): {@code LOD 4} (16 m cells)</li>
     *   <li>Mid altitude ({@code alt < 1200 m, speed < 220 m/s}): {@code LOD 5} (32 m cells)</li>
     *   <li>High altitude ({@code alt < 3500 m, speed < 500 m/s}): {@code LOD 6} (64 m cells)</li>
     *   <li>Stratosphere / Mach 2+ ({@code alt >= 3500 m} or {@code speed >= 500 m/s}): {@code LOD 7} (128 m cells)</li>
     * </ul>
     */
    public static int selectClientBaseLod(double altitudeAboveSeaMeters, double speedMetersPerSecond) {
        double alt = Math.max(0.0, altitudeAboveSeaMeters);
        double spd = Math.max(0.0, speedMetersPerSecond);
        if (alt >= 3_500.0 || spd >= 500.0) {
            return 7;
        }
        if (alt >= 1_200.0 || spd >= 220.0) {
            return 6;
        }
        if (alt >= 450.0 || spd >= 80.0) {
            return 5;
        }
        if (alt >= 180.0 || spd >= 30.0) {
            return 4;
        }
        return 3;
    }

    /**
     * Compute atmospheric horizon haze factor in {@code [0, 1]} for a terrain column at
     * horizontal distance {@code horizDistMeters} and Chebyshev distance {@code boxDistMeters}.
     *
     * <p>Combines physical distance haze with a smooth outer-edge dissolve across the final
     * 28% of {@code outerHorizonMeters} so the square LOD boundary blends 100% into the horizon
     * sky/fog colour instead of showing a sharp straight edge.</p>
     */
    public static float computeHorizonHaze(
            double horizDistMeters,
            double boxDistMeters,
            double hazeStartMeters,
            double hazeRangeMeters,
            double outerHorizonMeters) {
        double distHaze = (hazeRangeMeters > 1.0)
                ? clamp01((horizDistMeters - hazeStartMeters) / hazeRangeMeters) * 0.78
                : 0.0;
        double edgeStart = outerHorizonMeters * 0.72;
        double edgeEnd = outerHorizonMeters * 0.98;
        double edgeT = (edgeEnd > edgeStart)
                ? clamp01((boxDistMeters - edgeStart) / (edgeEnd - edgeStart))
                : 1.0;
        // Smoothstep for natural horizon dissolve
        double edgeFade = edgeT * edgeT * (3.0 - 2.0 * edgeT);
        return (float) clamp01(Math.max(distHaze, edgeFade));
    }

    /**
     * Compute fog near/far distances for Minecraft's terrain fog so vanilla chunks transition
     * softly into the LOD horizon at ground level and expand naturally with altitude.
     */
    public static FogPlanes computeTerrainFog(
            double altitudeAboveSeaMeters,
            int vanillaRenderDistanceChunks,
            float altitudeClarityFactor) {
        double alt = Math.max(0.0, altitudeAboveSeaMeters);
        double vanillaDistM = Math.max(64.0, vanillaRenderDistanceChunks * 16.0);
        // At ground level, start soft haze near the outer vanilla ring; at altitude, push out with clarity
        float near = (float) Math.max(vanillaDistM * 0.85, Math.min(8_000.0, 400.0 + alt * 2.5) * altitudeClarityFactor);
        float far = (float) Math.min(CURRENT_MAX_HORIZON_METERS, Math.max(near + 2_000.0, 16_000.0 * altitudeClarityFactor));
        return new FogPlanes(near, far);
    }

    /**
     * Geometric horizon distance {@code sqrt(2 R h + h^2)} in metres for reference/diagnostics.
     */
    public static double geometricHorizonMeters(double bodyRadiusMeters, double altitudeMeters) {
        if (bodyRadiusMeters <= 0.0 || altitudeMeters <= 0.0) {
            return 0.0;
        }
        return Math.sqrt(2.0 * bodyRadiusMeters * altitudeMeters + altitudeMeters * altitudeMeters);
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    public record FogPlanes(float nearMeters, float farMeters) {
    }
}
