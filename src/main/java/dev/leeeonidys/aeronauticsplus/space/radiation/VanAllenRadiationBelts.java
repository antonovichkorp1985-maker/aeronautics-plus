package dev.leeeonidys.aeronauticsplus.space.radiation;

/**
 * First-principles 3D planetary magnetosphere & Van Allen trapped radiation belt model
 * for Aeronautics Plus orbital/deep-space flight.
 *
 * <p>Uses dipole McIlwain {@code L}-shell geometry ({@code L = (r / R_body) / cos²(lat)}):
 * <ul>
 *   <li><b>Inner proton belt:</b> {@code L ≈ 1.15 .. 2.8} (Earth peak ~3,800 km equatorial altitude)</li>
 *   <li><b>Outer electron belt:</b> {@code L ≈ 3.0 .. 7.5} (Earth peak ~22,300 km equatorial altitude)</li>
 *   <li><b>Polar cusps:</b> high geomagnetic latitudes ({@code |lat| > 60°}) naturally escape the
 *       trapped belts because {@code L → ∞} as {@code cos(lat) → 0}.</li>
 *   <li><b>Unmagnetized bodies</b> (Moon, Mars): zero trapped belts, exposed directly to
 *       galactic cosmic rays (GCR).</li>
 *   <li><b>Paralyzable Geiger-Müller saturation (1958 Explorer 1 / Van Allen effect):</b>
 *       {@code R_meas = R_true * exp(-R_true * tau_dead)} — under extreme belt flux, an unshielded
 *       Geiger tube saturates and drops to near-zero counts ("goes silent").</li>
 * </ul></p>
 */
public final class VanAllenRadiationBelts {
    /** Earth equatorial radius (m). */
    public static final double EARTH_RADIUS_M = 6_378_137.0;
    /** Earth surface equatorial dipole field strength B0 (Tesla). */
    public static final double EARTH_EQUATORIAL_B0_TESLA = 3.12e-5;
    /** Typical interplanetary Galactic Cosmic Ray (GCR) background dose rate (µSv/h). */
    public static final double INTERPLANETARY_GCR_USV_H = 85.0;
    /** Typical analog Geiger-Müller tube dead time (seconds, ~200 µs). */
    public static final double DEFAULT_GEIGER_DEAD_TIME_S = 2.0e-4;

    private VanAllenRadiationBelts() {
    }

    /** Magnetosphere parameters for any celestial body. */
    public record MagnetosphereSpec(
            String bodyId,
            double bodyRadiusMeters,
            double equatorialB0Tesla) {

        public static final MagnetosphereSpec EARTH =
                new MagnetosphereSpec("earth", EARTH_RADIUS_M, EARTH_EQUATORIAL_B0_TESLA);
        public static final MagnetosphereSpec MOON =
                new MagnetosphereSpec("moon", 1_737_400.0, 0.0);
        public static final MagnetosphereSpec MARS =
                new MagnetosphereSpec("mars", 3_389_500.0, 0.0);

        public static MagnetosphereSpec forBody(String bodyId) {
            if (bodyId == null) {
                return EARTH;
            }
            return switch (bodyId.toLowerCase(java.util.Locale.ROOT)) {
                case "moon" -> MOON;
                case "mars" -> MARS;
                default -> EARTH;
            };
        }
    }

    /**
     * Compute dipole McIlwain {@code L}-shell parameter {@code L = (r / R) / cos²(lat)}.
     * Returns {@link Double#POSITIVE_INFINITY} at the magnetic poles.
     */
    public static double mcIlwainLShell(double altitudeMeters, double magneticLatitudeDeg, double bodyRadiusMeters) {
        double rNorm = Math.max(1.0, (bodyRadiusMeters + Math.max(0.0, altitudeMeters)) / Math.max(1.0, bodyRadiusMeters));
        double cosLat = Math.cos(Math.toRadians(Math.max(-90.0, Math.min(90.0, magneticLatitudeDeg))));
        double cos2 = cosLat * cosLat;
        if (cos2 < 1.0e-6) {
            return Double.POSITIVE_INFINITY;
        }
        return rNorm / cos2;
    }

