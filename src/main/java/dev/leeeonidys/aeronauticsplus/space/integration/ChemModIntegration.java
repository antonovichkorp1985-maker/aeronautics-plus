package dev.leeeonidys.aeronauticsplus.space.integration;

import dev.leeeonidys.aeronauticsplus.space.AmbientComposition;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartCatalog;
import dev.leeeonidys.aeronauticsplus.space.core.AmbientGasProvider;
import dev.leeeonidys.aeronauticsplus.space.core.SolarSystem;
import dev.leeeonidys.aeronauticsplus.space.core.VesselMassProvider;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Runtime reflection bridge to Fundamental Science (ChemMod 2.x).
 *
 * <p>Uses pure reflection with zero compile-time imports so Aeronautics Plus compiles and runs
 * standalone without ChemMod. When ChemMod is present on the classpath, this bridge delegates
 * material densities ({@code MaterialDensityRegistry}), Earth atmospheric column
 * ({@code ChemAtmosphere} / {@code Atmosphere.EARTH}), hypersonic aerothermodynamics
 * ({@code SupersonicAerothermodynamicsEngine}), and solar irradiance
 * ({@code SolarIrradianceEngine}) directly to ChemMod's first-principles physics engines.</p>
 */
public final class ChemModIntegration {
    private static final String BLOCK_MASS_API = "io.github.antonovichkorp.chemmod.core.material.BlockMassApi";
    private static final String MATERIAL_DENSITY_REGISTRY =
            "io.github.antonovichkorp.chemmod.core.material.MaterialDensityRegistry";
    private static final String CHEM_ATMOSPHERE = "io.github.antonovichkorp.chemmod.gas.ChemAtmosphere";
    private static final String CORE_ATMOSPHERE = "io.github.antonovichkorp.chemmod.core.gas.Atmosphere";
    private static final String SUPERSONIC_ENGINE =
            "io.github.antonovichkorp.chemmod.core.physics.SupersonicAerothermodynamicsEngine";
    private static final String SOLAR_IRRADIANCE_ENGINE =
            "io.github.antonovichkorp.chemmod.core.physics.SolarIrradianceEngine";

    private static final double STEFAN_BOLTZMANN = 5.670374419e-8;
    private static final double SUTTON_GRAVES_AIR = 1.7415e-4;
    private static final double SOLAR_CONSTANT_W_M2 = 1361.0;

    private static volatile Map<String, Double> cachedEffectiveDensities;

    private ChemModIntegration() {
    }

    /** Whether ChemMod core classes are present on the runtime classpath. */
    public static boolean isChemModPresent() {
        return isClassPresent(BLOCK_MASS_API);
    }

    /** Whether ChemMod's SupersonicAerothermodynamicsEngine is available. */
    public static boolean isAerothermalEnginePresent() {
        return isClassPresent(SUPERSONIC_ENGINE);
    }

    /** Whether ChemMod's SolarIrradianceEngine is available. */
    public static boolean isSolarIrradianceEnginePresent() {
        return isClassPresent(SOLAR_IRRADIANCE_ENGINE);
    }

    /** Returns a ChemMod-backed mass provider when ChemMod is present, otherwise the default. */
    public static VesselMassProvider massProvider() {
        return isChemModPresent() ? new ChemModMassProvider() : VesselMassProvider.DEFAULT;
    }

    /** Returns a ChemMod-backed ambient gas provider when ChemMod is present, otherwise the default. */
    public static AmbientGasProvider ambientGasProvider() {
        return (isClassPresent(CHEM_ATMOSPHERE) || isClassPresent(CORE_ATMOSPHERE))
                ? new ChemModAmbientGasProvider()
                : AmbientGasProvider.DEFAULT;
    }

