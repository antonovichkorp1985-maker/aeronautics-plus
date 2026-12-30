package dev.leeeonidys.aeronauticsplus.space.aerodynamics;

/**
 * First-principles longitudinal static margin, player-configurable closed-loop flight control
 * laws (alpha / G-load protection), and kinetic-energy arrestor deceleration mechanics.
 *
 * <p>Pure physics & control math — no magic blocks or hardcoded aircraft profiles.</p>
 */
public final class FlightControlAndArrestorDynamics {
    private static final double G0 = 9.80665;

    private FlightControlAndArrestorDynamics() {
    }

    /**
     * Longitudinal static margin {@code SM = (x_NP - x_CG) / MAC}.
     * Positive {@code SM > 0}: statically stable; negative {@code SM < 0}: statically unstable
     * (faster pitch onset, requires active closed-loop feedback stabilization).
     */
    public static double staticMargin(double neutralPointMeters, double centerOfGravityMeters, double meanChordMeters) {
        return (neutralPointMeters - centerOfGravityMeters) / Math.max(0.05, meanChordMeters);
    }

    /**
     * Evaluate one step of a configurable closed-loop pitch control law with angle-of-attack (α)
     * and normal load-factor (G) envelope protection.
     *
     * @param commandedPitchRateRadPerS pilot/autopilot requested pitch rate (rad/s)
     * @param currentPitchRateRadPerS   measured pitch rate q (rad/s)
     * @param currentAlphaDeg           measured angle of attack α (deg)
     * @param currentLoadFactorG        measured normal load factor n_z (g)
     * @param staticMarginValue         current craft static margin (negative = unstable)
     * @param kp                        proportional rate gain
     * @param kdAlpha                   AoA stabilization / damping gain
     * @param maxAlphaDeg               configured α-limiter ceiling (deg)
     * @param maxLoadFactorG            configured G-limiter ceiling (g)
     * @return clamped elevator / control-surface deflection command in {@code [-1, +1]}
     */
    public static ControlLawOutput evaluatePitchControlLaw(
            double commandedPitchRateRadPerS,
            double currentPitchRateRadPerS,
            double currentAlphaDeg,
            double currentLoadFactorG,
            double staticMarginValue,
            double kp,
            double kdAlpha,
            double maxAlphaDeg,
            double maxLoadFactorG) {
        double error = commandedPitchRateRadPerS - currentPitchRateRadPerS;
        // Statically unstable airframes (SM < 0) experience diverging pitch moment proportional to -SM * alpha
        double instabilityComp = staticMarginValue < 0.0
                ? staticMarginValue * Math.toRadians(currentAlphaDeg) * Math.max(0.5, kdAlpha)
                : 0.0;
        double cmd = kp * error + instabilityComp;

        boolean alphaLimited = false;
        boolean loadLimited = false;

        if (currentAlphaDeg >= maxAlphaDeg && cmd > 0.0) {
            double overshoot = (currentAlphaDeg - maxAlphaDeg) / Math.max(1.0, maxAlphaDeg * 0.25);
            cmd = -Math.min(1.0, 0.25 + overshoot);
            alphaLimited = true;
        }
        if (currentLoadFactorG >= maxLoadFactorG && cmd > 0.0) {
            double overshoot = (currentLoadFactorG - maxLoadFactorG) / Math.max(0.5, maxLoadFactorG * 0.2);
            cmd = Math.min(cmd, -Math.min(1.0, 0.2 + overshoot));
            loadLimited = true;
        }

        double clamped = Math.max(-1.0, Math.min(1.0, cmd));
        return new ControlLawOutput(clamped, staticMarginValue < 0.0, alphaLimited, loadLimited);
    }

    /**
     * Evaluate kinetic-energy arrestor cable / short-field deceleration mechanics:
     * {@code E_k = 0.5 * m * v²}, average decelerating force {@code F = E_k / s}, peak tension
     * for a V-geometry cable at half-angle {@code θ}, and material break check against {@code σ_UTS}.
     *
     * @param craftMassKg           landing craft mass m (kg)
     * @param touchdownSpeedMPerS   touchdown horizontal speed v (m/s)
     * @param runoutDistanceMeters  stopping distance s (m)
     * @param cableCrossSectionM2   arresting cable cross-sectional area A_cable (m²)
     * @param cableUtsPa            cable material ultimate tensile strength σ_UTS (Pa)
     */
    public static ArrestorLandingResult evaluateArrestorDeceleration(
            double craftMassKg,
            double touchdownSpeedMPerS,
            double runoutDistanceMeters,
            double cableCrossSectionM2,
            double cableUtsPa) {
        double m = Math.max(1.0, craftMassKg);
        double v = Math.max(0.0, touchdownSpeedMPerS);
        double s = Math.max(1.0, runoutDistanceMeters);
        double area = Math.max(1.0e-6, cableCrossSectionM2);
        double uts = Math.max(1.0e5, cableUtsPa);

        double kineticEnergyJ = 0.5 * m * v * v;
        double meanDecelForceN = kineticEnergyJ / s;
        double meanDecelG = (meanDecelForceN / m) / G0;
        // Peak hydraulic-damped load ~1.35x mean; each side of V-cable carries F / (2 * sin(theta)) (~0.75 * F_peak)
        double peakForceN = meanDecelForceN * 1.35;
        double peakCableTensionN = peakForceN * 0.75;
        double peakCableStressPa = peakCableTensionN / area;
        boolean cableSnaps = peakCableStressPa >= uts;

        return new ArrestorLandingResult(
                kineticEnergyJ,
                meanDecelForceN,
                meanDecelG,
                peakCableTensionN,
                peakCableStressPa,
                cableSnaps);
    }

    public record ControlLawOutput(
            double surfaceDeflection,
            boolean staticallyUnstableAirframe,
            boolean alphaLimiterActive,
            boolean loadFactorLimiterActive) {
    }

    public record ArrestorLandingResult(
            double kineticEnergyJoules,
            double meanDecelerationForceNewtons,
            double meanDecelerationG,
            double peakCableTensionNewtons,
            double peakCableStressPa,
            boolean cableSnaps) {
    }
}
