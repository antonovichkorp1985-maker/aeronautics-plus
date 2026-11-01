package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.AmbientComposition;
import dev.leeeonidys.aeronauticsplus.space.compile.BlockFace;
import dev.leeeonidys.aeronauticsplus.space.compile.GridPos;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockGrid;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockOccupant;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartCatalog;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartKind;
import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;

/**
 * Commanded pyro with propellant still in the booster. KSP staging, not a dry-only timer.
 * Not ChemMod air.
 * <p>Life support: cabin O2/CO2/H2O partial pressures are read from the live
 * GasField via {@link AmbientGasProvider} (ChemMod-backed when present). Without
 * ChemMod the documented ISA-1976 fallback supplies Earth sea-level composition
 * (21% O2, 78% N2, 0.04% CO2, 1% H2O) and {@link Isa1976} pressure at altitude.
 */
public final class CrewStageSlice {
    private CrewStageSlice() {
    }

    public record Result(double boosterPropellantKg, double upperPropellantKg, int upperStages) {
    }

    /** Ambient gas provider: ChemMod-backed when present, SolarSystem/ISA default otherwise. */
    private static final AmbientGasProvider GAS = ChemModIntegration.ambientGasProvider();

    /** O2 volume fraction at {@code altitudeMeters} on {@code bodyId}. */
    public static double o2Fraction(String bodyId, double altitudeMeters) {
        return GAS.composition(bodyId, altitudeMeters).o2;
    }

    /** CO2 volume fraction at {@code altitudeMeters} on {@code bodyId}. */
    public static double co2Fraction(String bodyId, double altitudeMeters) {
        return GAS.composition(bodyId, altitudeMeters).co2;
    }

    /** H2O volume fraction at {@code altitudeMeters} on {@code bodyId}. */
    public static double h2oFraction(String bodyId, double altitudeMeters) {
        return GAS.composition(bodyId, altitudeMeters).h2o;
    }

    /** Ambient pressure in pascals at {@code geopotentialMetres} via ISA-1976. */
    public static double pressurePascals(double geopotentialMetres) {
        return Isa1976.pressurePascals(geopotentialMetres);
    }

    /** O2 partial pressure in pascals at altitude. */
    public static double o2PartialPressurePascals(String bodyId, double altitudeMeters) {
        return o2Fraction(bodyId, altitudeMeters) * pressurePascals(altitudeMeters);
    }

    /** CO2 partial pressure in pascals at altitude. */
    public static double co2PartialPressurePascals(String bodyId, double altitudeMeters) {
        return co2Fraction(bodyId, altitudeMeters) * pressurePascals(altitudeMeters);
    }

    /** O2 consumption per person per hour, kg. NASA standard ~0.84 kg/day. */
    public static final double O2_CONSUMPTION_KG_PER_PERSON_HOUR = 0.035;

    /** CO2 production per person per hour, kg. NASA standard ~1.0 kg/day. */
    public static final double CO2_PRODUCTION_KG_PER_PERSON_HOUR = 0.042;

    /** H2O production per person per hour, kg (respiration + perspiration). */
    public static final double H2O_PRODUCTION_KG_PER_PERSON_HOUR = 0.058;

    /** Energy cost of CO2 -> O2 regeneration, Wh per kg O2 produced. */
    public static final double REGENERATION_ENERGY_WH_PER_KG_O2 = 500.0;

    /** Mass ratio: kg O2 produced per kg CO2 processed (Sabatier + electrolysis). */
    public static final double REGENERATION_O2_FROM_CO2_RATIO = 0.85;

    /** Result of CO2-to-O2 regeneration attempt. */
    public record RegenerationResult(double o2ProducedKg, double energyConsumedWh) {
    }

    /** Regenerate O2 from CO2 using available energy. Returns O2 produced and energy consumed. */
    public static RegenerationResult regenerateO2FromCo2(double co2Kg, double availableEnergyWh) {
        if (co2Kg <= 0.0 || availableEnergyWh <= 0.0) {
            return new RegenerationResult(0.0, 0.0);
        }
        double maxO2FromCo2 = co2Kg * REGENERATION_O2_FROM_CO2_RATIO;
        double energyLimitedO2 = availableEnergyWh / REGENERATION_ENERGY_WH_PER_KG_O2;
        double o2Produced = Math.min(maxO2FromCo2, energyLimitedO2);
        double energyConsumed = o2Produced * REGENERATION_ENERGY_WH_PER_KG_O2;
        return new RegenerationResult(o2Produced, energyConsumed);
    }

    /** Net O2 change per hour for crewCount with regeneratedO2Kg added. Positive = surplus. */
    public static double netO2ChangeKgPerHour(int crewCount, double regeneratedO2Kg) {
        double consumed = crewCount * O2_CONSUMPTION_KG_PER_PERSON_HOUR;
        return regeneratedO2Kg - consumed;
    }

