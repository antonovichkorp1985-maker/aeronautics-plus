package dev.leeeonidys.aeronauticsplus.space.astrophysics;

/**
 * First-principles Special and General Relativity physics for high-speed spaceflight,
 * interstellar propulsion, and strong gravitational fields (neutron stars, black holes).
 *
 * <p>All quantities are computed strictly from fundamental physical laws and object properties
 * (mass, spin parameter, radius, velocity) — zero lookup tables.</p>
 */
public final class RelativityPhysics {
    private RelativityPhysics() {
    }

    // ==================== Special Relativity ====================

    /** Normalized speed β = v / c. Must satisfy |β| < 1 for massive particles. */
    public static double beta(double speedMetersPerSecond) {
        double b = speedMetersPerSecond / PhysicalConstants.C_M_PER_S;
        if (!(Math.abs(b) < 1.0) || !Double.isFinite(b)) {
            throw new IllegalArgumentException("Speed must be finite and strictly less than c");
        }
        return b;
    }

    /** Lorentz factor γ = 1 / sqrt(1 − β²). */
    public static double lorentzFactor(double speedMetersPerSecond) {
        double b = beta(speedMetersPerSecond);
        return 1.0 / Math.sqrt(1.0 - b * b);
    }

    /** Rapidity φ = atanh(v / c). Additive under collinear Lorentz boosts. */
    public static double rapidity(double speedMetersPerSecond) {
        double b = beta(speedMetersPerSecond);
        return 0.5 * Math.log((1.0 + b) / (1.0 - b));
    }

    /** Proper time elapsed on a ship moving at speed v during coordinate interval dt: dτ = dt / γ. */
    public static double properTimeSeconds(double coordinateTimeSeconds, double speedMetersPerSecond) {
        if (coordinateTimeSeconds < 0.0 || !Double.isFinite(coordinateTimeSeconds)) {
            throw new IllegalArgumentException("Coordinate time must be finite and non-negative");
        }
        return coordinateTimeSeconds / lorentzFactor(speedMetersPerSecond);
    }

    /** Relativistic kinetic energy K = (γ − 1) m c² in joules. */
    public static double relativisticKineticEnergyJoules(double restMassKg, double speedMetersPerSecond) {
        if (restMassKg < 0.0 || !Double.isFinite(restMassKg)) {
            throw new IllegalArgumentException("Rest mass must be finite and non-negative");
        }
        double b = beta(speedMetersPerSecond);
        // Numerically stable for small β: γ - 1 = β² / (1 + sqrt(1 - β²)) * γ
        double root = Math.sqrt(1.0 - b * b);
        double gammaMinusOne = (b * b) / (root * (1.0 + root));
        return gammaMinusOne * restMassKg * PhysicalConstants.C2;
    }

    /** Collinear relativistic velocity addition u' = (u + v) / (1 + u v / c²), m/s. */
    public static double addVelocitiesMetersPerSecond(double uMetersPerSec, double vMetersPerSec) {
        double bu = beta(uMetersPerSec);
        double bv = beta(vMetersPerSec);
        return PhysicalConstants.C_M_PER_S * ((bu + bv) / (1.0 + bu * bv));
    }

    /**
     * Relativistic Tsiolkovsky rocket equation:
     * Δv = c · tanh((v_e / c) · ln(m₀ / m_f)), m/s.
     * Approaches classical v_e · ln(m₀ / m_f) for v_e ≪ c and never exceeds c.
     */
    public static double relativisticRocketDeltaVMetersPerSecond(
            double exhaustVelocityMetersPerSec,
            double initialMassKg,
            double finalMassKg) {
        if (!(exhaustVelocityMetersPerSec >= 0.0) || exhaustVelocityMetersPerSec > PhysicalConstants.C_M_PER_S) {
            throw new IllegalArgumentException("Exhaust velocity must be in [0, c]");
        }
        if (!(initialMassKg > 0.0) || !(finalMassKg > 0.0) || finalMassKg > initialMassKg) {
            throw new IllegalArgumentException("Masses must satisfy 0 < finalMass <= initialMass");
        }
        double rapidityGain = (exhaustVelocityMetersPerSec / PhysicalConstants.C_M_PER_S)
                * Math.log(initialMassKg / finalMassKg);
        return PhysicalConstants.C_M_PER_S * Math.tanh(rapidityGain);
    }

