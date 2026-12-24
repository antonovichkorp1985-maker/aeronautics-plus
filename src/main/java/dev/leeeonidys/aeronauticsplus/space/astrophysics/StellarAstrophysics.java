package dev.leeeonidys.aeronauticsplus.space.astrophysics;

/**
 * First-principles stellar, radiative, and planetary astrophysics.
 *
 * <p>Computes stellar luminosity, Wien spectral peak, inverse-square irradiance, radiation
 * pressure (solar sails), planetary equilibrium & Eddington greenhouse temperatures, habitable
 * zone bounds, Hill sphere, and Laplace sphere of influence directly from physical properties
 * (mass, radius, effective temperature, albedo, optical depth) — zero lookup tables.</p>
 */
public final class StellarAstrophysics {
    /** Runaway greenhouse inner habitable zone flux threshold (Kopparapu et al., ~1.107 S₀). */
    private static final double HZ_INNER_FLUX_W_PER_M2 = 1_506.0;
    /** Maximum CO₂ greenhouse outer habitable zone flux threshold (Kopparapu et al., ~0.356 S₀). */
    private static final double HZ_OUTER_FLUX_W_PER_M2 = 484.0;

    private StellarAstrophysics() {
    }

    /** Stefan–Boltzmann bolometric luminosity L = 4π R² σ T_eff⁴ in watts. */
    public static double luminosityWatts(double radiusMeters, double effectiveTemperatureKelvin) {
        if (!(radiusMeters > 0.0) || !(effectiveTemperatureKelvin > 0.0)) {
            throw new IllegalArgumentException("Radius and effective temperature must be positive");
        }
        double t2 = effectiveTemperatureKelvin * effectiveTemperatureKelvin;
        return 4.0 * Math.PI * radiusMeters * radiusMeters
                * PhysicalConstants.STEFAN_BOLTZMANN_W_PER_M2_K4 * t2 * t2;
    }

    /** Wien's displacement law peak blackbody wavelength λ_peak = b / T_eff in meters. */
    public static double wienPeakWavelengthMeters(double effectiveTemperatureKelvin) {
        if (!(effectiveTemperatureKelvin > 0.0) || !Double.isFinite(effectiveTemperatureKelvin)) {
            throw new IllegalArgumentException("Effective temperature must be finite and positive");
        }
        return PhysicalConstants.WIEN_B_M_K / effectiveTemperatureKelvin;
    }

    /** Inverse-square radiative flux F(r) = L / (4π r²) in W/m². */
    public static double irradianceWattsPerM2(double luminosityWatts, double distanceMeters) {
        if (luminosityWatts < 0.0 || !(distanceMeters > 0.0)) {
            throw new IllegalArgumentException("Luminosity must be >= 0 and distance > 0");
        }
        return luminosityWatts / (4.0 * Math.PI * distanceMeters * distanceMeters);
    }

    /**
     * Radiation pressure on a surface with reflectivity R ∈ [0, 1] at irradiance F:
     * P_rad = (1 + R) · F / c in pascals (R = 0 black absorber, R = 1 ideal mirror solar sail).
     */
    public static double radiationPressurePascals(double irradianceWattsPerM2, double reflectivity) {
        if (irradianceWattsPerM2 < 0.0 || reflectivity < 0.0 || reflectivity > 1.0) {
            throw new IllegalArgumentException("Irradiance must be >= 0 and reflectivity in [0, 1]");
        }
        return (1.0 + reflectivity) * irradianceWattsPerM2 / PhysicalConstants.C_M_PER_S;
    }

    /**
     * Planetary radiative equilibrium temperature (fast rotator, full heat redistribution):
     * T_eq = (F (1 − A) / (4 σ))^(1/4) in kelvin.
     */
    public static double equilibriumTemperatureKelvin(double irradianceWattsPerM2, double bondAlbedo) {
        if (irradianceWattsPerM2 < 0.0 || bondAlbedo < 0.0 || bondAlbedo >= 1.0) {
            throw new IllegalArgumentException("Irradiance must be >= 0 and Bond albedo in [0, 1)");
        }
        if (irradianceWattsPerM2 == 0.0) {
            return 0.0;
        }
        double absorbed = irradianceWattsPerM2 * (1.0 - bondAlbedo);
        return Math.pow(absorbed / (4.0 * PhysicalConstants.STEFAN_BOLTZMANN_W_PER_M2_K4), 0.25);
    }

