package dev.leeeonidys.aeronauticsplus.space.astrophysics;

/**
 * Exact SI / CODATA 2018-2022 & IAU fundamental physical and astronomical constants.
 *
 * <p>All astrophysical and cosmological calculations in Aeronautics Plus derive their results
 * from these constants and object physical properties — never from hardcoded lookup tables.</p>
 */
public final class PhysicalConstants {
    /** Speed of light in vacuum, m/s (exact SI definition). */
    public static final double C_M_PER_S = 299_792_458.0;
    /** Speed of light squared, m²/s². */
    public static final double C2 = C_M_PER_S * C_M_PER_S;
    /** Newtonian constant of gravitation, m³/(kg·s²) (CODATA 2018). */
    public static final double G_M3_PER_KG_S2 = 6.67430e-11;
    /** Planck constant, J·s (exact SI definition). */
    public static final double H_J_S = 6.62607015e-34;
    /** Reduced Planck constant ħ = h / (2π), J·s. */
    public static final double HBAR_J_S = H_J_S / (2.0 * Math.PI);
    /** Boltzmann constant, J/K (exact SI definition). */
    public static final double K_B_J_PER_K = 1.380649e-23;
    /** Stefan–Boltzmann constant σ, W/(m²·K⁴). */
    public static final double STEFAN_BOLTZMANN_W_PER_M2_K4 = 5.670374419e-8;
    /** Wien's displacement constant b, m·K. */
    public static final double WIEN_B_M_K = 2.897771955e-3;
    /** Standard gravity g₀, m/s². */
    public static final double G0_M_PER_S2 = 9.80665;

    /** Astronomical unit, m (IAU 2012 exact definition). */
    public static final double AU_METERS = 149_597_870_700.0;
    /** Julian year, s (365.25 days). */
    public static final double JULIAN_YEAR_SECONDS = 31_557_600.0;
    /** Light-year, m (c · Julian year). */
    public static final double LIGHT_YEAR_METERS = C_M_PER_S * JULIAN_YEAR_SECONDS;
    /** Parsec, m (648000 / π AU). */
    public static final double PARSEC_METERS = AU_METERS * (648_000.0 / Math.PI);
    /** Megaparsec, m. */
    public static final double MEGAPARSEC_METERS = PARSEC_METERS * 1.0e6;
    /** Gigayear, s. */
    public static final double GIGAYEAR_SECONDS = JULIAN_YEAR_SECONDS * 1.0e9;

    /** Nominal solar mass, kg (GM_sun / G). */
    public static final double SOLAR_MASS_KG = 1.98847e30;
    /** Nominal solar radius, m (IAU 2015). */
    public static final double SOLAR_RADIUS_METERS = 6.957e8;
    /** Nominal solar luminosity, W (IAU 2015). */
    public static final double SOLAR_LUMINOSITY_WATTS = 3.828e26;

    private PhysicalConstants() {
    }
}
