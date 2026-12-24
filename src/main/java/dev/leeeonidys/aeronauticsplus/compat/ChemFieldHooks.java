package dev.leeeonidys.aeronauticsplus.compat;

import dev.leeeonidys.aeronauticsplus.space.core.Atmosphere;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;

/**
 * Optional reflection bridge to Fundamental Science (ChemMod 2.x) {@code ChemFieldApi}.
 *
 * <p>Reads live read-only snapshots of ChemMod's three world fields — 16³ gas field
 * (baseline ISA + leaked molecular species), 16³ radiation field (shielded dose rate,
 * accumulated dose, surface contamination), and block thermal field — without importing
 * any ChemMod class. Gracefully falls back to baseline ISA / zero radiation when ChemMod
 * is absent.</p>
 */
public final class ChemFieldHooks {
    private static final String CHEM_FIELD_API = "io.github.antonovichkorp.chemmod.api.ChemFieldApi";

    private ChemFieldHooks() {
    }

    /** Whether ChemMod's {@code ChemFieldApi} is loaded and available. */
    public static boolean isAvailable() {
        if (!isChemModLoadedOrClasspath()) {
            return false;
        }
        try {
            Class.forName(CHEM_FIELD_API, false, ChemFieldHooks.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Sample the 16³ chunk section gas field (ISA baseline + local ChemMod gas species). */
    public static GasFieldSnapshot sampleGasField(Level level, SectionPos section) {
        if (level != null && section != null && isAvailable()) {
            try {
                Class<?> api = Class.forName(CHEM_FIELD_API);
                Method m = api.getMethod("gasField", Level.class, SectionPos.class);
                Object snap = m.invoke(null, level, section);
                Class<?> sc = snap.getClass();
                double density = ((Number) sc.getMethod("densityKgPerCubicMetre").invoke(snap)).doubleValue();
                double pressure = ((Number) sc.getMethod("ambientPressurePascals").invoke(snap)).doubleValue();
                double temp = ((Number) sc.getMethod("ambientTemperatureKelvin").invoke(snap)).doubleValue();
                double moles = ((Number) sc.getMethod("totalTrackedGasMoles").invoke(snap)).doubleValue();
                @SuppressWarnings("unchecked")
                Map<String, Double> byFormula = (Map<String, Double>) sc.getMethod("molesByFormula").invoke(snap);
                return new GasFieldSnapshot(
                        density, pressure, temp, moles,
                        byFormula != null ? Collections.unmodifiableMap(byFormula) : Map.of(),
                        true);
            } catch (Throwable ignored) {
                // Fall back to ISA baseline
            }
        }
        double alt = (level != null && section != null)
                ? Math.max(0.0, (section.origin().getY() + 8) - level.getSeaLevel())
                : 0.0;
        Atmosphere earth = Atmosphere.earth();
        return new GasFieldSnapshot(
                earth.densityKgPerM3(alt),
                earth.pressurePascals(alt),
                earth.temperatureKelvin(alt),
                0.0,
                Map.of(),
                false);
    }

    /** Sample the 16³ chunk section radiation field (dose rate, accumulated dose, contamination). */
    public static RadiationFieldSnapshot sampleRadiationField(Level level, SectionPos section) {
        if (level != null && section != null && isAvailable()) {
            try {
                Class<?> api = Class.forName(CHEM_FIELD_API);
                Method m = api.getMethod("radField", Level.class, SectionPos.class);
                Object snap = m.invoke(null, level, section);
                Class<?> sc = snap.getClass();
                double doseRate = ((Number) sc.getMethod("ambientDoseRateMicrosievertPerHour").invoke(snap))
                        .doubleValue();
                double accumulated = ((Number) sc.getMethod("accumulatedDoseMicrosievert").invoke(snap))
                        .doubleValue();
                double contamBq = ((Number) sc.getMethod("surfaceContaminationBecquerel").invoke(snap))
                        .doubleValue();
                return new RadiationFieldSnapshot(doseRate, accumulated, contamBq, true);
            } catch (Throwable ignored) {
                // Fall back to zero radiation
            }
        }
        return new RadiationFieldSnapshot(0.0, 0.0, 0.0, false);
    }

    /** Sample local thermal state at {@code pos} (temperature, heat source proximity, burn hazard). */
    public static ThermalFieldSnapshot sampleThermalField(Level level, BlockPos pos) {
        if (level != null && pos != null && isAvailable()) {
            try {
                Class<?> api = Class.forName(CHEM_FIELD_API);
                Method m = api.getMethod("thermalField", Level.class, BlockPos.class);
                Object snap = m.invoke(null, level, pos);
                Class<?> sc = snap.getClass();
                double tempK = ((Number) sc.getMethod("temperatureKelvin").invoke(snap)).doubleValue();
                boolean nearHeat = (Boolean) sc.getMethod("nearHeatSource").invoke(snap);
                boolean burnHazard = (Boolean) sc.getMethod("contactBurnHazard").invoke(snap);
                return new ThermalFieldSnapshot(tempK, nearHeat, burnHazard, true);
            } catch (Throwable ignored) {
                // Fall back to ISA altitude temperature
            }
        }
        double alt = (level != null && pos != null)
                ? Math.max(0.0, pos.getY() - level.getSeaLevel())
                : 0.0;
        double tempK = Atmosphere.earth().temperatureKelvin(alt);
        return new ThermalFieldSnapshot(tempK, false, tempK > 333.15, false);
    }

    private static boolean isChemModLoadedOrClasspath() {
        try {
            ModList modList = ModList.get();
            if (modList != null) {
                return modList.isLoaded(CompatibilityManager.CHEMMOD_MOD_ID);
            }
        } catch (Throwable ignored) {
            // Outside FML lifecycle (e.g. unit tests) — check classpath directly
        }
        return true;
    }

    public record GasFieldSnapshot(
            double densityKgPerM3,
            double ambientPressurePascals,
            double ambientTemperatureKelvin,
            double totalTrackedGasMoles,
            Map<String, Double> molesByFormula,
            boolean backedByChemMod) {
        public double molesOfFormula(String formula) {
            return molesByFormula.getOrDefault(formula, 0.0);
        }
    }

    public record RadiationFieldSnapshot(
            double ambientDoseRateMicrosievertPerHour,
            double accumulatedDoseMicrosievert,
            double surfaceContaminationBecquerel,
            boolean backedByChemMod) {
    }

    public record ThermalFieldSnapshot(
            double temperatureKelvin,
            boolean nearHeatSource,
            boolean contactBurnHazard,
            boolean backedByChemMod) {
    }
}