    /**
     * Relativistic Doppler frequency ratio f_obs / f_emit for a source moving at speed v
     * at angle θ (radians) from the line of sight (θ = 0 receding, θ = π approaching, θ = π/2 transverse):
     * f_obs / f_emit = 1 / (γ (1 + β cos θ)).
     */
    public static double relativisticDopplerFactor(double speedMetersPerSecond, double angleRadians) {
        double b = beta(speedMetersPerSecond);
        double g = 1.0 / Math.sqrt(1.0 - b * b);
        return 1.0 / (g * (1.0 + b * Math.cos(angleRadians)));
    }

    /**
     * Relativistic aberration of starlight: observed angle θ' for a source at rest-frame angle θ
     * relative to the ship's forward velocity vector:
     * cos θ' = (cos θ + β) / (1 + β cos θ).
     */
    public static double aberratedAngleRadians(double restFrameAngleRadians, double speedMetersPerSecond) {
        double b = beta(speedMetersPerSecond);
        double cosTheta = Math.cos(restFrameAngleRadians);
        double cosPrime = (cosTheta + b) / (1.0 + b * cosTheta);
        return Math.acos(Math.max(-1.0, Math.min(1.0, cosPrime)));
    }

    /**
     * Relativistic constant-proper-acceleration flip-and-burn (brachistochrone) interstellar transit
     * over distance D with proper acceleration a (accelerate to midpoint, flip, decelerate to rest).
     */
    public static RelativisticTransitResult constantAccelerationTransit(
            double distanceMeters,
            double properAccelerationMPerS2) {
        if (distanceMeters < 0.0 || !Double.isFinite(distanceMeters)) {
            throw new IllegalArgumentException("Distance must be finite and non-negative");
        }
        if (!(properAccelerationMPerS2 > 0.0) || !Double.isFinite(properAccelerationMPerS2)) {
            throw new IllegalArgumentException("Proper acceleration must be finite and positive");
        }
        if (distanceMeters == 0.0) {
            return new RelativisticTransitResult(0.0, 0.0, 0.0, 1.0);
        }
        double c = PhysicalConstants.C_M_PER_S;
        double halfD = 0.5 * distanceMeters;
        double x = (properAccelerationMPerS2 * halfD) / PhysicalConstants.C2;
        double peakGamma = 1.0 + x;
        double halfProperTime = (c / properAccelerationMPerS2) * acosh(peakGamma);
        double halfCoordTime = (c / properAccelerationMPerS2) * Math.sqrt(peakGamma * peakGamma - 1.0);
        double peakSpeed = c * Math.sqrt(1.0 - 1.0 / (peakGamma * peakGamma));
        return new RelativisticTransitResult(
                2.0 * halfCoordTime,
                2.0 * halfProperTime,
                peakSpeed,
                peakGamma);
    }

    // ==================== General Relativity ====================

    /** Schwarzschild radius r_s = 2 G M / c² in meters. */
    public static double schwarzschildRadiusMeters(double massKg) {
        if (massKg < 0.0 || !Double.isFinite(massKg)) {
            throw new IllegalArgumentException("Mass must be finite and non-negative");
        }
        return (2.0 * PhysicalConstants.G_M3_PER_KG_S2 * massKg) / PhysicalConstants.C2;
    }

    /** Schwarzschild photon sphere radius r_ph = 3/2 · r_s in meters. */
    public static double photonSphereRadiusMeters(double massKg) {
        return 1.5 * schwarzschildRadiusMeters(massKg);
    }

    /** Schwarzschild innermost stable circular orbit r_ISCO = 3 · r_s in meters. */
    public static double schwarzschildIscoRadiusMeters(double massKg) {
        return 3.0 * schwarzschildRadiusMeters(massKg);
    }

    /**
     * Kerr black hole outer event horizon radius r_+ = (G M / c²) · (1 + sqrt(1 − a_*²)) in meters,
     * where dimensionless spin a_* = J c / (G M²) ∈ [0, 1].
     */
    public static double kerrEventHorizonRadiusMeters(double massKg, double dimensionlessSpin) {
        if (dimensionlessSpin < 0.0 || dimensionlessSpin > 1.0 || !Double.isFinite(dimensionlessSpin)) {
            throw new IllegalArgumentException("Dimensionless Kerr spin must be in [0, 1]");
        }
        double rg = 0.5 * schwarzschildRadiusMeters(massKg);
        return rg * (1.0 + Math.sqrt(1.0 - dimensionlessSpin * dimensionlessSpin));
    }

