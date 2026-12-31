package dev.leeeonidys.aeronauticsplus.space.radiation;

import dev.leeeonidys.aeronauticsplus.space.core.CelestialBody;
import dev.leeeonidys.aeronauticsplus.space.core.SolarSystem;

import java.util.Locale;

/**
 * First-principles 3D planetary magnetosphere, trapped radiation belt clouds (Van Allen belts),
 * and coupled gravitational field ({@code g(r) = mu / r²}, {@code v_esc = sqrt(2 mu / r)}) for
 * all celestial bodies in {@link SolarSystem}.
 *
 * <p>Uses dipole McIlwain {@code L}-shell geometry ({@code L = (r / R_body) / cos²(lat)}):
 * <ul>
 *   <li><b>Earth ({@code B0 = 31.2 µT}):</b> inner proton belt ({@code L ≈ 1.65}), slot, outer electron belt ({@code L ≈ 4.5})</li>
 *   <li><b>Jupiter ({@code B0 = 428 µT}):</b> intense synchrotron/trapped belts engulfing Io &amp; Europa</li>
 *   <li><b>Saturn, Uranus, Neptune, Mercury, Ganymede:</b> scaled directly from their physical dipole {@code B0}</li>
 *   <li><b>Moon, Mars, Venus ({@code B0 ≈ 0}):</b> zero trapped belts, exposed directly to galactic cosmic rays (GCR)</li>
 * </ul>
 * Ambient space dose rates (µSv/h) can be fed directly into Fundamental Science's radiation /
 * detector / shielding physics when both mods are installed.</p>
 */
public final class VanAllenRadiationBelts {
    /** Earth equatorial surface dipole field strength B0 (Tesla). */
    public static final double EARTH_EQUATORIAL_B0_TESLA = 3.12e-5;
    /** Typical interplanetary Galactic Cosmic Ray (GCR) background dose rate (µSv/h). */
    public static final double INTERPLANETARY_GCR_USV_H = 85.0;
    /** Reference analog Geiger-Müller tube dead time (seconds, ~200 µs) for belt saturation telemetry. */
    public static final double DEFAULT_GEIGER_DEAD_TIME_S = 2.0e-4;

    private VanAllenRadiationBelts() {
    }

