package dev.leeeonidys.aeronauticsplus.space.cubic;

import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;

/**
 * First-principles environmental hazard model for deep ocean diving (Mariana Trench) and
 * deep crustal mining/drilling (Kola Superdeep Borehole).
 *
 * <p>Derived directly from physical human tolerance limits with zero arbitrary lookup tables:
 * <ul>
 *   <li>Unpressurized ocean diving limit: {@code P_safe = 0.40 MPa} (~40 m seawater depth)</li>
 *   <li>Uncooled subterranean heat stress threshold: {@code T_safe = 50.0 °C} (323.15 K)</li>
 * </ul>
 * Pressurized vehicles / submersibles / thermal rigs shield the crew from ambient hazards.</p>
 */
public final class PlanetaryEnvironmentPhysics {
    /** Seawater reference density (kg/m³). */
    public static final double SEAWATER_DENSITY_KG_M3 = 1_030.0;
    /** Standard Earth surface gravity (m/s²). */
    public static final double EARTH_GRAVITY_M_S2 = 9.80665;
    /** Maximum safe unpressurized diving hydrostatic pressure (MPa, ~40 m seawater). */
    public static final double SAFE_UNPRESSURIZED_HYDRO_MPA = 0.40;
    /** Maximum safe uncooled ambient subterranean temperature (°C). */
    public static final double SAFE_AMBIENT_TEMP_C = 50.0;

    private PlanetaryEnvironmentPhysics() {
    }

    /**
     * Evaluate ambient barotrauma and geothermal heat stress at {@code depthBelowSeaMeters}.
     *
     * @param depthBelowSeaMeters depth below sea level in metres ({@code <= 0} means at/above sea level)
     * @param underwater          whether the player is submerged in water
     * @param insidePressurizedCraft whether the player is seated inside a vehicle/submersible/capsule
     */
    public static EnvironmentHazard evaluate(
            double depthBelowSeaMeters,
            boolean underwater,
            boolean insidePressurizedCraft) {
        double depth = Math.max(0.0, depthBelowSeaMeters);
        if (depth <= 0.0) {
            return new EnvironmentHazard(0.0, 0.0, 19.85, 0.0, 0.0f, 0.0f, "NOMINAL");
        }

        double hydroMPa = underwater
                ? ChemModIntegration.hydrostaticPressureMPa(depth, SEAWATER_DENSITY_KG_M3, EARTH_GRAVITY_M_S2)
                : 0.0;
        ChemModIntegration.PlanetaryInteriorSnapshot interior =
                ChemModIntegration.samplePlanetaryInterior(depth);
        double crustTempC = interior.temperatureCelsius();
        double lithoMPa = interior.pressureMPa();

        if (insidePressurizedCraft) {
            return new EnvironmentHazard(depth, hydroMPa, crustTempC, lithoMPa, 0.0f, 0.0f, "SHIELDED");
        }

        float baroDmg = 0.0f;
        if (underwater && hydroMPa > SAFE_UNPRESSURIZED_HYDRO_MPA) {
            baroDmg = (float) Math.min(20.0, (hydroMPa - SAFE_UNPRESSURIZED_HYDRO_MPA) * 1.25);
        }

        float thermalDmg = 0.0f;
        if (!underwater && depth >= 16.0 && crustTempC > SAFE_AMBIENT_TEMP_C) {
            thermalDmg = (float) Math.min(12.0, (crustTempC - SAFE_AMBIENT_TEMP_C) * 0.04);
        }

        String tag = "NOMINAL";
        if (baroDmg > 0.0f) {
            tag = "BAROTRAUMA";
        } else if (thermalDmg > 0.0f) {
            tag = "GEOTHERMAL_HEAT";
        }
        return new EnvironmentHazard(depth, hydroMPa, crustTempC, lithoMPa, baroDmg, thermalDmg, tag);
    }

    public record EnvironmentHazard(
            double depthMeters,
            double hydrostaticPressureMPa,
            double crustTemperatureC,
            double lithostaticPressureMPa,
            float barotraumaDamagePerSec,
            float thermalDamagePerSec,
            String statusTag) {
        public boolean isHazardous() {
            return barotraumaDamagePerSec > 0.0f || thermalDamagePerSec > 0.0f;
        }
    }
}
