package dev.leeeonidys.aeronauticsplus.compat;

import dev.leeeonidys.aeronauticsplus.space.core.Atmosphere;
import dev.leeeonidys.aeronauticsplus.space.core.OrbitState;
import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;
import net.neoforged.fml.ModList;

/**
 * Fundamental Science (ChemMod 2.x) {@code ChemAtmosphere} bridge: ρ/P/T vs geometric altitude,
 * plus aerothermal stagnation heating via {@link ChemModIntegration#evaluateHypersonicHeating}.
 *
 * <p>No ChemMod class is imported — {@code ModList} + reflection, TFC style.
 * Missing class falls back to AP ISA (same numbers as ChemMod {@code Atmosphere.EARTH}).
 * The leak field is not this column; for 16³ world field snapshots see {@link ChemFieldHooks}.</p>
 */
public final class ChemAtmosphereHooks {
    private static final String CLASS = "io.github.antonovichkorp.chemmod.gas.ChemAtmosphere";
    private static final double DEFAULT_NOSE_RADIUS_METERS = 0.5;
    private static final double DEFAULT_TPS_EMISSIVITY = 0.85;
    private static final double DEFAULT_COMM_FREQ_HZ = 2.2e9;

    private ChemAtmosphereHooks() {
    }

    public static boolean columnPresent() {
        try {
            ModList modList = ModList.get();
            if (modList != null && !modList.isLoaded(CompatibilityManager.CHEMMOD_MOD_ID)) {
                return false;
            }
        } catch (Throwable ignored) {
            // Outside FML lifecycle (unit tests): check classpath directly
        }
        try {
            Class.forName(CLASS);
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public static Atmosphere ambient() {
        return Atmosphere.earth();
    }

    public static double pressurePascals(double geometricAltitudeMetres) {
        Double sampled = invoke("pressurePascalsAtAltitudeMetres", geometricAltitudeMetres);
        return sampled != null ? sampled : Atmosphere.earth().pressurePascals(geometricAltitudeMetres);
    }

    public static double densityKgPerM3(double geometricAltitudeMetres) {
        Double sampled = invoke("densityKilogramsPerCubicMetreAtAltitudeMetres", geometricAltitudeMetres);
        return sampled != null ? sampled : Atmosphere.earth().densityKgPerM3(geometricAltitudeMetres);
    }

    public static double temperatureKelvin(double geometricAltitudeMetres) {
        Double sampled = invoke("temperatureKelvinAtAltitudeMetres", geometricAltitudeMetres);
        return sampled != null ? sampled : Atmosphere.earth().temperatureKelvin(geometricAltitudeMetres);
    }

    public static double geopotentialMetres(double geometricAltitudeMetres) {
        Double sampled = invoke("geopotentialMetres", Math.max(0.0, geometricAltitudeMetres));
        return sampled != null ? sampled : Atmosphere.earth().geopotentialMetres(geometricAltitudeMetres);
    }

    public static double dynamicPressurePascals(OrbitState orbit) {
        if (orbit == null) {
            throw new IllegalArgumentException("Orbit is required");
        }
        double density = densityKgPerM3(Math.max(0.0, orbit.altitudeMeters()));
        return 0.5 * density * orbit.velocityMetersPerSecond().magnitudeSquared();
    }

    public static double windXMPerSecond(double geometricAltitudeMetres) {
        Double sampled = invoke("windXMetersPerSecond", geometricAltitudeMetres);
        return sampled != null ? sampled : 0.0;
    }

    public static double windYMPerSecond(double geometricAltitudeMetres) {
        Double sampled = invoke("windYMetersPerSecond", geometricAltitudeMetres);
        return sampled != null ? sampled : 0.0;
    }

    public static double windZMPerSecond(double geometricAltitudeMetres) {
        Double sampled = invoke("windZMetersPerSecond", geometricAltitudeMetres);
        return sampled != null ? sampled : 0.0;
    }

    public static double dynamicPressurePascals(double geometricAltitudeMetres, double velocityMetersPerSecond) {
        double density = densityKgPerM3(geometricAltitudeMetres);
        return 0.5 * density * velocityMetersPerSecond * velocityMetersPerSecond;
    }

    public static double maxQPascals(double velocityMetersPerSecond, double altitudeMetres) {
        return dynamicPressurePascals(altitudeMetres, velocityMetersPerSecond);
    }

    /**
     * Evaluate Sutton–Graves stagnation heat flux (W/m²), radiative equilibrium TPS temperature,
     * and shock-plasma radio blackout via ChemMod's {@code SupersonicAerothermodynamicsEngine}.
     */
    public static ChemModIntegration.HypersonicHeatingSnapshot reentryHeating(
            double geometricAltitudeMetres,
            double velocityMetersPerSecond,
            double noseRadiusMeters) {
        double density = densityKgPerM3(Math.max(0.0, geometricAltitudeMetres));
        return ChemModIntegration.evaluateHypersonicHeating(
                Math.abs(velocityMetersPerSecond),
                density,
                noseRadiusMeters,
                DEFAULT_TPS_EMISSIVITY,
                DEFAULT_COMM_FREQ_HZ);
    }

    /**
     * Convective stagnation heat flux (W/m²) at the default nose radius, backed by
     * Sutton–Graves physics through ChemMod when present.
     */
    public static double qDotKelvinPerSecond(double geometricAltitudeMetres, double velocityMetersPerSecond) {
        double velocityM = Math.abs(velocityMetersPerSecond);
        if (velocityM < 1.0) {
            return 0.0;
        }
        return reentryHeating(geometricAltitudeMetres, velocityM, DEFAULT_NOSE_RADIUS_METERS)
                .convectiveHeatFluxWPerM2();
    }

    private static Double invoke(String method, double altitudeMetres) {
        if (!columnPresent()) {
            return null;
        }
        try {
            Object value = Class.forName(CLASS)
                    .getMethod(method, double.class)
                    .invoke(null, altitudeMetres);
            if (value instanceof Number number
                    && Double.isFinite(number.doubleValue())
                    && number.doubleValue() >= 0.0) {
                return number.doubleValue();
            }
        } catch (ReflectiveOperationException ignored) {
            // ChemMod present but this build lacks the requested method
        }
        return null;
    }
}
