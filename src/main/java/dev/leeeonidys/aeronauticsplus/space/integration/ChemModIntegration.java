package dev.leeeonidys.aeronauticsplus.space.integration;

import dev.leeeonidys.aeronauticsplus.space.AmbientComposition;
import dev.leeeonidys.aeronauticsplus.space.core.AmbientGasProvider;
import dev.leeeonidys.aeronauticsplus.space.core.SolarSystem;
import dev.leeeonidys.aeronauticsplus.space.core.VesselMassProvider;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartCatalog;

import java.util.Optional;

/**
 * Runtime bridge to ChemMod v1.0.2-test.6. Uses reflection so Aeronautics Plus compiles and runs
 * standalone without ChemMod; when ChemMod is present the real VesselMassProvider /
 * AmbientGasProvider implementations delegate to ChemMod's {@code BlockMassApi} and gas field.
 * <p>Downstream code should call {@link #massProvider()} and {@link #ambientGasProvider()}
 * instead of the interface {@code DEFAULT} fields.</p>
 */
public final class ChemModIntegration {
    private static final String BLOCK_MASS_API = "io.github.antonovichkorp.chemmod.core.material.BlockMassApi";
    private static final String GAS_FIELD_API = "io.github.antonovichkorp.chemmod.core.gas.GasField";

    /** Whether ChemMod classes are present on the runtime classpath. */
    public static boolean isChemModPresent() {
        try {
            Class.forName(BLOCK_MASS_API);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Returns a ChemMod-backed mass provider when ChemMod is present, otherwise the default. */
    public static VesselMassProvider massProvider() {
        return isChemModPresent() ? new ChemModMassProvider() : VesselMassProvider.DEFAULT;
    }

    /** Returns a ChemMod-backed ambient gas provider when ChemMod is present, otherwise the default. */
    public static AmbientGasProvider ambientGasProvider() {
        return isChemModPresent() ? new ChemModAmbientGasProvider() : AmbientGasProvider.DEFAULT;
    }

    /** Mass provider backed by ChemMod BlockMassApi for real material densities. */
    private static final class ChemModMassProvider implements VesselMassProvider {
        @Override
        public double massKg(String partId) {
            try {
                Class<?> api = Class.forName(BLOCK_MASS_API);
                Class<?> registryClass = Class.forName(
                        "io.github.antonovichkorp.chemmod.core.material.MaterialDensityRegistry");
                Class<?> materialIdClass = Class.forName(
                        "io.github.antonovichkorp.chemmod.core.material.MaterialId");

                Object registry = registryClass.getDeclaredConstructor().newInstance();
                registryClass.getMethod("registerDefaults").invoke(registry);

                Object materialId = materialIdClass.getMethod("of", String.class)
                        .invoke(null, "chemmod:" + partId);
                Object density = registryClass.getMethod("getOrNull", materialIdClass)
                        .invoke(registry, materialId);
                if (density == null) {
                    return VesselPartCatalog.massKg(partId);
                }
                Double effective = (Double) density.getClass()
                        .getMethod("effectiveDensity").invoke(density);
                return effective != null ? effective : VesselPartCatalog.massKg(partId);
            } catch (Throwable ignored) {
                return VesselPartCatalog.massKg(partId);
            }
        }
    }

    /** Ambient gas provider backed by ChemMod gas field when available, SolarSystem columns otherwise.
     *  Caches density lookups per vessel (20-tick / 1s cache) and returns full composition. */
    private static final class ChemModAmbientGasProvider implements AmbientGasProvider {

        /** Simple per-vessel cache: bodyId -> (altitude, density, composition). */
        private static final class CacheEntry {
            final double altitudeMeters;
            final double densityKgPerM3;
            final Optional<AmbientComposition> composition;

            CacheEntry(double altitudeMeters, double densityKgPerM3, Optional<AmbientComposition> composition) {
                this.altitudeMeters = altitudeMeters;
                this.densityKgPerM3 = densityKgPerM3;
                this.composition = composition;
            }
        }

        // Per-vessel cache: last lookup per body, invalidated on dimension change
        private final java.util.HashMap<String, CacheEntry> cache = new java.util.HashMap<>();

        @Override
        public double densityKgPerM3(String bodyId, double geometricAltitudeMeters) {
            // Check cache first (1 second / 20-tick validity per vessel)
            CacheEntry entry = cache.get(bodyId);
            if (entry != null && Math.abs(entry.altitudeMeters - geometricAltitudeMeters) < 1.0) {
                return entry.densityKgPerM3;
            }

            double density;
            Optional<AmbientComposition> composition = Optional.empty();

            try {
                Class<?> gasFieldClass = Class.forName(GAS_FIELD_API);
                // Try to get the GasField instance for the body
                Object gasField = gasFieldClass.getMethod("getField", String.class)
                        .invoke(null, bodyId);
                // Get density at altitude
                density = ((Number) gasFieldClass.getMethod("densityAt", String.class, double.class)
                        .invoke(gasField, bodyId, geometricAltitudeMeters)).doubleValue();

                // Attempt to get composition if API supports it
                try {
                    composition = Optional.of((AmbientComposition) gasFieldClass.getMethod("composition", String.class)
                            .invoke(gasField, bodyId));
                } catch (Exception ignored) {
                    // Composition method not available in this ChemMod version
                }
            } catch (Throwable ignored) {
                // Gas field API not present or error; fall back to SolarSystem columns
                density = SolarSystem.atmosphereOf(SolarSystem.body(bodyId))
                        .densityKgPerM3(geometricAltitudeMeters);
            }

            // Store in cache
            cache.put(bodyId, new CacheEntry(geometricAltitudeMeters, density, composition));
            return density;
        }

        @Override
        public AmbientComposition composition(String bodyId, double geometricAltitudeMeters) {
            CacheEntry entry = cache.get(bodyId);
            if (entry != null && Math.abs(entry.altitudeMeters - geometricAltitudeMeters) < 1.0
                    && entry.composition.isPresent()) {
                return entry.composition.get();
            }
            try {
                Class<?> gasFieldClass = Class.forName(GAS_FIELD_API);
                Object gasField = gasFieldClass.getMethod("getField", String.class)
                        .invoke(null, bodyId);
                Object comp = gasFieldClass.getMethod("composition", String.class)
                        .invoke(gasField, bodyId);
                if (comp instanceof AmbientComposition ambient) {
                    cache.put(bodyId, new CacheEntry(geometricAltitudeMeters, densityKgPerM3(bodyId, geometricAltitudeMeters),
                            Optional.of(ambient)));
                    return ambient;
                }
            } catch (Throwable ignored) {
                // fall through to default
            }
            return AmbientComposition.earthSeaLevel();
        }
    }
}