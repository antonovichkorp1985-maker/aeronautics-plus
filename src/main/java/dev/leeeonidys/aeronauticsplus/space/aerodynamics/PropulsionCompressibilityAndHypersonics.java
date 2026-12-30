package dev.leeeonidys.aeronauticsplus.space.aerodynamics;

import dev.leeeonidys.aeronauticsplus.space.core.Atmosphere;
import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;

/**
 * First-principles propeller compressibility wave crisis, hypersonic wedge-fin directional
 * stability, and dynamic-pressure aerodynamic-to-RCS authority blending.
 *
 * <p>Uses ambient density and speed of sound from {@link ChemModIntegration} / ISA with zero
 * hardcoded vehicle tables.</p>
 */
public final class PropulsionCompressibilityAndHypersonics {
    private PropulsionCompressibilityAndHypersonics() {
    }

    /**
     * Evaluate helical blade-tip Mach number {@code M_tip = sqrt(V^2 + (ω R)^2) / a(h)} and
     * propulsive efficiency collapse when the blade tips enter transonic/supersonic wave drag.
     *
     * @param airspeedMPerS        forward flight speed V (m/s)
     * @param bladeRadiusMeters    propeller / rotor tip radius R (m)
     * @param rpm                  rotational speed (RPM)
     * @param altitudeMeters       geometric altitude h (m)
     * @param baselineEfficiency   low-speed subsonic propulsive efficiency (e.g. 0.82–0.88)
     */
    public static PropellerCompressibilityResult evaluatePropellerTipCompressibility(
            double airspeedMPerS,
            double bladeRadiusMeters,
            double rpm,
            double altitudeMeters,
            double baselineEfficiency) {
        double v = Math.max(0.0, airspeedMPerS);
        double r = Math.max(0.1, bladeRadiusMeters);
        double omega = Math.max(0.0, rpm) * (2.0 * Math.PI / 60.0);
        double tangentialTipSpeed = omega * r;
        double helicalTipSpeed = Math.hypot(v, tangentialTipSpeed);
        double aSound = ChemModIntegration.speedOfSoundMPerS(altitudeMeters);
        double tipMach = helicalTipSpeed / Math.max(50.0, aSound);
        double flightMach = v / Math.max(50.0, aSound);

        // Blade tip drag divergence starts around M_tip = 0.80 and collapses efficiency rapidly past M_tip = 0.95
        double baseEta = Math.max(0.1, Math.min(0.95, baselineEfficiency));
        double wavePenalty;
        if (tipMach <= 0.80) {
            wavePenalty = 0.0;
        } else {
            double excess = tipMach - 0.80;
            wavePenalty = Math.min(0.92, 4.2 * excess * excess);
        }
        double effectiveEta = Math.max(0.05, baseEta * (1.0 - wavePenalty));
        boolean inWaveCrisis = tipMach >= 0.85;

        return new PropellerCompressibilityResult(
                flightMach,
                helicalTipSpeed,
                tipMach,
                effectiveEta,
                inWaveCrisis);
    }

    /**
     * Evaluate supersonic/hypersonic vertical stabilizer yaw restoring derivative {@code C_nβ}
     * comparing a thin flat fin (linearized Ackeret decay {@code ∝ 1/√(M²-1)}) against a
     * wedge-section fin (Newtonian compression {@code C_p ≈ 2 sin²(θ_wedge + β)} sustaining
     * directional stability at Mach 5–7 like the X-15).
     *
     * @param machNumber             flight Mach number M
     * @param wedgeHalfAngleDegrees  stabilizer wedge half-angle θ (deg, 0 for thin flat fin, ~5–10° for hypersonic wedge)
     * @param finAreaRatio           tail volume ratio (S_v * l_v) / (S_ref * b)
     */
    public static double verticalStabilizerYawStabilityCnBeta(
            double machNumber,
            double wedgeHalfAngleDegrees,
            double finAreaRatio) {
        double m = Math.max(0.0, machNumber);
        double volRatio = Math.max(0.0, finAreaRatio);
        double thetaRad = Math.toRadians(Math.max(0.0, Math.min(25.0, wedgeHalfAngleDegrees)));

        double liftSlope;
        if (m < 0.85) {
            liftSlope = (2.0 * Math.PI) / Math.sqrt(Math.max(0.15, 1.0 - m * m));
        } else if (m <= 1.25) {
            liftSlope = 4.5;
        } else {
            // Linearized supersonic thin-fin slope decays as 4 / sqrt(M^2 - 1)
            double thinSlope = 4.0 / Math.sqrt(m * m - 1.0);
            // Newtonian hypersonic wedge compression adds restoring slope proportional to sin(2*theta) * (1 - 1/M^2)
            double newtonianWedge = 2.0 * Math.sin(2.0 * thetaRad) * (1.0 - 1.0 / (m * m));
            liftSlope = thinSlope + newtonianWedge;
        }
        return volRatio * liftSlope;
    }

    /**
     * Evaluate aerodynamic control authority vs reaction-control thruster (RCS) blending as
     * dynamic pressure {@code q = 0.5 * ρ(h) * V²} drops toward zero in the upper atmosphere.
     *
     * @param airspeedMPerS             true airspeed V (m/s)
     * @param altitudeMeters            geometric altitude h (m)
     * @param fullAeroDynamicPressurePa reference dynamic pressure q_ref where aero surfaces reach 100% authority (Pa)
     */
    public static ControlAuthorityBlend evaluateAeroToRcsBlend(
            double airspeedMPerS,
            double altitudeMeters,
            double fullAeroDynamicPressurePa) {
        double h = Math.max(0.0, altitudeMeters);
        double v = Math.max(0.0, airspeedMPerS);
        double rho = Atmosphere.earth().densityKgPerM3(h);
        double qDyn = 0.5 * rho * v * v;
        double qRef = Math.max(10.0, fullAeroDynamicPressurePa);

        double aeroAuthority = Math.max(0.0, Math.min(1.0, qDyn / qRef));
        double rcsBlend = 1.0 - aeroAuthority;
        return new ControlAuthorityBlend(qDyn, aeroAuthority, rcsBlend);
    }

    public record PropellerCompressibilityResult(
            double flightMach,
            double helicalTipSpeedMPerS,
            double tipMach,
            double effectivePropulsiveEfficiency,
            boolean inTipWaveCrisis) {
    }

    public record ControlAuthorityBlend(
            double dynamicPressurePa,
            double aerodynamicAuthority,
            double rcsAuthority) {
    }
}