    /** Magnetosphere + gravity parameters coupled directly to {@link SolarSystem} celestial bodies. */
    public record MagnetosphereSpec(
            String bodyId,
            double bodyRadiusMeters,
            double gravitationalMuM3PerS2,
            double equatorialB0Tesla) {

        public static MagnetosphereSpec forBody(String bodyId) {
            String key = (bodyId == null || bodyId.isBlank()) ? "earth" : bodyId.toLowerCase(Locale.ROOT);
            CelestialBody body;
            try {
                body = SolarSystem.body(key);
            } catch (IllegalArgumentException ignored) {
                body = SolarSystem.earth();
                key = "earth";
            }
            double b0 = switch (key) {
                case "mercury" -> 3.0e-7;
                case "earth" -> EARTH_EQUATORIAL_B0_TESLA;
                case "jupiter" -> 4.28e-4;
                case "saturn" -> 2.1e-5;
                case "uranus" -> 2.3e-5;
                case "neptune" -> 1.4e-5;
                case "ganymede" -> 7.5e-7;
                default -> 0.0; // Venus, Moon, Mars, small moons -> no global intrinsic dipole
            };
            return new MagnetosphereSpec(body.id(), body.radiusMeters(), body.gravitationalParameter(), b0);
        }

        public static final MagnetosphereSpec EARTH = forBody("earth");
        public static final MagnetosphereSpec MOON = forBody("moon");
        public static final MagnetosphereSpec MARS = forBody("mars");
        public static final MagnetosphereSpec JUPITER = forBody("jupiter");
        public static final MagnetosphereSpec SATURN = forBody("saturn");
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
     * Sample ambient 3D space radiation belt cloud and planetary gravitational field at
     * {@code altitudeMeters} and {@code magneticLatitudeDeg} around {@code spec}.
     */
    public static BeltSample sample(MagnetosphereSpec spec, double altitudeMeters, double magneticLatitudeDeg) {
        double altM = Math.max(0.0, altitudeMeters);
        double r = spec.bodyRadiusMeters() + altM;
        double gravityMPerS2 = spec.gravitationalMuM3PerS2() / (r * r);
        double escapeVelMPerS = Math.sqrt(2.0 * spec.gravitationalMuM3PerS2() / r);
        double lShell = mcIlwainLShell(altM, magneticLatitudeDeg, spec.bodyRadiusMeters());

        // Atmospheric shielding below 120 km (for bodies with atmospheres)
        boolean hasAtmo = !"moon".equals(spec.bodyId()) && !"mercury".equals(spec.bodyId())
                && !"ganymede".equals(spec.bodyId());
        double atmoAtten = (hasAtmo && altM < 120_000.0)
                ? Math.exp(-(120_000.0 - altM) / 14_000.0)
                : 1.0;

        double bRatio = Math.max(0.0, spec.equatorialB0Tesla() / EARTH_EQUATORIAL_B0_TESLA);

        // Galactic Cosmic Rays: deflected inside strong magnetospheres
        double gcrShield = (bRatio > 0.01 && Double.isFinite(lShell))
                ? Math.max(0.12, 1.0 - 0.88 * Math.exp(-Math.max(0.0, lShell - 1.0) / (4.5 * Math.sqrt(bRatio))))
                : 1.0;
        double gcrDoseUsvH = INTERPLANETARY_GCR_USV_H * gcrShield * atmoAtten;

        double innerProtonUsvH = 0.0;
        double outerElectronUsvH = 0.0;
        double minInnerAltM = Math.max(450_000.0, spec.bodyRadiusMeters() * 0.07);
        if (bRatio > 0.005 && Double.isFinite(lShell) && altM >= minInnerAltM) {
            double innerAltRamp = Math.min(1.0, Math.max(0.0, (altM - minInnerAltM) / Math.max(600_000.0, spec.bodyRadiusMeters() * 0.09)));
            double dIn = (lShell - 1.65) / 0.22;
            innerProtonUsvH = 120_000.0 * bRatio * innerAltRamp * Math.exp(-0.5 * dIn * dIn);

            double dOut = (lShell - 4.5) / 0.95;
            outerElectronUsvH = 65_000.0 * bRatio * Math.exp(-0.5 * dOut * dOut);
        }

        double totalDoseUsvH = gcrDoseUsvH + innerProtonUsvH + outerElectronUsvH;
        double trueCountsPerSec = totalDoseUsvH * 0.45;
        double geigerMeasuredCps = paralyzableGeigerCountRate(trueCountsPerSec, DEFAULT_GEIGER_DEAD_TIME_S);
        boolean saturated = isGeigerSaturated(trueCountsPerSec, DEFAULT_GEIGER_DEAD_TIME_S);

        String zoneName;
        if (innerProtonUsvH >= 1_000.0) {
            zoneName = "INNER_RADIATION_BELT";
        } else if (outerElectronUsvH >= 1_000.0) {
            zoneName = "OUTER_RADIATION_BELT";
        } else if (hasAtmo && altM < 100_000.0) {
            zoneName = "ATMOSPHERE";
        } else if (bRatio > 0.05 && Double.isFinite(lShell) && lShell < 10.0) {
            zoneName = "MAGNETOSPHERE_SAFE_SLOT";
        } else {
            zoneName = "INTERPLANETARY_GCR";
        }

        return new BeltSample(
                spec.bodyId(), altM, magneticLatitudeDeg, lShell,
                gravityMPerS2, escapeVelMPerS,
                innerProtonUsvH, outerElectronUsvH, gcrDoseUsvH, totalDoseUsvH,
                trueCountsPerSec, geigerMeasuredCps, saturated, zoneName);
    }

    public static double paralyzableGeigerCountRate(double trueCountsPerSec, double deadTimeSeconds) {
        double r = Math.max(0.0, trueCountsPerSec);
        double tau = Math.max(0.0, deadTimeSeconds);
        return r * Math.exp(-r * tau);
    }

    public static boolean isGeigerSaturated(double trueCountsPerSec, double deadTimeSeconds) {
        return deadTimeSeconds > 0.0 && trueCountsPerSec > (1.0 / deadTimeSeconds);
    }

    public record BeltSample(
            String bodyId,
            double altitudeMeters,
            double magneticLatitudeDeg,
            double lShell,
            double gravityMPerS2,
            double escapeVelocityMPerS,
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