    /**
     * Evaluate hypersonic stagnation heating (Sutton–Graves), radiative equilibrium TPS temperature,
     * and shock-layer plasma radio blackout. Delegates to ChemMod's
     * {@code SupersonicAerothermodynamicsEngine.evaluateHypersonicHeatingAndBlackout} when available,
     * falling back to the same first-principles laws when standalone.
     */
    public static HypersonicHeatingSnapshot evaluateHypersonicHeating(
            double speedMetersPerSec,
            double ambientDensityKgPerM3,
            double noseRadiusMeters,
            double surfaceEmissivity,
            double commFrequencyHz) {
        if (isAerothermalEnginePresent()) {
            try {
                Class<?> engine = Class.forName(SUPERSONIC_ENGINE);
                Method m = engine.getMethod(
                        "evaluateHypersonicHeatingAndBlackout",
                        double.class, double.class, double.class, double.class,
                        double.class, double.class, double.class, double.class);
                Object res = m.invoke(
                        null,
                        speedMetersPerSec,
                        ambientDensityKgPerM3,
                        noseRadiusMeters,
                        surfaceEmissivity,
                        1.4,
                        0.90,
                        commFrequencyHz,
                        SUTTON_GRAVES_AIR);
                Class<?> rc = res.getClass();
                double qConv = ((Number) rc.getMethod("getConvectiveHeatFluxWPerM2").invoke(res)).doubleValue();
                double tRad = ((Number) rc.getMethod("getRadiativeEquilibriumTempKelvin").invoke(res)).doubleValue();
                double ne = ((Number) rc.getMethod("getShockPlasmaElectronDensityPerM3").invoke(res)).doubleValue();
                double fPlasma = ((Number) rc.getMethod("getPlasmaCutoffFrequencyHz").invoke(res)).doubleValue();
                boolean blackout = (Boolean) rc.getMethod("getRadioBlackoutOccurs").invoke(res);
                return new HypersonicHeatingSnapshot(qConv, tRad, ne, fPlasma, blackout, true);
            } catch (Throwable ignored) {
                // Fall through to first-principles fallback
            }
        }
        double v = Math.max(0.0, speedMetersPerSec);
        double rho = Math.max(1.0e-12, ambientDensityKgPerM3);
        double rn = Math.max(0.005, noseRadiusMeters);
        double qConv = SUTTON_GRAVES_AIR * Math.sqrt(rho / rn) * v * v * v;
        double eps = Math.max(0.05, Math.min(1.0, surfaceEmissivity));
        double tRad = Math.pow(Math.max(1.0, qConv / (eps * STEFAN_BOLTZMANN)), 0.25);
        double ne = v > 3_000.0
                ? 1.0e19 * Math.max(1.0e-6, rho / 1.0e-3) * Math.exp(-14_000.0 / (v - 1_200.0))
                : 0.0;
        double fPlasma = 8.97866 * Math.sqrt(Math.max(0.0, ne));
        boolean blackout = fPlasma > Math.max(1.0e5, commFrequencyHz);
        return new HypersonicHeatingSnapshot(qConv, tRad, ne, fPlasma, blackout, false);
    }

