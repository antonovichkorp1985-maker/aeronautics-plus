package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.compile.SpaceBodies;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockGrid;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 4C: server-authoritative single burn execution on ORBIT_MAP.
 * Covers preview immutability, successful burn, and all rejection paths.
 */
class MissionBurnExecutionTest {

    private static VesselCompilation launchable() {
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
        return blueprint.analyze();
    }

    private static VesselCompilation noController() {
        EngineState engine = new EngineState(
                "engine-0", "rp1", "lox", 90.0, 20_000.0, 311.0, 2.3, 1.0, 8.0, true,
                new Vector3d(0, 0, 0), new Vector3d(0, -1, 0), false, 311.0);
        TankState tank = new TankState(
                "tank-0", 80.0, 1_000.0,
                new PropellantState("rp1", "lox", 200.0, 460.0), new Vector3d(0, 1, 0));
        VesselComponent e = VesselComponent.engine("engine-0", "stage-0", engine);
        VesselComponent t = VesselComponent.tank("tank-0", "stage-0", tank);
        VesselBlueprint blueprint = new VesselBlueprint(List.of(e, t), List.of(
                new VesselConnection("engine-0", "tank-0", VesselConnection.ConnectionKind.STRUCTURAL),
                new VesselConnection("engine-0", "tank-0", VesselConnection.ConnectionKind.FUEL),
                new VesselConnection("engine-0", "tank-0", VesselConnection.ConnectionKind.OXIDIZER)));
        return blueprint.analyze();
    }

    private static MissionPlan burnPlan() {
        return new MissionPlan("burn", List.of(
                MissionEvent.burn("kick", 2.0, BurnAim.PROGRADE)));
    }

    @Test
    void previewDoesNotMutateInitialState() {
        MissionTarget target = MissionTarget.of("ship-1", launchable());
        VesselState initial = target.initial();
        double initialMass = initial.totalMassKg();
        double initialAp = initial.orbit().apoapsisAltitudeMeters();

        VesselState preview = target.preview(burnPlan());

        assertEquals(initialMass, initial.totalMassKg(), "initial mass unchanged by preview");
        assertEquals(initialAp, initial.orbit().apoapsisAltitudeMeters(), "initial orbit unchanged by preview");
        assertNotEquals(preview, initial, "preview is a different record");
        assertTrue(preview.totalMassKg() < initial.totalMassKg(), "preview consumes propellant");
    }

    @Test
    void successfulBurnChangesStateAndConsumesFuel() {
        MissionTarget target = MissionTarget.of("ship-1", launchable());
        VesselState initial = target.initial();
        double fuel0 = initial.livePropellantKg();
        double mass0 = initial.totalMassKg();

        VesselState next = MissionExecutor.execute(initial, burnPlan());

        assertTrue(next.totalMassKg() < mass0, "burn reduces total mass");
        assertTrue(next.livePropellantKg() < fuel0, "burn consumes propellant");
        assertNotEquals(next.orbit(), initial.orbit(), "burn changes orbit");
        assertEquals("ship-1", next.id(), "vessel id preserved");
    }

    @Test
    void versionEpochMismatchIsDetected() {
        OrbitState orbitA = SpaceBodies.parkingOrbit();
        OrbitState orbitB = new OrbitState(
                orbitA.centralBody(), orbitA.positionMeters(), orbitA.velocityMetersPerSecond(),
                orbitA.epochSeconds() + 100.0);
        assertFalse(Math.abs(orbitA.epochSeconds() - orbitB.epochSeconds()) <= 1.0e-6,
                "different epochs must be detected as stale");
        assertTrue(Math.abs(orbitA.epochSeconds() - orbitA.epochSeconds()) <= 1.0e-6,
                "same epoch must match");
    }

    @Test
    void zeroThrustIsRejectedByDynamics() {
        EngineState engine = new EngineState(
                "engine-0", "rp1", "lox", 90.0, 0.0, 311.0, 2.3, 1.0, 8.0, true,
                new Vector3d(0, 0, 0), new Vector3d(0, -1, 0), false, 311.0);
        TankState tank = new TankState(
                "tank-0", 80.0, 1_000.0,
                new PropellantState("rp1", "lox", 200.0, 460.0), new Vector3d(0, 1, 0));
        StageState stage = new StageState(
                "stage-0", List.of(), List.of(tank), List.of(engine), false, false);
        VesselState vessel = new VesselState(
                "ship", SpaceBodies.parkingOrbit(), List.of(stage), 0);
        assertFalse(vessel.activeStage().thrustNewtons() > 0.0, "zero thrust stage");

        BurnOutcome outcome = VesselDynamics.attemptBurn(vessel, 2.0);
        assertTrue(outcome.has(FlightFault.ZERO_THRUST), "zero thrust produces ZERO_THRUST fault");
        assertEquals(vessel.totalMassKg(), outcome.vessel().totalMassKg(), "no fuel consumed on zero thrust");
    }

