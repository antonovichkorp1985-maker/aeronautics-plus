package dev.leeeonidys.aeronauticsplus.space.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CrewStageSliceRefusalTest {

    @BeforeEach
    void resetCrew() {
        CrewStageSlice.resetForTesting();
    }

    @Test
    void warningTransitionsToUnconscious() {
        CrewStageSlice.giveWarning();
        assertTrue(CrewStageSlice.hasWarning(), "crew must be in WARNING state");

        CrewStageSlice.loseConsciousness();
        assertTrue(CrewStageSlice.isUnconscious(), "crew must transition to UNCONSCIOUS");
        assertFalse(CrewStageSlice.hasWarning(), "WARNING must be cleared");
    }

    @Test
    void oxygenRecoveryFromUnconscious() {
        CrewStageSlice.loseConsciousness();
        assertTrue(CrewStageSlice.isUnconscious(), "must start unconscious");

        boolean recovered = CrewStageSlice.giveOxygen();
        assertTrue(recovered, "recovery from unconscious must succeed");
        assertFalse(CrewStageSlice.isUnconscious(), "crew must no longer be unconscious");
        assertTrue(CrewStageSlice.hasWarning() || CrewStageSlice.isAlive(), "crew must recover to WARNING or alive");
    }

    @Test
    void deathCountIncreasesOnKillAndDoesNotResetOnRecovery() {
        CrewStageSlice.killCrewMember();
        assertEquals(1, CrewStageSlice.deathCount(), "death count must be 1 after one kill");

        // Recovery does not reset death count
        CrewStageSlice.giveOxygen();
        assertEquals(1, CrewStageSlice.deathCount(), "death count must stay 1 after recovery");
    }

    @Test
    void cannotRecoverDeadCrew() {
        CrewStageSlice.killCrewMember();
        assertFalse(CrewStageSlice.isAlive(), "crew must be dead");
        boolean recovered = CrewStageSlice.giveOxygen();
        assertFalse(recovered, "cannot recover dead crew");
    }

    @Test
    void warningThrustPenalty() {
        CrewStageSlice.giveWarning();
        double penalty = CrewStageSlice.warningThrustPenaltyFraction();
        assertTrue(penalty == 0.1, "WARNING must have 0.1 thrust penalty, got " + penalty);

        CrewStageSlice.loseConsciousness();
        double penalty2 = CrewStageSlice.warningThrustPenaltyFraction();
        assertTrue(penalty2 == 0.3, "UNCONSCIOUS must have 0.3 thrust penalty, got " + penalty2);
    }

    @Test
    void normalOperationNoPenalty() {
        // Crew starts at WARNING by default; must giveOxygen to clear it
        CrewStageSlice.giveOxygen();
        double penalty = CrewStageSlice.warningThrustPenaltyFraction();
        assertTrue(penalty == 0.0, "healthy crew must have 0 thrust penalty, got " + penalty);
    }
}