package dev.leeeonidys.aeronauticsplus.space.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CrewStageSliceAutopilotTest {

    @BeforeEach
    void resetCrew() {
        CrewStageSlice.giveWarning();
    }

    @Test
    void autopilotLimitedWhenNoCrew() {
        assertTrue(CrewStageSlice.isAutopilotLimited(), "autopilot must be limited with no crew");
        assertTrue(CrewStageSlice.isManualControlUnavailable(), "manual control must be unavailable with no crew");
    }

    @Test
    void autopilotUnlimitedWhenCrewAlive() {
        CrewStageSlice.giveOxygen(); // recover from initial WARNING to alive
        assertFalse(CrewStageSlice.isAutopilotLimited(), "autopilot must not be limited with live crew");
        assertFalse(CrewStageSlice.isManualControlUnavailable(), "manual control must be available with live crew");
    }

    @Test
    void manualControlUnavailableWhenUnconscious() {
        CrewStageSlice.loseConsciousness();
        assertTrue(CrewStageSlice.isManualControlUnavailable(), "manual control must be unavailable when unconscious");
        assertTrue(CrewStageSlice.isAutopilotLimited(), "autopilot must be limited when unconscious");
    }

    @Test
    void blockingThenUnblockingUponCrewBoarding() {
        // Start with no crew: both limited
        assertTrue(CrewStageSlice.isAutopilotLimited());
        assertTrue(CrewStageSlice.isManualControlUnavailable());

        // Crew boards and O2 is supplied - state clears
        CrewStageSlice.giveOxygen();
        assertFalse(CrewStageSlice.isAutopilotLimited(), "autopilot must be unblocked after crew boards + O2");
        assertFalse(CrewStageSlice.isManualControlUnavailable(), "manual control must be unblocked after crew boards + O2");

        // If crew dies again, both become limited
        CrewStageSlice.killCrewMember();
        assertTrue(CrewStageSlice.isAutopilotLimited(), "autopilot must be limited after crew dies");
        assertTrue(CrewStageSlice.isManualControlUnavailable(), "manual control must be unavailable after crew dies");
    }
}