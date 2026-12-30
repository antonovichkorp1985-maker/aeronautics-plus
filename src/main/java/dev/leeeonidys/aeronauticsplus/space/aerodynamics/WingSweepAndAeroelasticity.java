package dev.leeeonidys.aeronauticsplus.space.aerodynamics;

import dev.leeeonidys.aeronauticsplus.space.core.Atmosphere;
import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;

/**
 * First-principles 3D wing sweep, spanwise stall progression, and aeroelastic divergence model.
 *
 * <p>Zero hardcoded aircraft tables: every aerodynamic and structural effect emerges directly
 * from sweep angle {@code Λ} (positive = swept back, negative = swept forward), aspect ratio,
 * airfoil thickness ratio, material Young's modulus {@code E}, melting point {@code T_m},
 * airspeed, and altitude (via ChemMod's aerothermal bridge when present).</p>
 */
public final class WingSweepAndAeroelasticity {
    private WingSweepAndAeroelasticity() {
    }

    /**
     * Evaluate swept-wing compressibility, spanwise stall / aileron roll authority, and
     * aeroelastic torsional twist / divergence dynamic pressure.
     *
     * @param sweepAngleDegrees           quarter-chord sweep Λ (> 0 swept back, < 0 swept forward, 0 straight)
     * @param spanMeters                  wing full span b (m)
     * @param meanChordMeters             mean aerodynamic chord c (m)
     * @param thicknessToChordRatio       airfoil t/c (e.g. 0.06–0.15)
     * @param angleOfAttackDegrees        current angle of attack α (deg)
     * @param airspeedMetersPerSec        true airspeed V (m/s)
     * @param altitudeMeters              geometric altitude h (m)
     * @param youngsModulusGpa            wing structure Young's modulus E (GPa, e.g. 70 Al, 115 Ti, 210 Ni/steel, 230 CFRP)
     * @param meltingPointKelvin          structural material melting/softening temperature T_m (K)
     * @param structuralSkinThicknessM    effective torsion-box skin thickness t_skin (m)
     */
    public static SweptWingResult evaluate(
            double sweepAngleDegrees,
            double spanMeters,
            double meanChordMeters,
            double thicknessToChordRatio,
            double angleOfAttackDegrees,
            double airspeedMetersPerSec,
            double altitudeMeters,
            double youngsModulusGpa,
            double meltingPointKelvin,
            double structuralSkinThicknessM) {
        double lambdaRad = Math.toRadians(Math.max(-65.0, Math.min(65.0, sweepAngleDegrees)));
        double cosL = Math.cos(lambdaRad);
        double sinL = Math.sin(lambdaRad);
        double b = Math.max(0.5, spanMeters);
        double c = Math.max(0.2, meanChordMeters);
        double tc = Math.max(0.02, Math.min(0.25, thicknessToChordRatio));
        double v = Math.max(0.0, airspeedMetersPerSec);
        double h = Math.max(0.0, altitudeMeters);

        // Ambient gas & aerothermal state (delegated to ChemMod when present)
        double rho = Atmosphere.earth().densityKgPerM3(h);
        double aSound = ChemModIntegration.speedOfSoundMPerS(h);
        double mach = v / Math.max(50.0, aSound);
        double qDyn = 0.5 * rho * v * v;

        // 1. Compressibility: effective normal Mach M_n = M * cos(Λ) delays critical Mach M_crit
        double normalMach = mach * cosL;
        double straightMCrit = Math.max(0.55, 0.87 - tc * 0.9);
        double criticalMach = straightMCrit / Math.max(0.35, cosL);

        // 2. Lift-curve slope (Helmbold / Prandtl-Glauert with sweep)
        double aspectRatio = b / c;
        double beta = Math.sqrt(Math.max(0.15, Math.abs(1.0 - normalMach * normalMach)));
        double clAlpha = (2.0 * Math.PI * aspectRatio * cosL)
                / (2.0 + Math.sqrt(aspectRatio * aspectRatio * beta * beta / (cosL * cosL) + 4.0));

        // 3. Spanwise crossflow & stall progression:
        //    - Swept-back (Λ > 0): outboard drift -> tips stall first -> ailerons lose authority early
        //    - Swept-forward (Λ < 0): inboard drift -> root stalls first -> tips/ailerons stay attached!
        double baseStallAlphaDeg = 14.0 + 3.0 * Math.abs(sinL);
        double alphaAbs = Math.abs(angleOfAttackDegrees);
        double aileronAuthority;
        boolean rootStallsFirst = sweepAngleDegrees < -5.0;
        if (sweepAngleDegrees < -5.0) {
            // Forward-swept: tip ailerons remain effective well past root stall onset
            double tipStallDeg = baseStallAlphaDeg + 9.0 * Math.abs(sinL);
            aileronAuthority = clamp01(1.0 - Math.max(0.0, alphaAbs - tipStallDeg * 0.85) / 10.0);
        } else if (sweepAngleDegrees > 5.0) {
            // Swept-back: tip stall degrades ailerons before full wing stall
            double tipStallDeg = Math.max(6.0, baseStallAlphaDeg - 5.0 * sinL);
            aileronAuthority = clamp01(1.0 - Math.max(0.0, alphaAbs - tipStallDeg * 0.75) / 6.0);
        } else {
            aileronAuthority = clamp01(1.0 - Math.max(0.0, alphaAbs - baseStallAlphaDeg * 0.9) / 7.0);
        }

        // 4. Aeroelastic torsional stiffness K_theta & divergence pressure q_div (with ChemMod thermal softening)
        ChemModIntegration.AerothermalFlightSnapshot thermal = ChemModIntegration.evaluateAerothermalFlight(
                v, h, b * 0.5, 1.5e-5, meltingPointKelvin, 100.0e6);
        double tRatio = clamp01(thermal.stagnationTemperatureKelvin() / Math.max(100.0, meltingPointKelvin));
        double thermalModulusFactor = Math.max(0.05, 1.0 - Math.pow(tRatio, 1.5));

        double ePa = Math.max(1.0e9, youngsModulusGpa * 1.0e9) * thermalModulusFactor;
        double shearModulusG = ePa / (2.0 * (1.0 + 0.33)); // isotropic G = E / (2*(1+nu))
        // Closed thin-walled airfoil torsion box (Bredt-Batho): J = 4 * A_enc^2 * t / perimeter
        double enclosedArea = 0.65 * c * (c * tc);
        double perimeter = 2.05 * c;
        double jTorsion = 4.0 * enclosedArea * enclosedArea * Math.max(0.001, structuralSkinThicknessM) / perimeter;
        double halfSpan = 0.5 * b;
        double kTheta = (shearModulusG * jTorsion) / halfSpan; // N·m / rad

        double wingAreaHalf = halfSpan * c;
        double elasticOffset = 0.18 * c;
        // Forward sweep couples upward bending into nose-up twist (positive feedback -> divergence!)
        double bendingTorsionCoupling = Math.max(0.0, -sinL);
        double divergenceQ;
        double aeroelasticTwistDeg;
        boolean diverges;
        if (bendingTorsionCoupling > 0.02) {
            double effectiveMomentArm = elasticOffset + 0.25 * halfSpan * bendingTorsionCoupling;
            divergenceQ = kTheta / Math.max(1.0e-6, effectiveMomentArm * wingAreaHalf * clAlpha);
            double qRatio = qDyn / Math.max(1.0, divergenceQ);
            diverges = qRatio >= 1.0;
            double amplification = diverges ? 10.0 : (1.0 / Math.max(0.05, 1.0 - qRatio));
            aeroelasticTwistDeg = angleOfAttackDegrees * (amplification - 1.0);
        } else {
            // Swept-back / straight wing: upward bending induces nose-down washout (no divergence)
            divergenceQ = Double.POSITIVE_INFINITY;
            diverges = false;
            double washoutFactor = (qDyn * elasticOffset * wingAreaHalf * clAlpha) / Math.max(1.0, kTheta);
            aeroelasticTwistDeg = -angleOfAttackDegrees * Math.min(0.45, washoutFactor * Math.max(0.15, sinL));
        }

        double effectiveAlphaRad = Math.toRadians(angleOfAttackDegrees + aeroelasticTwistDeg);
        double cl = clAlpha * effectiveAlphaRad * (alphaAbs > baseStallAlphaDeg
                ? Math.max(0.35, 1.0 - (alphaAbs - baseStallAlphaDeg) / 20.0)
                : 1.0);

        return new SweptWingResult(
                mach,
                normalMach,
                criticalMach,
                clAlpha,
                cl,
                aileronAuthority,
                rootStallsFirst,
                aeroelasticTwistDeg,
                divergenceQ,
                diverges,
                thermal.stagnationTemperatureKelvin(),
                thermal.suffersThermalSoftening());
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    public record SweptWingResult(
            double machNumber,
            double effectiveNormalMach,
            double criticalMach,
            double liftCurveSlopePerRad,
            double liftCoefficient,
            double aileronAuthority,
            boolean rootStallsFirst,
            double aeroelasticTwistDegrees,
            double divergenceDynamicPressurePa,
            boolean aeroelasticDivergenceOccurs,
            double stagnationTemperatureKelvin,
            boolean suffersThermalSoftening) {
    }
}