    /**
     * Evaluate downwelling solar irradiance (W/m²) and UV intensity. Delegates to ChemMod's
     * {@code SolarIrradianceEngine.evaluate} when available, falling back to Beer–Lambert
     * atmospheric attenuation when standalone.
     */
    public static SolarIrradianceSnapshot evaluateSolarIrradiance(
            double timeOfDayFraction,
            double cloudCoverFraction,
            double rainLevel,
            double thunderLevel,
            boolean canSeeSky) {
        if (isSolarIrradianceEnginePresent()) {
            try {
                Class<?> engine = Class.forName(SOLAR_IRRADIANCE_ENGINE);
                Method m = engine.getMethod(
                        "evaluate",
                        double.class, double.class, double.class, double.class, boolean.class);
                Object res = m.invoke(
                        null, timeOfDayFraction, cloudCoverFraction, rainLevel, thunderLevel, canSeeSky);
                Class<?> rc = res.getClass();
                double elev = ((Number) rc.getMethod("getSolarElevationDegrees").invoke(res)).doubleValue();
                double trans = ((Number) rc.getMethod("getAtmosphericTransmission").invoke(res)).doubleValue();
                double flux = ((Number) rc.getMethod("getIrradianceWattsPerM2").invoke(res)).doubleValue();
                double uv = ((Number) rc.getMethod("getUvIntensity").invoke(res)).doubleValue();
                return new SolarIrradianceSnapshot(elev, trans, flux, uv, true);
            } catch (Throwable ignored) {
                // Fall through to Beer–Lambert fallback
            }
        }
        if (!canSeeSky) {
            return new SolarIrradianceSnapshot(0.0, 0.0, 0.0, 0.0, false);
        }
        double elevationSin = Math.max(0.0, Math.cos(timeOfDayFraction * 2.0 * Math.PI));
        if (elevationSin <= 0.01) {
            return new SolarIrradianceSnapshot(0.0, 0.0, 0.0, 0.0, false);
        }
        double elevDeg = Math.toDegrees(Math.asin(Math.min(1.0, elevationSin)));
        double airMass = Math.min(10.0, 1.0 / elevationSin);
        double clearTrans = Math.pow(0.75, Math.pow(airMass, 0.678));
        double clouds = Math.max(0.0, Math.min(1.0,
                Math.max(cloudCoverFraction, Math.max(rainLevel * 0.85, thunderLevel * 0.98))));
        double thunder = Math.max(0.0, Math.min(1.0, thunderLevel));
        double cloudTrans = Math.max(0.05, Math.min(1.0, 1.0 - 0.78 * Math.pow(clouds, 2.2) - 0.14 * thunder));
        double totalTrans = Math.max(0.0, Math.min(1.0, clearTrans * cloudTrans));
        double flux = SOLAR_CONSTANT_W_M2 * elevationSin * totalTrans;
        double uv = Math.max(0.0, Math.min(1.0, elevationSin * totalTrans * (1.0 - 0.15 * clouds) / 0.75));
        return new SolarIrradianceSnapshot(elevDeg, totalTrans, flux, uv, false);
    }

