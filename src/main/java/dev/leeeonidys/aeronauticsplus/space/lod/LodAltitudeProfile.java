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
    /** Ground/low-flight outer square half-extent (LOD 8 = 45,056 m). */
    public static final double CURRENT_MAX_HORIZON_METERS = 45_056.0;
    /** High-altitude outer square half-extent (LOD 10 = 180,224 m). */
    public static final double HIGH_ALTITUDE_MAX_HORIZON_METERS = 180_224.0;

    /** Active outer LOD horizon radius (m) scaling smoothly from 45 km (ground) -> 90 km (L9) -> 180 km (L10). */
    public static double activeMaxHorizonMeters(double altitudeAboveSeaMeters, double speedMetersPerSecond) {
        double alt = Math.max(0.0, altitudeAboveSeaMeters);
        double spd = Math.max(0.0, speedMetersPerSecond);
        if (alt >= 1_200.0 || spd >= 150.0) {
            return HIGH_ALTITUDE_MAX_HORIZON_METERS;
        }
        if (alt >= 350.0 || spd >= 60.0) {
            return 90_112.0;
        }
        return CURRENT_MAX_HORIZON_METERS;
    }

    private LodAltitudeProfile() {
    }

    /** Coarse full-coverage fallback tier at low altitudes (32 m cells). */
    public static final int MIN_FALLBACK_LOD_LEVEL = 5;

    /**
     * Outer Chebyshev square half-extent (metres, multiple of 256) for a given {@code lodLevel}.
     * Adjacent tiers share exact powers-of-two boundaries so there is never an overlap or gap.
     */
    public static double squareOuterHalfExtentMeters(int lodLevel) {
        return switch (lodLevel) {
            case 2 -> 512.0;
            case 3 -> 1_024.0;
            case 4 -> 2_048.0;
            case 5 -> 4_608.0;
            case 6 -> 10_240.0;
            case 7 -> 22_528.0;
            case 8 -> 45_056.0;
            case 9 -> 90_112.0;
            default -> 180_224.0;
        };
    }

    /**
     * Inner Chebyshev square half-extent (metres) for {@code lodLevel} given {@code baseLod}.
     * For {@code lodLevel <= baseLod}, returns {@code 0.0} so the active base LOD covers directly
     * underneath the player (never leaving a high-altitude hole).
     */
    public static double squareInnerHalfExtentMeters(int lodLevel, int baseLod) {
        if (lodLevel <= baseLod) {
            return 0.0;
        }
        return squareOuterHalfExtentMeters(lodLevel - 1);
    }

    /** Active full-coverage fallback LOD tier (always {@code >= baseLod} so 0 m is covered). */
    public static int activeFallbackLod(int baseLod) {
        return Math.max(MIN_FALLBACK_LOD_LEVEL, baseLod);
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
        double maxHorizon = activeMaxHorizonMeters(alt, 0.0);
        // At ground level, start soft haze near the outer vanilla ring; at altitude, push out with clarity
        float near = (float) Math.max(vanillaDistM * 0.85, Math.min(18_000.0, 400.0 + alt * 3.0) * altitudeClarityFactor);
        float far = (float) Math.min(maxHorizon, Math.max(near + 2_000.0, 22_000.0 * altitudeClarityFactor));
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
