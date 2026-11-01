package dev.leeeonidys.aeronauticsplus.space.core;

/** Small, deterministic propulsion equations used before engine/stage integration. */
public final class PropulsionMath {
    public static final double STANDARD_GRAVITY = 9.80665;
    public static final double SEA_LEVEL_PRESSURE_PASCALS = 101_325.0;

    private PropulsionMath() {
    }

    /**
     * Linear Isp(p) between sea level and vacuum. Mass flow is set by the throat,
     * so thrust scales with the same ratio.
     */
    public static double ispAtPressure(
            double vacuumIspSeconds, double seaLevelIspSeconds, double ambientPascals) {
        if (!(vacuumIspSeconds > 0.0) || !Double.isFinite(vacuumIspSeconds)
                || !(seaLevelIspSeconds > 0.0) || !Double.isFinite(seaLevelIspSeconds)) {
            throw new IllegalArgumentException("Isp values must be finite and positive");
        }
        if (seaLevelIspSeconds > vacuumIspSeconds + 1.0e-12) {
            throw new IllegalArgumentException("Sea-level Isp cannot exceed vacuum Isp");
        }
        if (!Double.isFinite(ambientPascals) || ambientPascals < 0.0) {
            throw new IllegalArgumentException("Ambient pressure must be finite and non-negative");
        }
        double fraction = ambientPascals / SEA_LEVEL_PRESSURE_PASCALS;
        if (fraction <= 0.0) {
            return vacuumIspSeconds;
        }
        if (fraction >= 1.0) {
            return seaLevelIspSeconds;
        }
        return vacuumIspSeconds + (seaLevelIspSeconds - vacuumIspSeconds) * fraction;
    }

    /**
     * Altitude-dependent Isp from vacuum Isp using pressure ratio and choked flow.
     * Formula: Isp(p) = Isp_vac * (1 - (Pe/Pa - 1) * gamma / (gamma + 1) * (Pc/Pa)^((gamma-1)/gamma))
     * Simplified: returns Isp_vac when ambient -> 0, and sea-level Isp when ambient = 1 atm.
     * The pressure ratio Pe/Pa determines underexpansion (Pe > Pa) or overexpansion (Pe < Pa).
     *
     * @param ispVac      vacuum specific impulse (s)
     * @param pePascal   engine exit pressure (Pa)
     * @param ambientPascal ambient pressure (Pa)
     * @param gamma        ratio of specific heats Cp/Cv (default 1.22 for kerolox)
     * @return Isp at the given ambient pressure (higher at altitude, lower at sea level)
     */
    public static double ispAtAltitude(
            double ispVac, double pePascal, double ambientPascal, double gamma) {
        if (!(ispVac > 0.0) || !Double.isFinite(ispVac)) {
            throw new IllegalArgumentException("Vacuum Isp must be finite and positive");
        }
        if (!Double.isFinite(pePascal) || pePascal < 0.0) {
            throw new IllegalArgumentException("Exit pressure must be finite and non-negative");
        }
        if (!Double.isFinite(ambientPascal) || ambientPascal < 0.0) {
            throw new IllegalArgumentException("Ambient pressure must be finite and non-negative");
        }
        if (!(gamma > 1.0) || !Double.isFinite(gamma)) {
            throw new IllegalArgumentException("Gamma must be greater than 1.0");
        }
        if (ambientPascal <= 0.0) {
            return ispVac;
        }
        double peOverPa = pePascal / ambientPascal;
        double term = Math.pow(peOverPa, (gamma - 1.0) / gamma);
        double ispAtm = ispVac * (1.0 - (peOverPa - 1.0) * gamma / (gamma + 1.0) * term);
        if (ispAtm < 0.0) ispAtm = 0.0;
        return ispAtm;
    }

