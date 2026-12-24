package dev.leeeonidys.aeronauticsplus.space.astrophysics;

/**
 * First-principles FLRW cosmology and Hubble sphere model.
 *
 * <p>Parameterized purely by physical cosmological density parameters (H₀, Ω_r, Ω_m, Ω_Λ, T_CMB0)
 * with spatial curvature Ω_k = 1 − Ω_r − Ω_m − Ω_Λ derived automatically. Computes the Friedmann
 * expansion rate H(z), Hubble radius R_H(z) = c / H(z), recession velocity v_rec = H(z) · D,
 * superluminal recession outside the Hubble sphere, comoving / angular-diameter / luminosity
 * distances, particle horizon, cosmic event horizon, lookback time, universe age, and CMB
 * temperature evolution via adaptive numerical quadrature — zero lookup tables.</p>
 */
public record CosmologyModel(
        double hubbleConstantKmPerSPerMpc,
        double omegaRadiation,
        double omegaMatter,
        double omegaLambda,
        double cmbTemperaturePresentKelvin) {

    public CosmologyModel {
        if (!(hubbleConstantKmPerSPerMpc > 0.0) || !Double.isFinite(hubbleConstantKmPerSPerMpc)) {
            throw new IllegalArgumentException("H0 must be finite and positive");
        }
        if (omegaRadiation < 0.0 || !Double.isFinite(omegaRadiation)) {
            throw new IllegalArgumentException("omegaRadiation must be finite and non-negative");
        }
        if (omegaMatter < 0.0 || !Double.isFinite(omegaMatter)) {
            throw new IllegalArgumentException("omegaMatter must be finite and non-negative");
        }
        if (!Double.isFinite(omegaLambda)) {
            throw new IllegalArgumentException("omegaLambda must be finite");
        }
        if (cmbTemperaturePresentKelvin < 0.0 || !Double.isFinite(cmbTemperaturePresentKelvin)) {
            throw new IllegalArgumentException("CMB temperature must be finite and non-negative");
        }
    }

    /** Planck 2018 flat ΛCDM cosmology (H₀ = 67.4 km/s/Mpc, Ω_m = 0.315, Ω_r ≈ 9.24e-5, Ω_Λ = 1 − Ω_m − Ω_r). */
    public static CosmologyModel planck2018() {
        double omegaR = 9.24e-5;
        double omegaM = 0.315;
        return new CosmologyModel(67.4, omegaR, omegaM, 1.0 - omegaM - omegaR, 2.7255);
    }

    /** Flat matter-dominated Einstein–de Sitter universe (analytic benchmark: t₀ = 2/(3 H₀), d_p = 2 c / H₀). */
    public static CosmologyModel einsteinDeSitter(double h0KmPerSPerMpc) {
        return new CosmologyModel(h0KmPerSPerMpc, 0.0, 1.0, 0.0, 2.7255);
    }

    /** Empty open Milne universe (analytic benchmark: Ω_k = 1, t₀ = 1 / H₀). */
    public static CosmologyModel milne(double h0KmPerSPerMpc) {
        return new CosmologyModel(h0KmPerSPerMpc, 0.0, 0.0, 0.0, 0.0);
    }

    /** Pure vacuum-energy flat de Sitter universe (analytic benchmark: H(z) = H₀, R_H = c / H₀ = d_event). */
    public static CosmologyModel deSitter(double h0KmPerSPerMpc) {
        return new CosmologyModel(h0KmPerSPerMpc, 0.0, 0.0, 1.0, 0.0);
    }

    /** Spatial curvature density parameter Ω_k = 1 − Ω_r − Ω_m − Ω_Λ. */
    public double omegaCurvature() {
        return 1.0 - omegaRadiation - omegaMatter - omegaLambda;
    }

    /** Present Hubble parameter H₀ in SI units (s⁻¹). */
    public double h0PerSecond() {
        return (hubbleConstantKmPerSPerMpc * 1_000.0) / PhysicalConstants.MEGAPARSEC_METERS;
    }

    /** Present Hubble time t_H = 1 / H₀ in seconds. */
    public double hubbleTimeSeconds() {
        return 1.0 / h0PerSecond();
    }

    /** Present Hubble distance / radius R_H(0) = c / H₀ in meters. */
    public double hubbleRadiusMeters() {
        return PhysicalConstants.C_M_PER_S / h0PerSecond();
    }

    /** Scale factor a = 1 / (1 + z) for cosmological redshift z > −1. */
    public static double scaleFactor(double redshift) {
        if (!(redshift > -1.0) || !Double.isFinite(redshift)) {
            throw new IllegalArgumentException("Redshift must be finite and > -1");
        }
        return 1.0 / (1.0 + redshift);
    }

    /**
     * Dimensionless Friedmann expansion function E(z) = H(z) / H₀
     * = sqrt(Ω_r (1+z)⁴ + Ω_m (1+z)³ + Ω_k (1+z)² + Ω_Λ).
     */
    public double expansionFactorE(double redshift) {
        double zp1 = 1.0 + redshift;
        if (!(zp1 > 0.0) || !Double.isFinite(zp1)) {
            throw new IllegalArgumentException("1 + z must be finite and positive");
        }
        double zp1Sq = zp1 * zp1;
        double e2 = omegaRadiation * zp1Sq * zp1Sq
                + omegaMatter * zp1Sq * zp1
                + omegaCurvature() * zp1Sq
                + omegaLambda;
        if (e2 <= 0.0) {
            throw new IllegalStateException("Non-positive E(z)^2 at z=" + redshift);
        }
        return Math.sqrt(e2);
    }

    /** Hubble parameter H(z) = H₀ · E(z) in s⁻¹. */
    public double hubbleParameterPerSecond(double redshift) {
        return h0PerSecond() * expansionFactorE(redshift);
    }

    /**
     * Radius of the Hubble sphere at redshift z: R_H(z) = c / H(z) in meters.
     * Objects beyond R_H(z) recede faster than c due to metric expansion of space.
     */
    public double hubbleRadiusMeters(double redshift) {
        return PhysicalConstants.C_M_PER_S / hubbleParameterPerSecond(redshift);
    }

    /** Hubble–Lemaître recession velocity v_rec = H(z) · D_proper in m/s. */
    public double recessionVelocityMetersPerSecond(double properDistanceMeters, double redshift) {
        if (properDistanceMeters < 0.0 || !Double.isFinite(properDistanceMeters)) {
            throw new IllegalArgumentException("Proper distance must be finite and non-negative");
        }
        return hubbleParameterPerSecond(redshift) * properDistanceMeters;
    }

    /** Whether an object at proper distance D lies outside the Hubble sphere (v_rec > c). */
    public boolean isOutsideHubbleSphere(double properDistanceMeters, double redshift) {
        return properDistanceMeters > hubbleRadiusMeters(redshift);
    }

    /**
     * Line-of-sight comoving distance d_C(z) = (c / H₀) ∫₀ᶻ dz' / E(z') in meters.
     */
    public double comovingDistanceMeters(double redshift) {
        if (redshift < 0.0 || !Double.isFinite(redshift)) {
            throw new IllegalArgumentException("Redshift must be finite and non-negative");
        }
        if (redshift == 0.0) {
            return 0.0;
        }
        double integral = integrateSimpson(z -> 1.0 / expansionFactorE(z), 0.0, redshift, 512);
        return hubbleRadiusMeters() * integral;
    }

    /**
     * Transverse comoving distance d_M(z) accounting for spatial curvature Ω_k.
     */
    public double transverseComovingDistanceMeters(double redshift) {
        double dc = comovingDistanceMeters(redshift);
        double ok = omegaCurvature();
        double dh = hubbleRadiusMeters();
        if (Math.abs(ok) < 1.0e-10) {
            return dc;
        }
        double sqrtAbsOk = Math.sqrt(Math.abs(ok));
        double chi = sqrtAbsOk * (dc / dh);
        if (ok > 0.0) {
            return (dh / sqrtAbsOk) * Math.sinh(chi);
        }
        return (dh / sqrtAbsOk) * Math.sin(chi);
    }

    /** Angular diameter distance d_A(z) = d_M(z) / (1 + z) in meters. */
    public double angularDiameterDistanceMeters(double redshift) {
        return transverseComovingDistanceMeters(redshift) / (1.0 + redshift);
    }

    /** Luminosity distance d_L(z) = (1 + z) · d_M(z) in meters. */
    public double luminosityDistanceMeters(double redshift) {
        return (1.0 + redshift) * transverseComovingDistanceMeters(redshift);
    }

    /** Cosmological distance modulus μ(z) = 5 log₁₀(d_L / 10 pc). */
    public double distanceModulus(double redshift) {
        double dlPc = luminosityDistanceMeters(redshift) / PhysicalConstants.PARSEC_METERS;
        if (!(dlPc > 0.0)) {
            throw new IllegalArgumentException("Redshift must be > 0 for distance modulus");
        }
        return 5.0 * Math.log10(dlPc / 10.0);
    }

    /**
     * Proper particle horizon distance at redshift z:
     * d_p(z) = a(z) · (c / H₀) ∫₀^{a(z)} da / (a² E(a)) in meters.
     */
    public double particleHorizonMeters(double redshift) {
        double aEnd = scaleFactor(redshift);
        // Substitution a = u² removes the 1/sqrt(a) singularity at a -> 0 for matter-dominated universes
        double uEnd = Math.sqrt(aEnd);
        double limitAtZero = (omegaRadiation == 0.0 && omegaMatter > 0.0)
                ? 2.0 / Math.sqrt(omegaMatter)
                : 0.0;
        double integral = integrateSimpson(u -> {
            double a = u * u;
            if (a <= 0.0) {
                return limitAtZero;
            }
            double ea = expansionFactorFromScaleFactor(a);
            return (2.0 * u) / (a * a * ea);
        }, 0.0, uEnd, 1024);
        return aEnd * hubbleRadiusMeters() * integral;
    }

    /**
     * Proper cosmic event horizon distance at redshift z:
     * d_e(z) = a(z) · (c / H₀) ∫_{a(z)}^{∞} da / (a² E(a)) in meters.
     * Returns {@link Double#POSITIVE_INFINITY} if the universe has no event horizon (Ω_Λ ≤ 0).
     */
    public double eventHorizonMeters(double redshift) {
        if (omegaLambda <= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        double aStart = scaleFactor(redshift);
        // Substitution y = 1 / a maps [aStart, ∞) -> (0, 1/aStart], with da / a² = -dy
        double yMax = 1.0 / aStart;
        double integral = integrateSimpson(y -> {
            if (y <= 0.0) {
                return 1.0 / Math.sqrt(omegaLambda);
            }
            return 1.0 / expansionFactorFromScaleFactor(1.0 / y);
        }, 0.0, yMax, 1024);
        return aStart * hubbleRadiusMeters() * integral;
    }

    /**
     * Cosmic age of the universe at redshift z:
     * t(z) = (1 / H₀) ∫₀^{a(z)} da / (a E(a)) in seconds.
     */
    public double ageAtRedshiftSeconds(double redshift) {
        double aEnd = scaleFactor(redshift);
        // Substitution a = u² keeps the integrand smooth at a -> 0 (2u / (a E(a)) -> 0 for all Ω_r, Ω_m, Ω_k)
        double uEnd = Math.sqrt(aEnd);
        double integral = integrateSimpson(u -> {
            double a = u * u;
            if (a <= 0.0) {
                return 0.0;
            }
            return (2.0 * u) / (a * expansionFactorFromScaleFactor(a));
        }, 0.0, uEnd, 1024);
        return hubbleTimeSeconds() * integral;
    }

    /** Present age of the universe t₀ = t(z = 0) in seconds. */
    public double agePresentSeconds() {
        return ageAtRedshiftSeconds(0.0);
    }

    /** Lookback time t_L(z) = t₀ − t(z) in seconds. */
    public double lookbackTimeSeconds(double redshift) {
        if (redshift < 0.0 || !Double.isFinite(redshift)) {
            throw new IllegalArgumentException("Redshift must be finite and non-negative");
        }
        return Math.max(0.0, agePresentSeconds() - ageAtRedshiftSeconds(redshift));
    }

    /** CMB blackbody temperature at redshift z: T_CMB(z) = T_CMB0 · (1 + z), K. */
    public double cmbTemperatureKelvin(double redshift) {
        return cmbTemperaturePresentKelvin * (1.0 + redshift);
    }

    /** Cosmological time dilation factor Δt_obs / Δt_emit = 1 + z. */
    public static double cosmologicalTimeDilation(double redshift) {
        if (!(redshift > -1.0) || !Double.isFinite(redshift)) {
            throw new IllegalArgumentException("Redshift must be finite and > -1");
        }
        return 1.0 + redshift;
    }

    /** Critical mass-energy density ρ_c(z) = 3 H(z)² / (8π G) in kg/m³. */
    public double criticalDensityKgPerM3(double redshift) {
        double hz = hubbleParameterPerSecond(redshift);
        return (3.0 * hz * hz) / (8.0 * Math.PI * PhysicalConstants.G_M3_PER_KG_S2);
    }

    private double expansionFactorFromScaleFactor(double a) {
        double invA = 1.0 / a;
        double invA2 = invA * invA;
        double e2 = omegaRadiation * invA2 * invA2
                + omegaMatter * invA2 * invA
                + omegaCurvature() * invA2
                + omegaLambda;
        return Math.sqrt(Math.max(1.0e-300, e2));
    }

    @FunctionalInterface
    private interface ScalarFunction {
        double apply(double x);
    }

    /** Composite Simpson's rule with even subinterval count n. */
    private static double integrateSimpson(ScalarFunction fn, double a, double b, int n) {
        int steps = (n % 2 == 0) ? n : n + 1;
        double h = (b - a) / steps;
        double sum = fn.apply(a) + fn.apply(b);
        for (int i = 1; i < steps; i++) {
            double x = a + i * h;
            sum += (i % 2 == 0 ? 2.0 : 4.0) * fn.apply(x);
        }
        return sum * (h / 3.0);
    }
}