    /**
     * Load and cache ChemMod's {@code MaterialDensityRegistry} via {@code all()}, avoiding
     * Kotlin {@code @JvmInline value class MaterialId} method-name mangling.
     */
    static Map<String, Double> loadChemModDensities() {
        Map<String, Double> cached = cachedEffectiveDensities;
        if (cached != null) {
            return cached;
        }
        Map<String, Double> map = new LinkedHashMap<>();
        try {
            Class<?> registryClass = Class.forName(MATERIAL_DENSITY_REGISTRY);
            Object registry = registryClass.getDeclaredConstructor().newInstance();
            registryClass.getMethod("registerDefaults").invoke(registry);
            Object rawMap = registryClass.getMethod("all").invoke(registry);
            if (rawMap instanceof Map<?, ?> entries) {
                for (Map.Entry<?, ?> entry : entries.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) {
                        continue;
                    }
                    String id = entry.getKey().toString().toLowerCase(Locale.ROOT);
                    Object densityObj = entry.getValue();
                    Object eff = densityObj.getClass().getMethod("effectiveDensity").invoke(densityObj);
                    if (eff instanceof Number n && Double.isFinite(n.doubleValue()) && n.doubleValue() > 0.0) {
                        map.put(id, n.doubleValue());
                    }
                }
            }
        } catch (Throwable ignored) {
            // ChemMod unavailable or incompatible signature
        }
        Map<String, Double> unmodifiable = Collections.unmodifiableMap(map);
        cachedEffectiveDensities = unmodifiable;
        return unmodifiable;
    }

    private static boolean isClassPresent(String className) {
        try {
            Class.forName(className, false, ChemModIntegration.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Immutable result of hypersonic aerothermal & plasma blackout evaluation. */
    public record HypersonicHeatingSnapshot(
            double convectiveHeatFluxWPerM2,
            double radiativeEquilibriumTempKelvin,
            double shockPlasmaElectronDensityPerM3,
            double plasmaCutoffFrequencyHz,
            boolean radioBlackoutOccurs,
            boolean backedByChemMod) {
    }

    /** Immutable result of solar irradiance evaluation. */
    public record SolarIrradianceSnapshot(
            double solarElevationDegrees,
            double atmosphericTransmission,
            double irradianceWattsPerM2,
            double uvIntensity,
            boolean backedByChemMod) {
    }

    /** Mass provider backed by ChemMod MaterialDensityRegistry for real material densities. */
    private static final class ChemModMassProvider implements VesselMassProvider {
        @Override
        public double massKg(String partId) {
            if (partId == null || partId.isBlank()) {
                return VesselPartCatalog.massKg(partId);
            }
            Map<String, Double> densities = loadChemModDensities();
            String normalized = partId.toLowerCase(Locale.ROOT);
            Double direct = densities.get(normalized.contains(":") ? normalized : "chemmod:" + normalized);
            if (direct != null) {
                return direct;
            }
            // Handle US/UK spelling alias ("aluminum" -> "chemmod:aluminium")
            if ("aluminum".equals(normalized) || "chemmod:aluminum".equals(normalized)) {
                Double al = densities.get("chemmod:aluminium");
                if (al != null) {
                    return al;
                }
            }
            return VesselPartCatalog.massKg(partId);
        }
    }

    /**
     * Ambient gas provider backed by ChemMod's {@code ChemAtmosphere} / {@code Atmosphere.EARTH}
     * for Earth geometric altitude, and {@code SolarSystem} columns for other celestial bodies.
     */
    private static final class ChemModAmbientGasProvider implements AmbientGasProvider {
        @Override
        public double densityKgPerM3(String bodyId, double geometricAltitudeMeters) {
            if ("earth".equalsIgnoreCase(bodyId)) {
                Double chemDensity = sampleChemModEarthDensity(geometricAltitudeMeters);
                if (chemDensity != null) {
                    return chemDensity;
                }
            }
            return SolarSystem.atmosphereOf(SolarSystem.body(bodyId))
                    .densityKgPerM3(geometricAltitudeMeters);
        }

        @Override
        public AmbientComposition composition(String bodyId, double geometricAltitudeMeters) {
            if (bodyId == null || "earth".equalsIgnoreCase(bodyId)) {
                return AmbientComposition.earthSeaLevel();
            }
            if ("mars".equalsIgnoreCase(bodyId)) {
                return AmbientComposition.mars();
            }
            if ("venus".equalsIgnoreCase(bodyId)) {
                return AmbientComposition.venus();
            }
            double rho = densityKgPerM3(bodyId, geometricAltitudeMeters);
            if (rho <= 1.0e-12) {
                return new AmbientComposition(0.0, 0.0, 0.0, 0.0);
            }
            return AmbientComposition.earthSeaLevel();
        }

        private static Double sampleChemModEarthDensity(double altitudeMeters) {
            double h = Math.max(0.0, altitudeMeters);
            // 1. Prefer mod-level ChemAtmosphere static bridge when present
            try {
                Class<?> atm = Class.forName(CHEM_ATMOSPHERE);
                Object value = atm.getMethod("densityKilogramsPerCubicMetreAtAltitudeMetres", double.class)
                        .invoke(null, h);
                if (value instanceof Number n && Double.isFinite(n.doubleValue()) && n.doubleValue() >= 0.0) {
                    return n.doubleValue();
                }
            } catch (Throwable ignored) {
                // Try core Atmosphere.EARTH directly (works in headless core tests too)
            }
            // 2. Fall back to core Atmosphere.EARTH singleton
            try {
                Class<?> atmClass = Class.forName(CORE_ATMOSPHERE);
                Object earth = atmClass.getField("EARTH").get(null);
                Object value = atmClass.getMethod("densityKilogramsPerCubicMetre", double.class)
                        .invoke(earth, h);
                if (value instanceof Number n && Double.isFinite(n.doubleValue()) && n.doubleValue() >= 0.0) {
                    return n.doubleValue();
                }
            } catch (Throwable ignored) {
                // Fall back to SolarSystem
            }
            return null;
        }
    }
}