    /**
     * Sample ambient space radiation environment at {@code altitudeMeters} and
     * {@code magneticLatitudeDeg} around {@code spec}.
     */
    public static BeltSample sample(MagnetosphereSpec spec, double altitudeMeters, double magneticLatitudeDeg) {
        double altM = Math.max(0.0, altitudeMeters);
        double lShell = mcIlwainLShell(altM, magneticLatitudeDeg, spec.bodyRadiusMeters());

        // Atmospheric shielding below 120 km (exponential column attenuation)
        double atmoAtten = (altM < 120_000.0)
                ? Math.exp(-(120_000.0 - altM) / 14_000.0)
                : 1.0;

        // Magnetic field ratio relative to Earth's dipole
        double bRatio = Math.max(0.0, spec.equatorialB0Tesla() / EARTH_EQUATORIAL_B0_TESLA);

        // Galactic Cosmic Rays: partially deflected deep inside a strong magnetosphere
        double gcrShield = (bRatio > 0.01 && Double.isFinite(lShell))
                ? Math.max(0.12, 1.0 - 0.88 * Math.exp(-Math.max(0.0, lShell - 1.0) / (4.5 * bRatio)))
                : 1.0;
        double gcrDoseUsvH = INTERPLANETARY_GCR_USV_H * gcrShield * atmoAtten;

        double innerProtonUsvH = 0.0;
        double outerElectronUsvH = 0.0;
        if (bRatio > 0.05 && Double.isFinite(lShell) && altM >= 450_000.0) {
            // Inner Van Allen proton belt: sharp inner boundary above ~500 km (ISS at 400 km stays safe),
            // peaking at L ~ 1.65 (~4,100 km equatorial altitude)
            double innerAltRamp = Math.min(1.0, Math.max(0.0, (altM - 500_000.0) / 600_000.0));
            double dIn = (lShell - 1.65) / 0.22;
            innerProtonUsvH = 120_000.0 * bRatio * innerAltRamp * Math.exp(-0.5 * dIn * dIn);

            // Outer Van Allen electron belt: peak L ~ 4.5 (~22,300 km equatorial altitude)
            double dOut = (lShell - 4.5) / 0.95;
            outerElectronUsvH = 65_000.0 * bRatio * Math.exp(-0.5 * dOut * dOut);
        }

        double totalDoseUsvH = gcrDoseUsvH + innerProtonUsvH + outerElectronUsvH;
        // Convert dose rate (µSv/h) into true ionizing particle count rate (counts/s) on a reference tube
        double trueCountsPerSec = totalDoseUsvH * 0.45;
        double geigerMeasuredCps = paralyzableGeigerCountRate(trueCountsPerSec, DEFAULT_GEIGER_DEAD_TIME_S);
        boolean saturated = isGeigerSaturated(trueCountsPerSec, DEFAULT_GEIGER_DEAD_TIME_S);

        String zoneName;
        if (innerProtonUsvH >= 1_000.0) {
            zoneName = "INNER_VAN_ALLEN_BELT";
        } else if (outerElectronUsvH >= 1_000.0) {
            zoneName = "OUTER_VAN_ALLEN_BELT";
        } else if (altM < 100_000.0) {
            zoneName = "ATMOSPHERE";
        } else if (bRatio > 0.05 && Double.isFinite(lShell) && lShell < 10.0) {
            zoneName = "MAGNETOSPHERE_SAFE_SLOT";
        } else {
            zoneName = "INTERPLANETARY_GCR";
        }

        return new BeltSample(
                spec.bodyId(), altM, magneticLatitudeDeg, lShell,
                innerProtonUsvH, outerElectronUsvH, gcrDoseUsvH, totalDoseUsvH,
                trueCountsPerSec, geigerMeasuredCps, saturated, zoneName);
    }

    /**
     * Paralyzable Geiger-Müller detector response:
     * {@code R_meas = R_true * exp(-R_true * tau_dead)}.
     * Peaks at {@code R_true = 1 / tau_dead} and collapses toward 0 ("goes silent") under overload.
     */
    public static double paralyzableGeigerCountRate(double trueCountsPerSec, double deadTimeSeconds) {
        double r = Math.max(0.0, trueCountsPerSec);
        double tau = Math.max(0.0, deadTimeSeconds);
        return r * Math.exp(-r * tau);
    }

    /** True when particle flux exceeds the detector turnover point {@code R_true > 1 / tau_dead}. */
    public static boolean isGeigerSaturated(double trueCountsPerSec, double deadTimeSeconds) {
        if (deadTimeSeconds <= 0.0) {
            return false;
        }
        return trueCountsPerSec > (1.0 / deadTimeSeconds);
    }

    public record BeltSample(
            String bodyId,
            double altitudeMeters,
            double magneticLatitudeDeg,
            double lShell,
            double innerProtonDoseUsvPerHour,
            double outerElectronDoseUsvPerHour,
            double gcrDoseUsvPerHour,
            double totalDoseUsvPerHour,
            double trueCountsPerSec,
            double geigerMeasuredCountsPerSec,
            boolean geigerSaturated,
            String zoneName) {
    }
}
