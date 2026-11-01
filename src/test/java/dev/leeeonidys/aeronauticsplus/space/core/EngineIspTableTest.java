package dev.leeeonidys.aeronauticsplus.space.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineIspTableTest {

    @Test
    void seaLevelVsVacuumIsp() {
        EngineState merlin = new EngineState(
                "test-engine", "kerolox-fuel", "ox-liquid",
                50.0, 845000.0, 311.0, 2.5, 1.0, 0.0, true,
                new Vector3d(0, 0, 0), new Vector3d(1, 0, 0), false, 282.0);

        EngineState raptor = new EngineState(
                "raptor", "hydrolox-fuel", "ox-liquid",
                20.0, 1390000.0, 465.0, 6.0, 1.0, 0.0, true,
                new Vector3d(0, 0, 0), new Vector3d(1, 0, 0), false, 381.0);

        double seaIspMerlin = merlin.specificImpulseSecondsAt(101325.0, true);
        double vacIspMerlin = merlin.specificImpulseSecondsAt(101325.0, false);
        assertTrue(vacIspMerlin > seaIspMerlin, "vacuum Isp should exceed sea-level Isp");

        double seaIspRaptor = raptor.specificImpulseSecondsAt(101325.0, true);
        double vacIspRaptor = raptor.specificImpulseSecondsAt(101325.0, false);
        assertTrue(vacIspRaptor > seaIspRaptor, "vacuum Isp should exceed sea-level Isp");

        double crossOver = raptor.specificImpulseSecondsAt(0.0, false);
        assertTrue(crossOver > seaIspRaptor, "cross-over Isp at zero pressure should be above sea-level Isp");
    }
}