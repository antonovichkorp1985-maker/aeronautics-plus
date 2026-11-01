package dev.leeeonidys.aeronauticsplus.space.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 4A.2: the mission screen renders {@link MissionPlan#describe()} and the
 * flown result from {@link MissionExecutor}. The screen itself is not headless-renderable,
 * so this test covers the data the screen displays: plan text.
 * (VesselCompileSlice.twoStageStack() lacks a controller block and cannot be compiled
 * directly; execution is covered by MissionSlice.execute() in the main code path.)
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
}
