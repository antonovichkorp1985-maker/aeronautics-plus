package dev.leeeonidys.aeronauticsplus.space.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class CrewStageSliceLifeSupportTest {

    @Test
    void fallbackCompositionAndPressure() {
        // Without ChemMod, AmbientGasProvider.DEFAULT composition is Earth sea level.
        double o2 = CrewStageSlice.o2Fraction("earth", 0.0);
        double co2 = CrewStageSlice.co2Fraction("earth", 0.0);
        double h2o = CrewStageSlice.h2oFraction("earth", 0.0);

        assertEquals(0.21, o2, 1e-9, "O2 fraction must be 21% in ISA fallback");
        assertEquals(0.0004, co2, 1e-9, "CO2 fraction must be 0.04% in ISA fallback");
        assertEquals(0.01, h2o, 1e-9, "H2O fraction must be 1% in ISA fallback");

        // Pressure at sea level via Isa1976 fallback.
        double p = CrewStageSlice.pressurePascals(0.0);
        assertEquals(101325.0, p, 1.0, "Sea-level pressure must be 101325 Pa in ISA fallback");

        // O2 partial pressure at sea level = 0.21 * 101325 ≈ 21278 Pa.
        double o2pp = CrewStageSlice.o2PartialPressurePascals("earth", 0.0);
        assertTrue(o2pp > 20000.0 && o2pp < 22000.0, "O2 partial pressure must be ~21.3 kPa at sea level");
    }

    @Test
    void pressureDecreasesWithAltitude() {
        double p0 = CrewStageSlice.pressurePascals(0.0);
        double p10k = CrewStageSlice.pressurePascals(10_000.0);
        assertTrue(p10k < p0, "Pressure must decrease with altitude");
        assertTrue(p10k > 0.0, "Pressure must stay positive at 10 km");
    }

    @Test
    void switchingBackAndForthDoesNotBreakState() {
        // Multiple calls must return consistent values (no state corruption).
        double o2a = CrewStageSlice.o2Fraction("earth", 0.0);
        double co2a = CrewStageSlice.co2Fraction("earth", 0.0);
        double h2oa = CrewStageSlice.h2oFraction("earth", 0.0);
        double pa = CrewStageSlice.pressurePascals(0.0);

        double o2b = CrewStageSlice.o2Fraction("earth", 0.0);
        double co2b = CrewStageSlice.co2Fraction("earth", 0.0);
        double h2ob = CrewStageSlice.h2oFraction("earth", 0.0);
        double pb = CrewStageSlice.pressurePascals(0.0);

        assertEquals(o2a, o2b, 0.0, "O2 must be stable across calls");
        assertEquals(co2a, co2b, 0.0, "CO2 must be stable across calls");
        assertEquals(h2oa, h2ob, 0.0, "H2O must be stable across calls");
        assertEquals(pa, pb, 0.0, "Pressure must be stable across calls");
    }
}