    /**
     * Gravitational time dilation factor dτ / dt = sqrt(1 − r_s / r) for a static observer at radius r > r_s.
     */
    public static double gravitationalTimeDilation(double massKg, double radiusMeters) {
        double rs = schwarzschildRadiusMeters(massKg);
        if (!(radiusMeters > rs) || !Double.isFinite(radiusMeters)) {
            throw new IllegalArgumentException("Radius must be strictly greater than Schwarzschild radius");
        }
        return Math.sqrt(1.0 - rs / radiusMeters);
    }

    /**
     * Combined gravitational + kinematic time dilation dτ / dt = sqrt(1 − r_s / r − v² / c²)
     * in the weak-to-moderate Schwarzschild metric (used for GPS/orbital clock synchronization).
     */
    public static double orbitalTimeDilation(double massKg, double radiusMeters, double speedMetersPerSecond) {
        double rs = schwarzschildRadiusMeters(massKg);
        double b = beta(speedMetersPerSecond);
        double inside = 1.0 - (rs / radiusMeters) - (b * b);
        if (!(inside > 0.0)) {
            throw new IllegalArgumentException("Invalid timelike worldline (1 - r_s/r - v²/c² <= 0)");
        }
        return Math.sqrt(inside);
    }

    /** Gravitational redshift z_g = (1 / sqrt(1 − r_s / r)) − 1 for light escaping from radius r to infinity. */
    public static double gravitationalRedshift(double massKg, double emissionRadiusMeters) {
        return (1.0 / gravitationalTimeDilation(massKg, emissionRadiusMeters)) - 1.0;
    }

    /**
     * General-relativistic apsidal (perihelion) precession per orbit in radians:
     * Δφ = 6π G M / (c² a (1 − e²)).
     */
    public static double perihelionPrecessionRadiansPerOrbit(
            double centralMassKg,
            double semiMajorAxisMeters,
            double eccentricity) {
        if (!(semiMajorAxisMeters > 0.0) || !(eccentricity >= 0.0 && eccentricity < 1.0)) {
            throw new IllegalArgumentException("Require a > 0 and 0 <= e < 1");
        }
        double denom = PhysicalConstants.C2 * semiMajorAxisMeters * (1.0 - eccentricity * eccentricity);
        return (6.0 * Math.PI * PhysicalConstants.G_M3_PER_KG_S2 * centralMassKg) / denom;
    }

    /** Radial tidal acceleration gradient dg/dr = 2 G M / r³ in s⁻². */
    public static double tidalGradientPerSecondSquared(double centralMassKg, double distanceMeters) {
        if (!(distanceMeters > 0.0) || !Double.isFinite(distanceMeters)) {
            throw new IllegalArgumentException("Distance must be finite and positive");
        }
        return (2.0 * PhysicalConstants.G_M3_PER_KG_S2 * centralMassKg)
                / (distanceMeters * distanceMeters * distanceMeters);
    }

    /**
     * Roche limit for a satellite of density ρ_sat orbiting a primary of radius R_pri and density ρ_pri:
     * rigid body factor ≈ 1.26, fluid body factor ≈ 2.44.
     */
    public static double rocheLimitMeters(
            double primaryRadiusMeters,
            double primaryDensityKgPerM3,
            double satelliteDensityKgPerM3,
            boolean fluidSatellite) {
        if (!(primaryRadiusMeters > 0.0) || !(primaryDensityKgPerM3 > 0.0) || !(satelliteDensityKgPerM3 > 0.0)) {
            throw new IllegalArgumentException("Radius and densities must be positive");
        }
        double factor = fluidSatellite ? 2.44 : 1.26;
        return factor * primaryRadiusMeters * Math.cbrt(primaryDensityKgPerM3 / satelliteDensityKgPerM3);
    }

    private static double acosh(double x) {
        return Math.log(x + Math.sqrt(x * x - 1.0));
    }

    /** Result of a relativistic constant-proper-acceleration interstellar transit. */
    public record RelativisticTransitResult(
            double coordinateTimeSeconds,
            double properShipTimeSeconds,
            double peakSpeedMetersPerSecond,
            double peakLorentzFactor) {
    }
}