    /** Tsiolkovsky ideal delta-v for a positive dry and wet mass. */
    public static double idealDeltaV(double exhaustVelocityMetersPerSecond,
                                     double dryMassKg,
                                     double propellantMassKg) {
        if (!(exhaustVelocityMetersPerSecond > 0.0) || !Double.isFinite(exhaustVelocityMetersPerSecond)) {
            throw new IllegalArgumentException("Exhaust velocity must be finite and positive");
        }
        if (!(dryMassKg > 0.0) || !Double.isFinite(dryMassKg)) {
            throw new IllegalArgumentException("Dry mass must be finite and positive");
        }
        if (propellantMassKg < 0.0 || !Double.isFinite(propellantMassKg)) {
            throw new IllegalArgumentException("Propellant mass must be finite and non-negative");
        }
        return exhaustVelocityMetersPerSecond * Math.log1p(propellantMassKg / dryMassKg);
    }

    public static double exhaustVelocityFromSpecificImpulse(double specificImpulseSeconds) {
        if (!(specificImpulseSeconds > 0.0) || !Double.isFinite(specificImpulseSeconds)) {
            throw new IllegalArgumentException("Specific impulse must be finite and positive");
        }
        return specificImpulseSeconds * STANDARD_GRAVITY;
    }

    /** Universal gas constant J/(kg*K) per unit molar mass. */
    public static final double UNIVERSAL_GAS_CONSTANT = 8.314462618;

    /** Sutton-Graves heating coefficient (SI units): qdot = k * sqrt(rho/V) * V^3. */
    public static final double SUTTON_GRAVES_K = 1.83e-4;

    /** Standard atmosphere lapse rate constants. */
    public static final double ATMOSPHERE_LAYER0_T0 = 288.15;
    public static final double ATMOSPHERE_LAYER0_LAPSE = -6.5e-3;
    public static final double ATMOSPHERE_LAYER0_P0 = 101325.0;
    public static final double ATMOSPHERE_LAYER0_RHO0 = 1.225;

    /**
     * Choked-flow mass flux at the throat (kg/s per m² of throat area).
     * Formula: mdot/At = Pc * sqrt(gamma/(R*Tc)) * (2/(gamma+1))^((gamma+1)/(2*(gamma-1)))
     *
     * @param chamberPressurePa chamber total pressure (Pa)
     * @param chamberTempK      chamber stagnation temperature (K)
     * @param gamma             ratio of specific heats Cp/Cv (1.22 kerolox, 1.40 hydrolox)
     * @return mass flux (kg/(s*m²))
     */
    public static double chokedMassFlux(double chamberPressurePa, double chamberTempK, double gamma) {
        if (!(chamberPressurePa > 0.0) || !Double.isFinite(chamberPressurePa)) {
            throw new IllegalArgumentException("Chamber pressure must be finite and positive");
        }
        if (!(chamberTempK > 0.0) || !Double.isFinite(chamberTempK)) {
            throw new IllegalArgumentException("Chamber temperature must be finite and positive");
        }
        if (!(gamma > 1.0) || !Double.isFinite(gamma)) {
            throw new IllegalArgumentException("Gamma must be greater than 1.0");
        }
        double molarMassKgPerMol = 0.02897; // average exhaust molar mass kg/mol
        double R = UNIVERSAL_GAS_CONSTANT / molarMassKgPerMol;
        double base = 2.0 / (gamma + 1.0);
        double exponent = (gamma + 1.0) / (2.0 * (gamma - 1.0));
        return chamberPressurePa * Math.sqrt(gamma / (R * chamberTempK)) * Math.pow(base, exponent);
    }

