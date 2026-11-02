package dev.leeeonidys.aeronauticsplus.space.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stage 4B: mission screen binds a real selected vessel; Run previews an immutable copy. */
class MissionTargetPreviewTest {

    private static VesselCompilation launchable() {
        EngineState engine = new EngineState(
                "engine-0", "rp1", "lox", 90.0, 20_000.0, 311.0, 2.3, 1.0, 8.0, true,
                new Vector3d(0, 0, 0), new Vector3d(0, -1, 0));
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

    private static VesselCompilation notLaunchable() {
        EngineState engine = new EngineState(
                "engine-0", "rp1", "lox", 90.0, 20_000.0, 311.0, 2.3, 1.0, 8.0, true,
                new Vector3d(0, 0, 0), new Vector3d(0, -1, 0));
        return new VesselBlueprint(
                List.of(VesselComponent.engine("engine-0", "stage-0", engine)), List.of()).analyze();
    }

    private static MissionPlan plan() {
        return new MissionPlan("circularise", List.of(
                MissionEvent.burn("kick", 2.0, BurnAim.PROGRADE)));
    }

    @Test
    void emptySelectionIsNotPreviewableAndNotBlocked() {
        MissionTarget empty = MissionTarget.empty();
        assertFalse(empty.previewable(), "no vessel means no preview");
        assertFalse(empty.blocked(), "no vessel selected is not a blocked build");
        assertThrows(IllegalStateException.class, () -> empty.preview(plan()),
                "preview without a vessel must fail loudly");
    }

    @Test
    void launchableVesselIsSelectedForPreview() {
        MissionTarget target = MissionTarget.of("ship-42", launchable());
        assertTrue(target.previewable(), "launchable vessel must be previewable");
        assertFalse(target.blocked());
        assertEquals("ship-42", target.vesselId(), "stable id is passed through");
        assertEquals("ship-42", target.initial().id());
        // of() compiles on the canonical parking orbit, never on a live orbit.
        assertEquals(200_000.0, target.initial().orbit().altitudeMeters(), 1.0e-6);
    }

    @Test
    void blankIdFallsBackToVesselLabel() {
        MissionTarget target = MissionTarget.of("  ", launchable());
        assertEquals("vessel", target.vesselId(), "blank id must not stay blank");
    }

    @Test
    void nonLaunchableSelectionBlocksPreview() {
        MissionTarget target = MissionTarget.of("dead-ship", notLaunchable());
        assertFalse(target.previewable(), "not-launchable vessel must not run");
        assertTrue(target.blocked(), "a selected broken vessel is a blocked state");
        assertThrows(IllegalStateException.class, () -> target.preview(plan()),
                "blocked preview must not execute");
    }

    @Test
    void previewDoesNotChangeTheInitialState() {
        MissionTarget target = MissionTarget.of("ship-42", launchable());
        VesselState initial = target.initial();
        VesselState preview = target.preview(plan());

        assertTrue(preview.totalMassKg() < initial.totalMassKg(),
                "burning propellant must drop mass");
        assertFalse(preview == initial, "preview must be a new immutable copy");
        assertTrue(initial.totalMassKg() > 0.0, "initial mass stays with the live target");
        assertFalse(preview.orbit() == initial.orbit(),
                "preview orbit must be a new record, never the live one");
    }
}