    /** Crew life-support status. */
    private static final class CrewStatus {
        enum Level { HEALTHY, WARNING, UNCONSCIOUS, DEAD }
        final Level level;
        CrewStatus(Level level) { this.level = level; }
    }

    private static CrewStatus crew = new CrewStatus(CrewStatus.Level.WARNING);

    private static int deathCount = 0;

    /** Transition crew to WARNING state (life support advisory). */
    public static void giveWarning() {
        crew = new CrewStatus(CrewStatus.Level.WARNING);
    }

    /** Transition crew to UNCONSCIOUS state (oxygen deprivation). */
    public static void loseConsciousness() {
        crew = new CrewStatus(CrewStatus.Level.UNCONSCIOUS);
    }

    /** Transition crew to DEAD state. Increments death count. */
    public static void killCrewMember() {
        crew = new CrewStatus(CrewStatus.Level.DEAD);
        deathCount++;
    }

    /** Check if crew is alive. */
    public static boolean isAlive() {
        return crew.level != CrewStatus.Level.DEAD;
    }

    /** Check if crew is unconscious. */
    public static boolean isUnconscious() {
        return crew.level == CrewStatus.Level.UNCONSCIOUS;
    }

    /** Check if crew has received a warning. */
    public static boolean hasWarning() {
        return crew.level == CrewStatus.Level.WARNING;
    }

    /** Autopilot is limited when crew is not healthy (WARNING, UNCONSCIOUS, or DEAD). */
    public static boolean isAutopilotLimited() {
        return crew.level != CrewStatus.Level.HEALTHY;
    }

    /** Manual control is unavailable when crew is not healthy (WARNING, UNCONSCIOUS, or DEAD). */
    public static boolean isManualControlUnavailable() {
        return crew.level != CrewStatus.Level.HEALTHY;
    }

    /** Recover crew from WARNING or UNCONSCIOUS when O2 supplied. Returns true if state improved. */
    public static boolean giveOxygen() {
        if (crew.level == CrewStatus.Level.DEAD) return false;
        if (crew.level == CrewStatus.Level.UNCONSCIOUS) {
            crew = new CrewStatus(CrewStatus.Level.WARNING);
            return true;
        }
        if (crew.level == CrewStatus.Level.WARNING) {
            crew = new CrewStatus(CrewStatus.Level.HEALTHY);
            return true;
        }
        // Already healthy
        return true;
    }

    /** Current crew death count. */
    public static int deathCount() {
        return deathCount;
    }

    /** Reset crew state and death count (test support). */
    static void resetForTesting() {
        crew = new CrewStatus(CrewStatus.Level.WARNING);
        deathCount = 0;
    }

    /** Stage refusal penalty: thrust reduced when crew is WARNING. */
    public static double warningThrustPenaltyFraction() {
        if (crew.level == CrewStatus.Level.WARNING) return 0.1;
        if (crew.level == CrewStatus.Level.UNCONSCIOUS) return 0.3;
        return 0.0;
    }

    public static Result execute() {
        FlightLoop flown = FlightLoop.sit(twoStageOnPad()).liftoff();
        double live = flown.vessel().activeStage().propellantMassKg();
        if (!(live > 1.0)) {
            throw new IllegalStateException("Wet staging needs fuel in the booster, got " + live);
        }
        FlightSplit split = flown.firePyro();
        double booster = split.booster().vessel().livePropellantKg();
        double upper = split.continuing().vessel().livePropellantKg();
        if (!(booster > 1.0)) {
            throw new IllegalStateException("Commanded pyro must not dump booster fuel, got " + booster);
        }
        if (split.continuing().vessel().stages().size() != 1) {
            throw new IllegalStateException("Upper after a wet stage must be one stage");
        }
        if (hasKind(split.booster().flying(), VesselPartKind.CONTROLLER)) {
            throw new IllegalStateException("Seat stays on the upper");
        }
        if (!hasKind(split.continuing().flying(), VesselPartKind.CONTROLLER)) {
            throw new IllegalStateException("Upper keeps the seat");
        }
        return new Result(booster, upper, split.continuing().vessel().stages().size());
    }

    private static VesselBlockGrid twoStageOnPad() {
        return VesselBlockGrid.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), VesselPartCatalog.PAD, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 1, 0), VesselPartCatalog.ENGINE, BlockFace.DOWN),
                new VesselBlockOccupant(new GridPos(0, 2, 0), VesselPartCatalog.TANK, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 3, 0), VesselPartCatalog.SEPARATOR, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 4, 0), VesselPartCatalog.ENGINE, BlockFace.DOWN),
                new VesselBlockOccupant(new GridPos(0, 5, 0), VesselPartCatalog.TANK, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 6, 0), VesselPartCatalog.CONTROLLER, BlockFace.UP));
    }

    private static boolean hasKind(VesselBlockGrid grid, VesselPartKind kind) {
        for (VesselBlockOccupant occupant : grid.occupants()) {
            if (occupant.spec().kind() == kind) {
                return true;
            }
        }
        return false;
    }
}