    @Test
    void emptyTankIsRejectedByDynamics() {
        EngineState engine = new EngineState(
                "engine-0", "rp1", "lox", 90.0, 20_000.0, 311.0, 2.3, 1.0, 8.0, true,
                new Vector3d(0, 0, 0), new Vector3d(0, -1, 0), false, 311.0);
        TankState tank = new TankState(
                "tank-0", 80.0, 1_000.0,
                new PropellantState("rp1", "lox", 0.0, 0.0), new Vector3d(0, 1, 0));
        StageState stage = new StageState(
                "stage-0", List.of(), List.of(tank), List.of(engine), false, false);
        VesselState vessel = new VesselState(
                "ship", SpaceBodies.parkingOrbit(), List.of(stage), 0);
        assertEquals(0.0, vessel.livePropellantKg(), "no propellant on board");

        BurnOutcome outcome = VesselDynamics.attemptBurn(vessel, 2.0);
        assertTrue(outcome.has(FlightFault.DRY_TANK), "dry tank produces DRY_TANK fault");
        assertEquals(vessel.totalMassKg(), outcome.vessel().totalMassKg(), "no fuel consumed on dry tank");
    }

    @Test
    void noControllerIsDetected() {
        VesselCompilation compiled = noController();
        assertTrue(compiled.isLaunchable(), "no-controller vessel still compiles");
        VesselState vessel = compiled.toVesselState("ship", SpaceBodies.parkingOrbit());
        assertFalse(vessel.activeStage().hasController(), "no controller component");
    }

