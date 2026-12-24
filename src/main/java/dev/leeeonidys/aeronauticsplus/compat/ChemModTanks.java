package dev.leeeonidys.aeronauticsplus.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Optional reflection bridge to Fundamental Science (ChemMod 2.x) {@code GasTankBlockEntity}
 * and its underlying {@code ClosedVessel}.
 *
 * <p>Reads real pressure, temperature, wall strength, molecular contents, and gas mass
 * (computed from each molecule's exact molar mass — no hardcoded propellant tables) without
 * importing any ChemMod class. Falls back gracefully when ChemMod is absent.</p>
 */
public final class ChemModTanks {
    private static final String GAS_TANK_BE_CLASS =
            "io.github.antonovichkorp.chemmod.content.GasTankBlockEntity";

    private ChemModTanks() {
    }

    /** Whether ChemMod's {@code GasTankBlockEntity} class is available at runtime. */
    public static boolean isChemModTankApiPresent() {
        ClassLoader cl = ChemModTanks.class.getClassLoader();
        if (cl != null && cl.getResource(GAS_TANK_BE_CLASS.replace('.', '/') + ".class") != null) {
            return true;
        }
        try {
            Class.forName(GAS_TANK_BE_CLASS, false, cl);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Check if the block at {@code pos} is a ChemMod {@code GasTankBlockEntity} (preferred)
     * or falls back to a tank block naming heuristic when ChemMod is absent.
     */
    public static boolean isTankBlock(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        if (isChemModGasTankEntity(level.getBlockEntity(pos))) {
            return true;
        }
        BlockState state = level.getBlockState(pos);
        try {
            String desc = state.getBlock().toString().toLowerCase(java.util.Locale.ROOT);
            return desc.contains("tank") || desc.contains("vessel");
        } catch (Exception e) {
            return false;
        }
    }

    /** Scan a column of blocks (pos + up to 2 margin vertical) for ChemMod tanks. */
    public static List<BlockPos> scanTankColumn(Level level, BlockPos pos) {
        List<BlockPos> tanks = new ArrayList<>();
        if (level == null || pos == null) {
            return tanks;
        }
        for (int y = -2; y <= 2; y++) {
            BlockPos check = pos.above(y);
            if (isTankBlock(level, check)) {
                tanks.add(check);
            }
        }
        return tanks;
    }

    /**
     * Read live physical state from a ChemMod {@code GasTankBlockEntity} at {@code pos}.
     * Returns {@link Optional#empty()} if the block is not a ChemMod gas tank or ChemMod is absent.
     */
    public static Optional<TankSnapshot> readTankSnapshot(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return Optional.empty();
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!isChemModGasTankEntity(be)) {
            return Optional.empty();
        }
        try {
            Object vessel = be.getClass().getMethod("vessel").invoke(be);
            if (vessel == null) {
                return Optional.empty();
            }
            return Optional.of(readClosedVesselSnapshot(vessel));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    /**
     * Read physical state directly from a ChemMod {@code ClosedVessel} instance via reflection.
     * Computes exact gas mass from {@code Σ (moles * molecule.molarMass() / 1000.0)}.
     */
    public static TankSnapshot readClosedVesselSnapshot(Object closedVessel) throws ReflectiveOperationException {
        Class<?> vc = closedVessel.getClass();
        double volumeM3 = ((Number) vc.getMethod("getVolumeCubicMeters").invoke(closedVessel)).doubleValue();
        double wallStrengthPa = ((Number) vc.getMethod("getWallStrengthPascals").invoke(closedVessel)).doubleValue();
        double pressurePa = ((Number) vc.getMethod("pressurePascals").invoke(closedVessel)).doubleValue();
        double tempK = ((Number) vc.getMethod("getTemperatureKelvin").invoke(closedVessel)).doubleValue();
        double totalMoles = ((Number) vc.getMethod("totalMoles").invoke(closedVessel)).doubleValue();
        boolean overPressure = pressurePa > wallStrengthPa;

        Map<String, Double> molesByFormula = new LinkedHashMap<>();
        double totalGasMassKg = 0.0;

        Object contentsObj = vc.getMethod("molecularContents").invoke(closedVessel);
        if (contentsObj instanceof Iterable<?> molecules) {
            for (Object mol : molecules) {
                if (mol == null) {
                    continue;
                }
                double moles = ((Number) vc.getMethod("molesOf", mol.getClass()).invoke(closedVessel, mol))
                        .doubleValue();
                if (moles <= 0.0) {
                    continue;
                }
                double molarMassGPerMol = ((Number) mol.getClass().getMethod("molarMass").invoke(mol)).doubleValue();
                String formula = String.valueOf(mol.getClass().getMethod("formula").invoke(mol));
                totalGasMassKg += moles * (molarMassGPerMol / 1_000.0);
                molesByFormula.merge(formula, moles, Double::sum);
            }
        }

        return new TankSnapshot(
                volumeM3,
                wallStrengthPa,
                pressurePa,
                tempK,
                totalMoles,
                totalGasMassKg,
                overPressure,
                Collections.unmodifiableMap(molesByFormula));
    }

    /**
     * Draw/vent {@code requestedMoles} proportionally from a ChemMod {@code GasTankBlockEntity}
     * at {@code pos}. Returns moles actually consumed, or {@code 0.0} if not a ChemMod tank.
     */
    public static double consumeMoles(Level level, BlockPos pos, double requestedMoles) {
        if (level == null || pos == null || !(requestedMoles > 0.0)) {
            return 0.0;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!isChemModGasTankEntity(be)) {
            return 0.0;
        }
        try {
            Object vessel = be.getClass().getMethod("vessel").invoke(be);
            if (vessel == null) {
                return 0.0;
            }
            double removed = ((Number) vessel.getClass().getMethod("ventMoles", double.class)
                    .invoke(vessel, requestedMoles)).doubleValue();
            if (removed > 0.0) {
                be.setChanged();
            }
            return removed;
        } catch (Throwable ignored) {
            return 0.0;
        }
    }

    private static boolean isChemModGasTankEntity(BlockEntity be) {
        if (be == null) {
            return false;
        }
        try {
            Class<?> tankClass = Class.forName(GAS_TANK_BE_CLASS);
            return tankClass.isInstance(be);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Immutable physical snapshot of a ChemMod gas tank / closed vessel. */
    public record TankSnapshot(
            double volumeCubicMeters,
            double wallStrengthPascals,
            double pressurePascals,
            double temperatureKelvin,
            double totalMoles,
            double gasMassKg,
            boolean overPressure,
            Map<String, Double> molesByFormula) {
        public double molesOfFormula(String formula) {
            return molesByFormula.getOrDefault(formula, 0.0);
        }
    }
}
