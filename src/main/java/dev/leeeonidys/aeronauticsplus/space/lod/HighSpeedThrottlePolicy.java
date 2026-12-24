package dev.leeeonidys.aeronauticsplus.space.lod;

import dev.leeeonidys.aeronauticsplus.space.core.Atmosphere;

/**
 * Pure first-principles high-speed & high-altitude chunk-throttle policy (zero Minecraft imports).
 *
 * <p>Computes local speed of sound {@code a = sqrt(γ R T(h))}, Mach number, active 3D cubic
 * LOD level, and the justified fine-detail vanilla chunk radius around a fast-moving craft.</p>
 */
public final class HighSpeedThrottlePolicy {
    public static final int MIN_SAFE_CHUNK_RADIUS = 3;
    private static final double GAMMA_AIR = 1.4;
    private static final double R_AIR_J_PER_KG_K = 287.058;
    private static final VelocityAdaptiveLodPolicy POLICY = VelocityAdaptiveLodPolicy.defaultPolicy();

    private HighSpeedThrottlePolicy() {
    }

    /**
     * Evaluate active LOD level, Mach number, and recommended vanilla chunk-load radius
     * at {@code (speedMetersPerSecond, altitudeMeters)}.
     */
    public static ThrottleSnapshot evaluate(
            double speedMetersPerSecond,
            double altitudeMeters,
            int serverViewDistanceChunks) {
        double v = Math.max(0.0, speedMetersPerSecond);
        double h = Math.max(0.0, altitudeMeters);
        double tempK = Math.max(100.0, Atmosphere.earth().temperatureKelvin(h));
        double speedOfSound = Math.sqrt(GAMMA_AIR * R_AIR_J_PER_KG_K * tempK);
        double mach = v / speedOfSound;

        int speedLod = POLICY.minimumLodForSpeed(v);
        int altitudeLod = POLICY.selectLodLevel(h, v);
        int effectiveLod = Math.max(speedLod, altitudeLod);

        int scaled = (effectiveLod == 0)
                ? serverViewDistanceChunks
                : Math.max(MIN_SAFE_CHUNK_RADIUS, serverViewDistanceChunks >> Math.min(4, (effectiveLod + 1) / 2));
        int recommended = Math.min(serverViewDistanceChunks, Math.max(MIN_SAFE_CHUNK_RADIUS, scaled));
        return new ThrottleSnapshot(v, h, mach, effectiveLod, recommended, recommended < serverViewDistanceChunks);
    }

    /** Immutable high-speed chunk-throttle state for HUD, telemetry, and server chunk policy. */
    public record ThrottleSnapshot(
            double speedMetersPerSecond,
            double altitudeMeters,
            double machNumber,
            int activeLodLevel,
            int recommendedVanillaChunkRadius,
            boolean throttlingActive) {
    }
}