    /**
     * Grey-atmosphere Eddington greenhouse surface temperature:
     * T_surf = T_eq · (1 + 3/4 · τ_IR)^(1/4), where τ_IR ≥ 0 is thermal infrared optical depth.
     */
    public static double surfaceTemperatureWithGreenhouseKelvin(
            double equilibriumTemperatureKelvin,
            double infraredOpticalDepth) {
        if (equilibriumTemperatureKelvin < 0.0 || infraredOpticalDepth < 0.0) {
            throw new IllegalArgumentException("Temperature and optical depth must be non-negative");
        }
        return equilibriumTemperatureKelvin * Math.pow(1.0 + 0.75 * infraredOpticalDepth, 0.25);
    }

    /** Conservative radiative habitable zone inner and outer radii [r_in, r_out] in meters. */
    public static HabitableZoneBounds habitableZoneMeters(double luminosityWatts) {
        if (!(luminosityWatts > 0.0)) {
            throw new IllegalArgumentException("Luminosity must be positive");
        }
        double inner = Math.sqrt(luminosityWatts / (4.0 * Math.PI * HZ_INNER_FLUX_W_PER_M2));
        double outer = Math.sqrt(luminosityWatts / (4.0 * Math.PI * HZ_OUTER_FLUX_W_PER_M2));
        return new HabitableZoneBounds(inner, outer);
    }

    /** Hill sphere radius r_H = a (1 − e) (m / (3 M))^(1/3) in meters. */
    public static double hillSphereRadiusMeters(
            double semiMajorAxisMeters,
            double eccentricity,
            double secondaryMassKg,
            double primaryMassKg) {
        if (!(semiMajorAxisMeters > 0.0) || eccentricity < 0.0 || eccentricity >= 1.0
                || !(secondaryMassKg > 0.0) || !(primaryMassKg > 0.0)) {
            throw new IllegalArgumentException("Invalid Hill sphere parameters");
        }
        return semiMajorAxisMeters * (1.0 - eccentricity) * Math.cbrt(secondaryMassKg / (3.0 * primaryMassKg));
    }

    /** Laplace sphere of influence radius r_SOI = a (m / M)^(2/5) in meters. */
    public static double sphereOfInfluenceRadiusMeters(
            double semiMajorAxisMeters,
            double secondaryMassKg,
            double primaryMassKg) {
        if (!(semiMajorAxisMeters > 0.0) || !(secondaryMassKg > 0.0) || !(primaryMassKg > 0.0)) {
            throw new IllegalArgumentException("Invalid SOI parameters");
        }
        return semiMajorAxisMeters * Math.pow(secondaryMassKg / primaryMassKg, 0.4);
    }

    /** Escape velocity v_esc = sqrt(2 G M / r) in m/s. */
    public static double escapeVelocityMetersPerSecond(double massKg, double radiusMeters) {
        if (!(massKg > 0.0) || !(radiusMeters > 0.0)) {
            throw new IllegalArgumentException("Mass and radius must be positive");
        }
        return Math.sqrt((2.0 * PhysicalConstants.G_M3_PER_KG_S2 * massKg) / radiusMeters);
    }

    /** Circular orbital velocity v_circ = sqrt(G M / r) in m/s. */
    public static double circularVelocityMetersPerSecond(double massKg, double radiusMeters) {
        if (!(massKg > 0.0) || !(radiusMeters > 0.0)) {
            throw new IllegalArgumentException("Mass and radius must be positive");
        }
        return Math.sqrt((PhysicalConstants.G_M3_PER_KG_S2 * massKg) / radiusMeters);
    }

    /** Inner and outer radii of a star's radiative habitable zone in meters. */
    public record HabitableZoneBounds(double innerRadiusMeters, double outerRadiusMeters) {
    }
}
