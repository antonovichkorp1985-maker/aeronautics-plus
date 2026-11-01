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
