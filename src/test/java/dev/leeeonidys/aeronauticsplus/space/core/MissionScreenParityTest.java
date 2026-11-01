package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.compile.SpaceBodies;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockCompiler;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselCompileSlice;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 4A.2: the mission screen renders {@link MissionPlan#describe()} and the
 * flown result from {@link MissionExecutor}. The screen itself is not headless-renderable,
 * so this test covers the data the screen displays: plan text and executor output.
 */
class MissionScreenParityTest {

    @Test
    void missionPlanDescribeRendersAllEvents() {
        MissionPlan plan = new MissionPlan("raise-then-stage", java.util.List.of(
                MissionEvent.burn("booster-kick", 4.0, BurnAim.ENGINE),
                MissionEvent.separate("drop-booster"),
                MissionEvent.coast("coast-thirty", 30.0),
                MissionEvent.burn("upper-prograde", 3.0, BurnAim.PROGRADE)));

        String text = plan.describe();
        assertTrue(text.contains("BURN booster-kick t=4.0s aim=ENGINE"), text);
        assertTrue(text.contains("SEPARATE drop-booster"), text);
        assertTrue(text.contains("COAST coast-thirty t=30.0s"), text);
        assertTrue(text.contains("BURN upper-prograde t=3.0s aim=PROGRADE"), text);
    }

    @Test
    void missionExecutorFliesReferenceStack() {
        VesselCompilation compilation = VesselBlockCompiler.compile(VesselCompileSlice.twoStageStack()).analyze();
        assertFalse(compilation.diagnostics().stream()
                        .anyMatch(d -> d.severity() == VesselDiagnostic.Severity.ERROR),
                "reference stack must compile without errors:\n" + compilation.diagnosticText());

        VesselState initial = compilation.toVesselState("mission-screen", SpaceBodies.parkingOrbit());
        MissionPlan plan = new MissionPlan("raise-then-stage", java.util.List.of(
                MissionEvent.burn("booster-kick", 4.0, BurnAim.ENGINE),
                MissionEvent.separate("drop-booster"),
                MissionEvent.coast("coast-thirty", 30.0),
                MissionEvent.burn("upper-prograde", 3.0, BurnAim.PROGRADE)));

        VesselState flown = MissionExecutor.execute(initial, plan);
        assertEquals(1, flown.stages().size(), "must drop the booster and keep the upper stage");
        assertTrue(flown.orbit().epochSeconds() > 32.0, "coast and burns must advance epoch");
        double speedBefore = initial.orbit().velocityMetersPerSecond().magnitude();
        assertTrue(flown.orbit().velocityMetersPerSecond().magnitude() > speedBefore,
                "prograde map must raise inertial speed");
        assertTrue(flown.orbit().specificOrbitalEnergy() > initial.orbit().specificOrbitalEnergy(),
                "mission map must raise specific orbital energy");
        assertTrue(flown.totalMassKg() < initial.totalMassKg() - 1.0,
                "mission burns and staging must drop mass");
    }
}
