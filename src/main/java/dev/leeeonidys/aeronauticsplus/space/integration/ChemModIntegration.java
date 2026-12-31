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
    private static final String TECTONIC_PLATE_ENGINE =
            "io.github.antonovichkorp.chemmod.core.physics.TectonicPlateEngine";
    private static final String PROCEDURAL_MINERALOGY_ENGINE =
            "io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine";

    private static volatile boolean mineralogyReflectionChecked = false;
    private static volatile Method mineralogyVeinProvinceMethod;
    private static volatile Method provinceGetZone;
    private static volatile Method provinceGetPrimary;
    private static volatile Method provinceGetSecondary;
    private static volatile Method sampleGetMolecule;
    private static volatile Method sampleGetFamily;
    private static volatile Method moleculeFormula;

    private static volatile boolean tectonicReflectionChecked = false;
    private static volatile Method tectonicSampleMethod;
    private static volatile Method tectonicGetCrustType;
    private static volatile Method tectonicGetBoundaryDist;
    private static volatile Method tectonicGetBoundaryType;
    private static volatile Method tectonicGetConvergence;
    private static volatile Method tectonicGetHazard;

    private static volatile boolean interiorReflectionChecked = false;
    private static volatile Method interiorSampleMethod;
    private static volatile Method interiorGetLayerName;
    private static volatile Method interiorGetTempK;
    private static volatile Method interiorGetPressureGPa;
    private static volatile Method interiorGetDensity;

    private static volatile boolean boreholeReflectionChecked = false;
    private static volatile Method boreholeEvalMethod;
    private static volatile Method boreholeGetTempC;
    private static volatile Method boreholeGetLithoMPa;
    private static volatile Method boreholeGetMudMPa;
    private static volatile Method boreholeGetTensileMPa;
    private static volatile Method boreholeGetSnaps;
    private static volatile Method boreholeGetCreep;
    private static volatile Method boreholeGetFeasible;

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

    /** Whether ChemMod's TectonicPlateEngine is available. */
    public static boolean isTectonicPlateEnginePresent() {
        return isClassPresent(TECTONIC_PLATE_ENGINE);
    }

    /**
     * Query ChemMod's {@code TectonicPlateEngine.sampleTectonics(worldSeed, x, z)} via cached
     * reflection handles (zero per-call reflection lookup overhead). Returns {@code null} when
     * ChemMod is not installed.
     */
    public static TectonicPlateSnapshot sampleTectonicPlate(long worldSeed, double blockX, double blockZ) {
        if (!tectonicReflectionChecked) {
            tectonicReflectionChecked = true;
            try {
                Class<?> engine = Class.forName(TECTONIC_PLATE_ENGINE);
                Method sample = engine.getMethod("sampleTectonics", long.class, double.class, double.class);
                Class<?> sampleClass = sample.getReturnType();
                tectonicGetCrustType = sampleClass.getMethod("getCrustType");
                tectonicGetBoundaryDist = sampleClass.getMethod("getDistanceToBoundaryBlocks");
                tectonicGetBoundaryType = sampleClass.getMethod("getBoundaryType");
                tectonicGetConvergence = sampleClass.getMethod("getRelativeConvergenceCmPerYear");
                tectonicGetHazard = sampleClass.getMethod("getTectonicHazardIndex");
                tectonicSampleMethod = sample;
            } catch (Throwable ignored) {
                tectonicSampleMethod = null;
            }
        }
        Method sample = tectonicSampleMethod;
        if (sample == null) {
            return null;
        }
        try {
            Object res = sample.invoke(null, worldSeed, blockX, blockZ);
            if (res == null) {
                return null;
            }
            Object crustEnum = tectonicGetCrustType.invoke(res);
            boolean continental = crustEnum != null && crustEnum.toString().contains("CONTINENTAL");
            double dist = ((Number) tectonicGetBoundaryDist.invoke(res)).doubleValue();
            Object bType = tectonicGetBoundaryType.invoke(res);
            String boundaryName = (bType == null) ? "INTRAPLATE_STABLE" : bType.toString();
            double convCmPerYr = ((Number) tectonicGetConvergence.invoke(res)).doubleValue();
            double hazard = ((Number) tectonicGetHazard.invoke(res)).doubleValue();
            return new TectonicPlateSnapshot(continental, dist, boundaryName, convCmPerYr, hazard, true);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public record TectonicPlateSnapshot(
            boolean continentalCrust,
            double distanceToBoundaryBlocks,
            String boundaryType,
            double relativeConvergenceCmPerYear,
            double tectonicHazardIndex,
            boolean fromChemMod) {
    }

    /**
     * Sample Earth/planetary interior geothermal temperature, lithostatic pressure, density, and
     * geological layer at depth {@code depthMeters} below sea level (e.g. {@code 11_034 m} Mariana
     * Trench, {@code 12_262 m} Kola Superdeep Borehole). Delegates to Fundamental Science's
     * {@code TectonicPlateEngine.samplePlanetaryInterior(depthKm)} via cached reflection when
     * installed, falling back to the same PREM/geothermal physics when standalone.
     */
    public static PlanetaryInteriorSnapshot samplePlanetaryInterior(double depthMeters) {
        double depthM = Math.max(0.0, depthMeters);
        double depthKm = depthM / 1_000.0;
        if (!interiorReflectionChecked) {
            interiorReflectionChecked = true;
            try {
                Class<?> engine = Class.forName(TECTONIC_PLATE_ENGINE);
                Method sample = engine.getMethod("samplePlanetaryInterior", double.class);
                Class<?> sampleClass = sample.getReturnType();
                interiorGetLayerName = sampleClass.getMethod("getLayerName");
                interiorGetTempK = sampleClass.getMethod("getTemperatureK");
                interiorGetPressureGPa = sampleClass.getMethod("getPressureGPa");
                interiorGetDensity = sampleClass.getMethod("getDensityKgPerM3");
                interiorSampleMethod = sample;
            } catch (Throwable ignored) {
                interiorSampleMethod = null;
            }
        }
        Method sample = interiorSampleMethod;
        if (sample != null) {
            try {
                Object res = sample.invoke(null, depthKm);
                if (res != null) {
                    String layer = String.valueOf(interiorGetLayerName.invoke(res));
                    double tempK = ((Number) interiorGetTempK.invoke(res)).doubleValue();
                    double pressureGPa = ((Number) interiorGetPressureGPa.invoke(res)).doubleValue();
                    double density = ((Number) interiorGetDensity.invoke(res)).doubleValue();
                    return new PlanetaryInteriorSnapshot(depthM, layer, tempK, pressureGPa, density, true);
                }
            } catch (Throwable ignored) {
                // Fall through to first-principles fallback
            }
        }
        double d = Math.min(6_371.0, depthKm);
        double pressureGPa = (d <= 35.0)
                ? 0.028 * d
                : (d <= 2_890.0
                        ? 1.0 + 135.0 * Math.pow((d - 35.0) / 2_855.0, 1.08)
                        : 136.0 + 228.0 * Math.pow((d - 2_890.0) / 3_481.0, 0.85));
        double tempK = (d <= 35.0)
                ? 293.0 + 25.0 * d
                : (d <= 660.0
                        ? 1_168.0 + 750.0 * ((d - 35.0) / 625.0)
                        : 1_918.0 + 2_080.0 * ((d - 660.0) / 2_230.0));
        String layer = (d < 35.0) ? "CRUST" : (d < 660.0 ? "UPPER_MANTLE" : "LOWER_MANTLE");
        double density = (d < 35.0) ? (2_750.0 + 5.0 * d) : (3_350.0 + (d - 35.0));
        return new PlanetaryInteriorSnapshot(depthM, layer, tempK, pressureGPa, density, false);
    }

    public record PlanetaryInteriorSnapshot(
            double depthMeters,
            String layerName,
            double temperatureK,
            double pressureGPa,
            double densityKgPerM3,
            boolean fromChemMod) {
        public double temperatureCelsius() {
            return temperatureK - 273.15;
        }

        public double pressureMPa() {
            return pressureGPa * 1_000.0;
        }
    }

    /**
     * Hydrostatic fluid pressure {@code P = rho * g * h} in MPa (e.g. seawater at Mariana Trench
     * 11,034 m with {@code rho = 1,030 kg/m³} -> {@code ~111.5 MPa}).
     */
    public static double hydrostaticPressureMPa(
            double depthMeters, double fluidDensityKgPerM3, double gravityMPerS2) {
        double h = Math.max(0.0, depthMeters);
        double rho = Math.max(0.0, fluidDensityKgPerM3);
        double g = Math.max(0.0, gravityMPerS2);
        return (rho * g * h) / 1.0e6;
    }

    /**
     * Evaluate superdeep borehole drilling physics (e.g. Kola Superdeep SG-3 at 12,262 m):
     * drill-string self-weight tensile stress with mud buoyancy, brittle-to-ductile rock wall
     * plastic creep above 180 °C, and mud hydrostatic balance. Delegates to Fundamental Science's
     * {@code TectonicPlateEngine.evaluateDeepBoreholeDrilling} when installed.
     */
    public static DeepBoreholeSnapshot evaluateDeepBoreholeDrilling(
            double depthMeters,
            double geothermalGradientCPerKm,
            double pipeDensityKgPerM3,
            double pipeYieldStrengthMPa,
            double mudDensityKgPerM3,
            double rockDensityKgPerM3,
            double surfaceTempC) {
        double z = Math.max(0.0, depthMeters);
        if (!boreholeReflectionChecked) {
            boreholeReflectionChecked = true;
            try {
                Class<?> engine = Class.forName(TECTONIC_PLATE_ENGINE);
                Method m = engine.getMethod(
                        "evaluateDeepBoreholeDrilling",
                        double.class, double.class, double.class, double.class,
                        double.class, double.class, double.class);
                Class<?> rc = m.getReturnType();
                boreholeGetTempC = rc.getMethod("getBottomHoleTempC");
                boreholeGetLithoMPa = rc.getMethod("getLithostaticPressureMPa");
                boreholeGetMudMPa = rc.getMethod("getMudHydrostaticPressureMPa");
                boreholeGetTensileMPa = rc.getMethod("getDrillStringTensileStressMPa");
                boreholeGetSnaps = rc.getMethod("getDrillStringSnapsUnderSelfWeight");
                boreholeGetCreep = rc.getMethod("getBoreholeClosesByPlasticCreep");
                boreholeGetFeasible = rc.getMethod("getDrillingFeasible");
                boreholeEvalMethod = m;
            } catch (Throwable ignored) {
                boreholeEvalMethod = null;
            }
        }
        Method m = boreholeEvalMethod;
        if (m != null) {
            try {
                Object res = m.invoke(null, z, geothermalGradientCPerKm, pipeDensityKgPerM3,
                        pipeYieldStrengthMPa, mudDensityKgPerM3, rockDensityKgPerM3, surfaceTempC);
                if (res != null) {
                    return new DeepBoreholeSnapshot(
                            ((Number) boreholeGetTempC.invoke(res)).doubleValue(),
                            ((Number) boreholeGetLithoMPa.invoke(res)).doubleValue(),
                            ((Number) boreholeGetMudMPa.invoke(res)).doubleValue(),
                            ((Number) boreholeGetTensileMPa.invoke(res)).doubleValue(),
                            (Boolean) boreholeGetSnaps.invoke(res),
                            (Boolean) boreholeGetCreep.invoke(res),
                            (Boolean) boreholeGetFeasible.invoke(res),
                            true);
                }
            } catch (Throwable ignored) {
                // Fall through to first-principles fallback
            }
        }
        double tBottomC = surfaceTempC + Math.max(0.0, geothermalGradientCPerKm) * (z / 1_000.0);
        double pLithoMPa = (Math.max(1_000.0, rockDensityKgPerM3) * 9.80665 * z) / 1.0e6;
        double pMudMPa = (Math.max(500.0, mudDensityKgPerM3) * 9.80665 * z) / 1.0e6;
        double effRhoPipe = Math.max(100.0, Math.max(1_000.0, pipeDensityKgPerM3) - mudDensityKgPerM3);
        double sigmaSelfMPa = (effRhoPipe * 9.80665 * z) / 1.0e6;
        boolean snaps = sigmaSelfMPa >= Math.max(50.0, pipeYieldStrengthMPa);
        boolean creep = tBottomC >= 180.0 && (pLithoMPa - pMudMPa) >= 120.0;
        return new DeepBoreholeSnapshot(
                tBottomC, pLithoMPa, pMudMPa, sigmaSelfMPa, snaps, creep, !snaps && !creep, false);
    }

    public record DeepBoreholeSnapshot(
            double bottomHoleTempC,
            double lithostaticPressureMPa,
            double mudHydrostaticPressureMPa,
            double drillStringTensileStressMPa,
            boolean drillStringSnapsUnderSelfWeight,
            boolean boreholeClosesByPlasticCreep,
            boolean drillingFeasible,
            boolean fromChemMod) {
    }

    /**
     * Sample Fundamental Science's {@code ProceduralMineralogyEngine.veinProvinceAt(x, trueY, z, seed)}
     * via cached reflection so deep Floating-Origin zones ({@code -1,000 m .. -12,262 m}) resolve
     * authentic depth-dependent mineral paragenesis (chromite, ilmenite, zircon, pegmatite sulfides).
     */
    public static MineralProvinceSnapshot sampleMineralProvince(int x, int trueY, int z, long seed) {
        if (!mineralogyReflectionChecked) {
            mineralogyReflectionChecked = true;
            try {
                Class<?> engine = Class.forName(PROCEDURAL_MINERALOGY_ENGINE);
                Method m = engine.getMethod("veinProvinceAt", int.class, int.class, int.class, long.class);
                Class<?> provClass = m.getReturnType();
                provinceGetZone = provClass.getMethod("getZone");
                provinceGetPrimary = provClass.getMethod("getPrimary");
                provinceGetSecondary = provClass.getMethod("getSecondary");
                Class<?> sampleClass = provinceGetPrimary.getReturnType();
                sampleGetMolecule = sampleClass.getMethod("getMolecule");
                sampleGetFamily = sampleClass.getMethod("getMineralFamily");
                moleculeFormula = sampleGetMolecule.getReturnType().getMethod("formula");
                mineralogyVeinProvinceMethod = m;
            } catch (Throwable ignored) {
                mineralogyVeinProvinceMethod = null;
            }
        }
        Method m = mineralogyVeinProvinceMethod;
        if (m != null) {
            try {
                Object prov = m.invoke(null, x, trueY, z, seed);
                if (prov != null) {
                    String zone = String.valueOf(provinceGetZone.invoke(prov));
                    Object prim = provinceGetPrimary.invoke(prov);
                    Object sec = provinceGetSecondary.invoke(prov);
                    String primFormula = String.valueOf(moleculeFormula.invoke(sampleGetMolecule.invoke(prim)));
                    String primFamily = String.valueOf(sampleGetFamily.invoke(prim));
                    String secFormula = String.valueOf(moleculeFormula.invoke(sampleGetMolecule.invoke(sec)));
                    return new MineralProvinceSnapshot(zone, primFormula, primFamily, secFormula, true);
                }
            } catch (Throwable ignored) {
                // Fall through to geological fallback
            }
        }
        if (trueY <= -4_000) {
            return new MineralProvinceSnapshot("DEEP_PEGMATITE_REDUCING", "FeCr2O4", "Spinel/Chromite", "FeTiO3", false);
        }
        if (trueY <= -500) {
            return new MineralProvinceSnapshot("HYDROTHERMAL_SULFIDE", "CuFeS2", "Sulfide", "FeS2", false);
        }
        return new MineralProvinceSnapshot("SHALLOW_OXIDIZING_EVAPORITE", "Fe2O3", "Oxide", "CaCO3", false);
    }

    public record MineralProvinceSnapshot(
            String geochemicalZone,
            String primaryFormula,
            String primaryFamily,
            String secondaryFormula,
            boolean fromChemMod) {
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

    /**
     * Speed of sound a(h) in m/s at geometric altitude, delegating to ChemMod's
     * {@code SupersonicAerothermodynamicsEngine.standardAtmosphere} when present.
     */
    public static double speedOfSoundMPerS(double altitudeMeters) {
        double h = Math.max(0.0, altitudeMeters);
        if (isAerothermalEnginePresent()) {
            try {
                Class<?> engine = Class.forName(SUPERSONIC_ENGINE);
                Object state = engine.getMethod("standardAtmosphere", double.class).invoke(null, Math.min(50_000.0, h));
                double a = ((Number) state.getClass().getMethod("getSpeedOfSoundMPerS").invoke(state)).doubleValue();
                if (Double.isFinite(a) && a > 50.0) {
                    return a;
                }
            } catch (Throwable ignored) {
                // Fall back to ISA
            }
        }
        double tempK = dev.leeeonidys.aeronauticsplus.space.core.Atmosphere.earth().temperatureKelvin(h);
        return Math.sqrt(1.4 * 287.058 * Math.max(100.0, tempK));
    }

    /**
     * Evaluate supersonic aerothermal flight (Mach, stagnation T_aw, Rankine–Hugoniot normal shock,
     * wave-drag boost, linear thermal expansion, homologous T/T_m, Norton creep, thermal softening).
     * Delegates directly to ChemMod's {@code SupersonicAerothermodynamicsEngine.evaluateAerothermalFlight}
     * when present, falling back to the identical first-principles equations when standalone.
     */
    public static AerothermalFlightSnapshot evaluateAerothermalFlight(
            double speedMetersPerSec,
            double altitudeMeters,
            double structureLengthMeters,
            double thermalExpansionCoeffPerK,
            double materialMeltingPointKelvin,
            double appliedStressPa) {
        if (isAerothermalEnginePresent()) {
            try {
                Class<?> engine = Class.forName(SUPERSONIC_ENGINE);
                Method m = engine.getMethod(
                        "evaluateAerothermalFlight",
                        double.class, double.class, double.class, double.class,
                        double.class, double.class, double.class, double.class);
                Object res = m.invoke(
                        null,
                        speedMetersPerSec,
                        altitudeMeters,
                        structureLengthMeters,
                        thermalExpansionCoeffPerK,
                        materialMeltingPointKelvin,
                        appliedStressPa,
                        0.89,
                        1.4);
                Class<?> rc = res.getClass();
                return new AerothermalFlightSnapshot(
                        ((Number) rc.getMethod("getMachNumber").invoke(res)).doubleValue(),
                        ((Number) rc.getMethod("getStagnationTemperatureKelvin").invoke(res)).doubleValue(),
                        ((Number) rc.getMethod("getStagnationPressurePa").invoke(res)).doubleValue(),
                        ((Number) rc.getMethod("getNormalShockPressureRatio").invoke(res)).doubleValue(),
                        ((Number) rc.getMethod("getWaveDragCoefficientBoost").invoke(res)).doubleValue(),
                        ((Number) rc.getMethod("getThermalExpansionDeltaMeters").invoke(res)).doubleValue(),
                        ((Number) rc.getMethod("getHomologousTemperature").invoke(res)).doubleValue(),
                        (Boolean) rc.getMethod("getSuffersThermalSoftening").invoke(res),
                        true);
            } catch (Throwable ignored) {
                // Fall through to identical first-principles fallback
            }
        }
        double h = Math.max(0.0, altitudeMeters);
        double tInf = dev.leeeonidys.aeronauticsplus.space.core.Atmosphere.earth().temperatureKelvin(h);
        double pInf = dev.leeeonidys.aeronauticsplus.space.core.Atmosphere.earth().pressurePascals(h);
        double a = Math.sqrt(1.4 * 287.058 * Math.max(100.0, tInf));
        double mach = Math.max(0.0, speedMetersPerSec) / a;
        double m2 = mach * mach;
        double gamma = 1.4;
        double stagTemp = tInf * (1.0 + 0.89 * 0.5 * (gamma - 1.0) * m2);
        double stagPres = pInf * Math.pow(1.0 + 0.5 * (gamma - 1.0) * m2, gamma / (gamma - 1.0));
        double shockP = mach > 1.0 ? 1.0 + (2.0 * gamma / (gamma + 1.0)) * (m2 - 1.0) : 1.0;
        double waveBoost;
        if (mach < 0.8) {
            waveBoost = 1.0 / Math.sqrt(Math.max(0.05, 1.0 - m2));
        } else if (mach <= 1.2) {
            waveBoost = 3.2 - 3.0 * Math.abs(mach - 1.0);
        } else {
            waveBoost = 1.0 + 1.4 / Math.sqrt(Math.max(0.1, m2 - 1.0));
        }
        double deltaL = thermalExpansionCoeffPerK * Math.max(0.0, structureLengthMeters) * (stagTemp - 293.15);
        double tm = Math.max(100.0, materialMeltingPointKelvin);
        double homT = stagTemp / tm;
        return new AerothermalFlightSnapshot(
                mach, stagTemp, stagPres, shockP, waveBoost, deltaL, homT, homT >= 0.45, false);
    }

    /** Immutable result of supersonic aerothermal flight evaluation. */
    public record AerothermalFlightSnapshot(
            double machNumber,
            double stagnationTemperatureKelvin,
            double stagnationPressurePa,
            double normalShockPressureRatio,
            double waveDragCoefficientBoost,
            double thermalExpansionDeltaMeters,
            double homologousTemperature,
            boolean suffersThermalSoftening,
            boolean backedByChemMod) {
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
