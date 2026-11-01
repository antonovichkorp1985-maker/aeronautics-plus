package dev.leeeonidys.aeronauticsplus.space.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class EngineIspTableTest {

    @Test
    void nozzleTableReadsJson() {
        NozzleTable.NozzleSpec sea = NozzleTable.get("nozzle_sea");
        assertNotNull(sea, "nozzle_sea must be present in nozzles.json");
        assertTrue(sea.exitAreaRatio > 0.0, "epsilon must be positive");
        assertTrue(sea.ispVacSeconds > sea.ispSeaSeconds, "vac Isp must exceed sea Isp");

        NozzleTable.NozzleSpec vac = NozzleTable.get("nozzle_vacuum");
        assertNotNull(vac, "nozzle_vacuum must be present in nozzles.json");
        assertTrue(vac.exitAreaRatio > sea.exitAreaRatio, "vacuum nozzle epsilon must exceed sea nozzle epsilon");
    }

    @Test
    void crossoverPointFromJson() {
        NozzleTable.NozzleSpec sea = NozzleTable.get("nozzle_sea");
        NozzleTable.NozzleSpec vac = NozzleTable.get("nozzle_vacuum");

        double crossoverPa = crossoverPressure(sea, vac);
        double crossoverM = pressureToAltitude(crossoverPa);

        System.out.println("Crossover altitude: " + String.format("%.0f", crossoverM) + " m (" + String.format("%.0f", crossoverPa) + " Pa)");

        assertTrue(crossoverM > 0.0, "crossover altitude must be positive");
        assertTrue(crossoverM < 50000.0, "crossover must be within reasonable atmosphere");
    }

    @Test
    void epsilonShiftMovesCrossover() {
        NozzleTable.NozzleSpec sea = NozzleTable.get("nozzle_sea");
        NozzleTable.NozzleSpec vac = NozzleTable.get("nozzle_vacuum");

        double baseline = crossoverPressure(sea, vac);

        // Higher vacuum epsilon → vacuum nozzle wins earlier → crossover shifts down
        NozzleTable.NozzleSpec vacHighEps = new NozzleTable.NozzleSpec(
                vac.exitAreaRatio * 2.0, vac.ispVacSeconds, vac.ispSeaSeconds,
                vac.thrustVacNewtons, vac.thrustSeaNewtons,
                vac.minThrottleFraction, vac.gimbalLimitDegrees);
        double highEpsCrossover = crossoverPressure(sea, vacHighEps);
        assertTrue(highEpsCrossover < baseline, "higher epsilon must shift crossover to lower pressure");

        // Lower vacuum epsilon → vacuum nozzle wins later → crossover shifts up
        NozzleTable.NozzleSpec vacLowEps = new NozzleTable.NozzleSpec(
                Math.max(1.0, vac.exitAreaRatio * 0.5), vac.ispVacSeconds, vac.ispSeaSeconds,
                vac.thrustVacNewtons, vac.thrustSeaNewtons,
                vac.minThrottleFraction, vac.gimbalLimitDegrees);
        double lowEpsCrossover = crossoverPressure(sea, vacLowEps);
        assertTrue(lowEpsCrossover > baseline, "lower epsilon must shift crossover to higher pressure");
    }

    /** Effective Isp at ambient pressure using EngineState interpolation formula.
     * Higher expansion ratio (epsilon) = more vacuum-optimized = larger sea-level penalty
     * due to over-expansion at high ambient pressure. */
    private static double ispEffective(double ispVac, double ispSea, double ambientPa, double epsilon) {
        double pressureScale = Math.max(1.0e-6, ambientPa / 101325.0);
        double referenceEpsilon = 60.0;
        double pressurePenalty = Math.exp(-pressureScale * referenceEpsilon / epsilon);
        return ispVac - (ispVac - ispSea) * pressurePenalty;
    }

    /** Find pressure where sea nozzle and vacuum nozzle effective Isp are equal. */
    private static double crossoverPressure(NozzleTable.NozzleSpec sea, NozzleTable.NozzleSpec vac) {
        double lo = 0.0;
        double hi = 101325.0;
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) / 2.0;
            double seaIsp = ispEffective(sea.ispVacSeconds, sea.ispSeaSeconds, mid, sea.exitAreaRatio);
            double vacIsp = ispEffective(vac.ispVacSeconds, vac.ispSeaSeconds, mid, vac.exitAreaRatio);
            if (vacIsp > seaIsp) {
                lo = mid; // vac wins at mid: crossover is at higher pressure
            } else {
                hi = mid; // sea wins at mid: crossover is at lower pressure
            }
        }
        return (lo + hi) / 2.0;
    }

    /** Convert pressure (Pa) to approximate altitude (m) via ISA barometric formula. */
    private static double pressureToAltitude(double pressurePa) {
        if (pressurePa >= 101325.0) return 0.0;
        if (pressurePa <= 0.0) return 50000.0;
        return 44330.0 * (1.0 - Math.pow(pressurePa / 101325.0, 1.0 / 5.255));
    }
}