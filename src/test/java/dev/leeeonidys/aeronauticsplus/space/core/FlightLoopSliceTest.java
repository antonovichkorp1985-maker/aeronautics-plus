package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.compile.BlockFace;
import dev.leeeonidys.aeronauticsplus.space.compile.GridPos;
import dev.leeeonidys.aeronauticsplus.space.compile.SpaceBodies;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockGrid;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockOccupant;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 4A/4B: pad liftoff slice.
 * Covers FlightLoop liftoff() transition: blocks on pad become world entity,
 * pad stays on ground, airframe separates from pad.
 * VesselState is built from a blueprint (as in MissionBurnExecutionTest) to avoid
 * grid-to-blueprint port-matching complexity in this slice test.
 */
class FlightLoopSliceTest {

    private static VesselBlockGrid stackedGrid() {
        return new VesselBlockGrid(List.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), VesselPartCatalog.CONTROLLER, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 1, 0), VesselPartCatalog.ENGINE, BlockFace.UP)
        ));
    }

    private static VesselBlockGrid padGrid() {
        return new VesselBlockGrid(List.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), VesselPartCatalog.PAD, BlockFace.NORTH)
        ));
    }

    private static VesselState launchableVessel() {
        EngineState engine = new EngineState(
                "engine-0", "rp1", "lox", 90.0, 20_000.0, 311.0, 2.3, 1.0, 8.0, true,
                new Vector3d(0, 0, 0), new Vector3d(0, -1, 0), false, 311.0);
        TankState tank = new TankState(
                "tank-0", 80.0, 1_000.0,
                new PropellantState("rp1", "lox", 200.0, 460.0), new Vector3d(0, 1, 0));
        VesselComponent ctrl = VesselComponent.structure("ctrl-0", "stage-0",
                VesselComponent.ComponentKind.CONTROLLER, 50.0);
        VesselComponent e = VesselComponent.engine("engine-0", "stage-0", engine);
        VesselComponent t = VesselComponent.tank("tank-0", "stage-0", tank);
        VesselBlueprint blueprint = new VesselBlueprint(List.of(ctrl, e, t), List.of(
                new VesselConnection("ctrl-0", "tank-0", VesselConnection.ConnectionKind.STRUCTURAL),
                new VesselConnection("engine-0", "tank-0", VesselConnection.ConnectionKind.STRUCTURAL),
                new VesselConnection("engine-0", "tank-0", VesselConnection.ConnectionKind.FUEL),
                new VesselConnection("engine-0", "tank-0", VesselConnection.ConnectionKind.OXIDIZER)));
        return blueprint.analyze().toVesselState("test-ship", SpaceBodies.pad());
    }

    @Test
    void liftoffMovesToWorldEntity() {
        VesselState vessel = launchableVessel();
        FlightLoop loop = new FlightLoop(
                FlightPresence.BLOCKS_ON_PAD,
                stackedGrid(),
                padGrid(),
                new VesselBlockGrid(List.of()),
                vessel,
                null);
        assertEquals(FlightPresence.BLOCKS_ON_PAD, loop.presence());
        assertFalse(loop.padLeft().isEmpty(), "pad remains on ground");
        assertTrue(loop.flying().isEmpty(), "nothing flying yet");

        FlightLoop airborne = loop.liftoff();
        assertEquals(FlightPresence.WORLD_ENTITY, airborne.presence(),
                "liftoff transitions to world entity");
        assertFalse(airborne.padLeft().isEmpty(), "pad stays on ground after liftoff");
        assertFalse(airborne.flying().isEmpty(), "airframe leaves pad on liftoff");
    }

    @Test
    void liftoffRejectedWithoutPad() {
        VesselState vessel = launchableVessel();
        FlightLoop noPad = new FlightLoop(
                FlightPresence.BLOCKS_ON_PAD,
                stackedGrid(),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);
        assertThrows(IllegalStateException.class, noPad::liftoff,
                "liftoff needs a pad block");
    }

    @Test
    void liftoffRejectedFromNonPadPresence() {
        VesselState vessel = launchableVessel();
        VesselState orbitVessel = vessel.withOrbit(SpaceBodies.parkingOrbit());
        FlightLoop mapLoop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                stackedGrid(),
                padGrid(),
                new VesselBlockGrid(List.of()),
                orbitVessel,
                null);
        assertThrows(IllegalStateException.class, mapLoop::liftoff,
                "liftoff starts from blocks on pad only");
    }

    @Test
    void liftoffRejectedWithEmptyAirframe() {
        VesselState vessel = launchableVessel();
        FlightLoop onlyPad = new FlightLoop(
                FlightPresence.BLOCKS_ON_PAD,
                padGrid(),
                padGrid(),
                new VesselBlockGrid(List.of()),
                vessel,
                null);
        assertThrows(IllegalStateException.class, onlyPad::liftoff,
                "nothing to fly if stack is only pad");
    }
}