    /**
     * Engine thrust formula: F = mdot * Ve + (Pe - Pa) * Ae.
     *
     * @param massFlowKgPerSec   propellant mass flow rate (kg/s)
     * @param exhaustVelocity    effective exhaust velocity (m/s)
     * @param exitPressurePa     nozzle exit pressure (Pa)
     * @param ambientPressurePa  ambient pressure at altitude (Pa)
     * @param exitAreaM2         nozzle exit area (m²)
     * @return thrust force (N)
     */
    public static double thrustNewtons(
            double massFlowKgPerSec, double exhaustVelocity,
            double exitPressurePa, double ambientPressurePa, double exitAreaM2) {
        if (massFlowKgPerSec < 0.0 || !Double.isFinite(massFlowKgPerSec)) {
            throw new IllegalArgumentException("Mass flow must be finite and non-negative");
        }
        if (!(exhaustVelocity > 0.0) || !Double.isFinite(exhaustVelocity)) {
            throw new IllegalArgumentException("Exhaust velocity must be finite and positive");
        }
        if (!Double.isFinite(exitPressurePa) || exitPressurePa < 0.0) {
            throw new IllegalArgumentException("Exit pressure must be finite and non-negative");
        }
        if (!Double.isFinite(ambientPressurePa) || ambientPressurePa < 0.0) {
            throw new IllegalArgumentException("Ambient pressure must be finite and non-negative");
        }
        if (!(exitAreaM2 > 0.0) || !Double.isFinite(exitAreaM2)) {
            throw new IllegalArgumentException("Exit area must be finite and positive");
        }
        return massFlowKgPerSec * exhaustVelocity + (exitPressurePa - ambientPressurePa) * exitAreaM2;
    }

    /**
     * Exit pressure for choked nozzle flow from chamber pressure and expansion ratio.
     * Formula: Pe = Pc * (2/(gamma+1))^(gamma/(gamma-1)) * epsilon^(-gamma/(gamma-1))
     * where epsilon = Ae/At is the expansion ratio.
     *
     * @param chamberPressurePa chamber total pressure (Pa)
     * @param gamma             ratio of specific heats Cp/Cv
     * @param expansionRatio    nozzle expansion ratio Ae/At
     * @return exit pressure (Pa)
     */
    public static double exitPressureFromExpansionRatio(
            double chamberPressurePa, double gamma, double expansionRatio) {
        if (!(chamberPressurePa > 0.0) || !Double.isFinite(chamberPressurePa)) {
            throw new IllegalArgumentException("Chamber pressure must be finite and positive");
        }
        if (!(gamma > 1.0) || !Double.isFinite(gamma)) {
            throw new IllegalArgumentException("Gamma must be greater than 1.0");
        }
        if (!(expansionRatio > 0.0) || !Double.isFinite(expansionRatio)) {
            throw new IllegalArgumentException("Expansion ratio must be finite and positive");
        }
        double base = 2.0 / (gamma + 1.0);
        double exponent = gamma / (gamma - 1.0);
        return chamberPressurePa * Math.pow(base, exponent) * Math.pow(expansionRatio, -exponent);
    }

    /**
     * Sutton-Graves stagnation-point heating rate (W/m²).
     * Formula: q_dot = k * sqrt(rho / R_n) * V^3
     * k = 1.83e-4 (SI), rho = ambient density (kg/m³), R_n = nose radius (m), V = velocity (m/s).
     *
     * @param densityKgPerM3 ambient density (kg/m³)
     * @param velocityMps    vehicle velocity relative to atmosphere (m/s)
     * @param noseRadiusM    vehicle nose radius / characteristic radius (m)
     * @return heat flux (W/m²)
     */
    public static double suttonGravesHeatFlux(double densityKgPerM3, double velocityMps, double noseRadiusM) {
        if (densityKgPerM3 < 0.0 || !Double.isFinite(densityKgPerM3)) {
            throw new IllegalArgumentException("Density must be finite and non-negative");
        }
        if (velocityMps < 0.0 || !Double.isFinite(velocityMps)) {
            throw new IllegalArgumentException("Velocity must be finite and non-negative");
        }
        if (!(noseRadiusM > 0.0) || !Double.isFinite(noseRadiusM)) {
            throw new IllegalArgumentException("Nose radius must be finite and positive");
        }
        return SUTTON_GRAVES_K * Math.sqrt(densityKgPerM3 / noseRadiusM) * Math.pow(velocityMps, 3.0);
    }
}