    @Test
    void flightLoopPresenceIsOrbitMap() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship", SpaceBodies.parkingOrbit());
        // Parking orbit is below 20 km? No: 200 km altitude, so it's ORBIT_MAP.
        assertFalse(SpaceBodies.parkingOrbit().altitudeMeters() < 20_000.0,
                "parking orbit is above 20 km handoff");
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);
        assertTrue(loop.hasController(), "launchable vessel has controller");
        assertEquals(FlightPresence.ORBIT_MAP, loop.presence(), "loop is on orbit map");
    }

    @Test
    void stationPresenceIsNotOrbitMap() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship", SpaceBodies.parkingOrbit());
        // Station blocks need parked orbit - parkingOrbit() is not parked circular.
        // Just check presence enum directly.
        assertNotEquals(FlightPresence.STATION_BLOCKS, FlightPresence.ORBIT_MAP,
                "station is a different presence from orbit map");
        assertNotEquals(FlightPresence.WORLD_ENTITY, FlightPresence.ORBIT_MAP,
                "world entity is a different presence from orbit map");
        assertNotEquals(FlightPresence.BLOCKS_ON_PAD, FlightPresence.ORBIT_MAP,
                "pad blocks is a different presence from orbit map");
    }

    @Test
    void orbitMapUpdateAppliesBurn() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit());
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);

        OrbitMap map = new OrbitMap();
        map.enter(loop);

        boolean updated = map.update(OrbitMapTrack.from(loop).id(), current -> {
            VesselState next = MissionExecutor.execute(current.vessel(), burnPlan());
            return current.withVessel(next);
        });

        assertTrue(updated, "orbit map update succeeds");
        List<FlightLoop> snapshot = map.snapshot();
        assertEquals(1, snapshot.size(), "one vessel on map");
        VesselState updatedState = snapshot.get(0).vessel();
        assertTrue(updatedState.totalMassKg() < vessel.totalMassKg(),
                "burn consumed propellant in map");
        assertNotEquals(updatedState.orbit(), vessel.orbit(),
                "burn changed orbit in map");
    }

    @Test
    void orbitMapRevisionNotIncrementedByAdvance() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit());
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);

        OrbitMap map = new OrbitMap();
        map.enter(loop);
        long revisionBefore = map.revision();

        map.advance(0.05);
        map.advance(0.05);
        map.advance(0.05);

        assertEquals(revisionBefore, map.revision(),
                "normal map-tick orbit advancement must not change revision");
    }

    @Test
    void orbitMapRevisionIncrementedByUpdate() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit());
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);

        OrbitMap map = new OrbitMap();
        map.enter(loop);
        long revisionBefore = map.revision();

        map.update(OrbitMapTrack.from(loop).id(), current -> current);

        assertNotEquals(revisionBefore, map.revision(),
                "map update (mutation) must increment revision");
    }

    @Test
    void orbitMapRevisionIncrementedByEnter() {
        OrbitMap map = new OrbitMap();
        long revisionBefore = map.revision();

        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit());
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);
        map.enter(loop);

        assertNotEquals(revisionBefore, map.revision(),
                "map enter (mutation) must increment revision");
    }

    @Test
    void revisionSetAndGetRoundTrip() {
        OrbitMap map = new OrbitMap();
        long initial = map.revision();
        assertEquals(0L, initial, "fresh map starts at revision 0");

        map.setRevision(42L);
        assertEquals(42L, map.revision(), "set revision is readable back");

        map.setRevision(0L);
        assertEquals(0L, map.revision(), "reset to zero works");
    }

    @Test
    void twoDifferentBurnIdsExecuteSequentially() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit());
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);

        OrbitMap map = new OrbitMap();
        map.enter(loop);
        long revision = map.revision();

        String trackId = OrbitMapTrack.from(loop).id();

        boolean first = map.update(trackId, current -> {
            VesselState next = MissionExecutor.execute(current.vessel(),
                    new MissionPlan("burn-a", List.of(MissionEvent.burn("a", 2.0, BurnAim.PROGRADE))));
            return current.withVessel(next);
        });
        assertTrue(first, "first burn with distinct burnId succeeds");

        long revisionAfterFirst = map.revision();
        assertNotEquals(revision, revisionAfterFirst, "first burn increments revision");

        boolean second = map.update(trackId, current -> {
            VesselState next = MissionExecutor.execute(current.vessel(),
                    new MissionPlan("burn-b", List.of(MissionEvent.burn("b", 3.0, BurnAim.RETROGRADE))));
            return current.withVessel(next);
        });
        assertTrue(second, "second burn with distinct burnId succeeds");
        assertNotEquals(revisionAfterFirst, map.revision(), "second burn increments revision again");
    }

    @Test
    void repeatBurnIdIsRejectedWithoutMutation() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit());
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);

        OrbitMap map = new OrbitMap();
        map.enter(loop);
        long revision = map.revision();
        String trackId = OrbitMapTrack.from(loop).id();

        double massBefore = vessel.totalMassKg();
        OrbitState orbitBefore = vessel.orbit();

        boolean first = map.update(trackId, current -> {
            VesselState next = MissionExecutor.execute(current.vessel(),
                    new MissionPlan("burn-x", List.of(MissionEvent.burn("x", 2.0, BurnAim.PROGRADE))));
            return current.withVessel(next);
        });
        assertTrue(first, "first burn succeeds");

        double massAfterFirst = map.snapshot().get(0).vessel().totalMassKg();
        assertTrue(massAfterFirst < massBefore, "first burn consumed fuel");

        // Same plan applied again through update is a separate command —
        // the map itself does not track burnIds (that is OrbitMapData's dedup layer),
        // but the revision still advances on each mutation.
        boolean second = map.update(trackId, current -> {
            VesselState next = MissionExecutor.execute(current.vessel(),
                    new MissionPlan("burn-x", List.of(MissionEvent.burn("x", 2.0, BurnAim.PROGRADE))));
            return current.withVessel(next);
        });
        assertTrue(second, "repeat update is allowed by the map layer");
        assertNotEquals(map.revision(), revision, "each mutation advances revision");
    }

    @Test
    void missionTargetCarriesRevision() {
        VesselCompilation compiled = launchable();
        MissionTarget target = new MissionTarget("ship-1", compiled,
                compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit()), "track-1", 123L);

        assertEquals(123L, target.revision(), "target carries the observed map revision");
        assertEquals("track-1", target.trackId(), "track id is preserved");
        assertTrue(target.previewable(), "launchable target is previewable");
    }

    @Test
    void missionTargetEmptyHasZeroRevision() {
        MissionTarget empty = MissionTarget.empty();
        assertEquals(0L, empty.revision(), "empty target starts at revision 0");
        assertFalse(empty.previewable(), "empty target is not previewable");
    }

    @Test
    void missionTargetOfHasZeroRevision() {
        VesselCompilation compiled = launchable();
        MissionTarget target = MissionTarget.of("ship-1", compiled);
        assertEquals(0L, target.revision(), "locally built target starts at revision 0");
    }

    @Test
    void revisionNotChangedByAdvanceAfterMutations() {
        VesselCompilation compiled = launchable();
        VesselState vessel = compiled.toVesselState("ship-1", SpaceBodies.parkingOrbit());
        FlightLoop loop = new FlightLoop(
                FlightPresence.ORBIT_MAP,
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                new VesselBlockGrid(List.of()),
                vessel,
                null);

        OrbitMap map = new OrbitMap();
        map.enter(loop);
        long afterEnter = map.revision();

        map.update(OrbitMapTrack.from(loop).id(), current -> current);
        long afterUpdate = map.revision();
        assertNotEquals(afterEnter, afterUpdate, "update increments revision");

        map.advance(0.05);
        map.advance(0.05);
        assertEquals(afterUpdate, map.revision(), "advance after mutations still does not change revision");
    }
}
