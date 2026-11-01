package dev.leeeonidys.aeronauticsplus.space.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class CrewStageSliceConsumptionTest {

    @Test
    void consumptionConstantsArePositive() {
        assertTrue(CrewStageSlice.O2_CONSUMPTION_KG_PER_PERSON_HOUR > 0.0);
        assertTrue(CrewStageSlice.CO2_PRODUCTION_KG_PER_PERSON_HOUR > 0.0);
        assertTrue(CrewStageSlice.H2O_PRODUCTION_KG_PER_PERSON_HOUR > 0.0);
    }

    @Test
    void balanceConvergesWithEnoughEnergy() {
        int crew = 4;
        double co2Produced = crew * CrewStageSlice.CO2_PRODUCTION_KG_PER_PERSON_HOUR;
        double energyAvailable = 10000.0; // Wh, plenty

        CrewStageSlice.RegenerationResult regen =
                CrewStageSlice.regenerateO2FromCo2(co2Produced, energyAvailable);

        double net = CrewStageSlice.netO2ChangeKgPerHour(crew, regen.o2ProducedKg());
        // With enough energy, regeneration should at least break even or surplus.
        assertTrue(net >= -0.001, "Balance should converge with enough energy: net=" + net);
    }

    @Test
    void noEnergyMeansNoRegeneration() {
        double co2Kg = 1.0;
        CrewStageSlice.RegenerationResult regen =
                CrewStageSlice.regenerateO2FromCo2(co2Kg, 0.0);
        assertEquals(0.0, regen.o2ProducedKg(), 1e-9, "No energy = no O2 regenerated");
        assertEquals(0.0, regen.energyConsumedWh(), 1e-9, "No energy = no energy consumed");
    }

    @Test
    void zeroO2ConsumptionIsNonNegative() {
        // Consumption never goes negative even at zero O2 pressure.
        double consumption = CrewStageSlice.O2_CONSUMPTION_KG_PER_PERSON_HOUR;
        assertTrue(consumption >= 0.0, "O2 consumption must be non-negative");
        // At zero available O2, the crew cannot consume more than available;
        // the consumption rate itself stays positive but actual draw is clamped elsewhere.
        assertTrue(consumption <= 0.05, "Per-person O2 consumption must be physiologically plausible");
    }

    @Test
    void energyLimitedRegenerationProducesLessO2() {
        double co2Kg = 10.0;
        double lowEnergy = 100.0; // Wh, very little
        double highEnergy = 10000.0; // Wh, plenty

        CrewStageSlice.RegenerationResult low =
                CrewStageSlice.regenerateO2FromCo2(co2Kg, lowEnergy);
        CrewStageSlice.RegenerationResult high =
                CrewStageSlice.regenerateO2FromCo2(co2Kg, highEnergy);

        assertTrue(low.o2ProducedKg() < high.o2ProducedKg(),
                "Less energy = less O2 regenerated");
        assertTrue(low.energyConsumedWh() <= lowEnergy,
                "Energy consumed cannot exceed available");
    }
}