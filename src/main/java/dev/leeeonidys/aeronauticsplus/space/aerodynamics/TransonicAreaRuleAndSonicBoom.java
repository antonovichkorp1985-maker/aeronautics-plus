package dev.leeeonidys.aeronauticsplus.space.aerodynamics;

import dev.leeeonidys.aeronauticsplus.space.core.Atmosphere;
import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;

/**
 * First-principles Whitcomb Area Rule (Sears–Haack wave drag) and Whitham F-function sonic boom
 * ground overpressure calculator from any craft's longitudinal cross-sectional area distribution
 * {@code A(x)}.
 *
 * <p>Zero hardcoded aircraft shapes: smoothly waist-pinched or elongated-nose geometries
 * naturally achieve lower transonic wave drag and lower ground sonic boom overpressure than
 * abrupt blunt profiles.</p>
 */
public final class TransonicAreaRuleAndSonicBoom {
    private TransonicAreaRuleAndSonicBoom() {
    }

    /**
     * Compute Sears–Haack / Whitcomb transonic-supersonic wave drag area {@code D_wave / q} (m²)
     * and ground sonic boom peak overpressure {@code Δp} (Pa) from a discretized longitudinal
     * cross-sectional area profile {@code areaProfileM2} sampled uniformly along {@code lengthMeters}.
     *
     * @param areaProfileM2   cross-sectional areas A(x_i) in m² from nose (i=0) to tail (i=N-1), length >= 5
     * @param lengthMeters    total craft length L (m)
     * @param airspeedMPerS   true airspeed V (m/s)
     * @param altitudeMeters  flight altitude h (m) above ground
     * @param referenceAreaM2 reference wing/frontal area S_ref (m²) for C_D,wave
     */
    public static AreaRuleResult evaluate(
            double[] areaProfileM2,
            double lengthMeters,
            double airspeedMPerS,
            double altitudeMeters,
            double referenceAreaM2) {
        if (areaProfileM2 == null || areaProfileM2.length < 5) {
            throw new IllegalArgumentException("areaProfileM2 must contain at least 5 stations");
        }
        double length = Math.max(1.0, lengthMeters);
        double sRef = Math.max(0.1, referenceAreaM2);
        double h = Math.max(0.0, altitudeMeters);
        double v = Math.max(0.0, airspeedMPerS);

        double rho = Atmosphere.earth().densityKgPerM3(h);
        double pAlt = Atmosphere.earth().pressurePascals(h);
        double pGround = Atmosphere.earth().pressurePascals(0.0);
        double aSound = ChemModIntegration.speedOfSoundMPerS(h);
        double mach = v / Math.max(50.0, aSound);
        double qDyn = 0.5 * rho * v * v;

        int n = areaProfileM2.length;
        double dx = length / (n - 1);

        // Second derivative A''(x) via central finite differences (smoothness metric of Whitcomb Area Rule)
        double[] a2 = new double[n];
        double maxArea = 0.0;
        double roughnessIntegral = 0.0;
        for (int i = 0; i < n; i++) {
            double ai = Math.max(0.0, areaProfileM2[i]);
            if (ai > maxArea) {
                maxArea = ai;
            }
            if (i > 0 && i < n - 1) {
                double d2 = (Math.max(0.0, areaProfileM2[i + 1]) - 2.0 * ai + Math.max(0.0, areaProfileM2[i - 1])) / (dx * dx);
                a2[i] = d2;
                roughnessIntegral += d2 * d2 * dx;
            }
        }

        // Exact Sears-Haack theoretical minimum wave-drag area for given maxArea & length:
        // (D/q)_SH = (9 * pi / 2) * (A_max / L)^2
        double searsHaackMinDragArea = (4.5 * Math.PI) * (maxArea / length) * (maxArea / length);

        // Discrete von Karman / Whitcomb double integral:
        // D_wave / q = -(1 / (2*pi)) * sum_i sum_j A''(x_i) * A''(x_j) * ln(|x_i - x_j| + eps) * dx^2
        double doubleSum = 0.0;
        double eps = 0.25 * dx;
        for (int i = 1; i < n - 1; i++) {
            double xi = i * dx;
            for (int j = 1; j < n - 1; j++) {
                double xj = j * dx;
                double dist = Math.abs(xi - xj) + eps;
                doubleSum += a2[i] * a2[j] * Math.log(dist) * dx * dx;
            }
        }
        double rawAreaRuleDragArea = Math.max(searsHaackMinDragArea, -doubleSum / (2.0 * Math.PI));

        // Transonic/supersonic Mach envelope: zero wave drag below M_dd (~0.82), peaks near M=1.05, decays ~1/sqrt(M^2-1)
        double machFactor;
        if (mach < 0.82) {
            machFactor = 0.0;
        } else if (mach <= 1.08) {
            double t = (mach - 0.82) / 0.26;
            machFactor = t * t * (3.0 - 2.0 * t);
        } else {
            machFactor = Math.min(1.0, 1.0 / Math.pow(mach * mach - 1.0, 0.25));
        }

        double waveDragAreaM2 = rawAreaRuleDragArea * machFactor;
        double waveDragCoeff = waveDragAreaM2 / sRef;
        double waveDragForceN = qDyn * waveDragAreaM2;

        // Whitham ground sonic boom peak overpressure Δp (Pa) for M > 1.02:
        // Scales with sqrt(p_alt * p_ground) * (M^2 - 1)^(1/8) * K_shape / (h^(3/4) * L^(1/4))
        double sonicBoomOverpressurePa = 0.0;
        double perceivedBoomDecibels = 0.0;
        if (mach > 1.02 && h > 50.0) {
            double pGeom = Math.sqrt(pAlt * pGround);
            double betaTerm = Math.pow(mach * mach - 1.0, 0.125);
            // Smooth shaping factor K_shape: increases with A'' roughness (abrupt N-wave vs X-59 slender profile)
            double idealRoughness = Math.max(1.0e-6, (maxArea * maxArea) / Math.pow(length, 3.0));
            double shapeRatio = Math.max(0.25, Math.min(6.0, Math.sqrt(roughnessIntegral / idealRoughness) * 0.18));
            double diameterEquiv = 2.0 * Math.sqrt(maxArea / Math.PI);
            sonicBoomOverpressurePa = 0.53 * pGeom * betaTerm * shapeRatio
                    * (diameterEquiv / Math.pow(length, 0.25)) / Math.pow(h, 0.75);
            // Reference acoustic pressure 20 uPa
            perceivedBoomDecibels = 20.0 * Math.log10(Math.max(1.0e-5, sonicBoomOverpressurePa) / 2.0e-5);
        }

        return new AreaRuleResult(
                mach,
                searsHaackMinDragArea,
                waveDragAreaM2,
                waveDragCoeff,
                waveDragForceN,
                sonicBoomOverpressurePa,
                perceivedBoomDecibels);
    }

    public record AreaRuleResult(
            double machNumber,
            double searsHaackMinimumDragAreaM2,
            double waveDragAreaM2,
            double waveDragCoefficient,
            double waveDragForceNewtons,
            double sonicBoomOverpressurePa,
            double sonicBoomPeakDb) {
    }
}
