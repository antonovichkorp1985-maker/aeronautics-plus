package dev.leeeonidys.aeronauticsplus.space.radiation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class VanAllenRadiationBeltsTest {

    @Test
    void earthAndJupiterHaveCoupledGravityAndDistinctTrappedRadiationBelts() {
        var leo = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 400_000.0, 0.0);
        var inner = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 4_100_000.0, 0.0);
        var slot = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 10_000_000.0, 0.0);
        var outer = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 22_300_000.0, 0.0);

        assertEquals("INNER_RADIATION_BELT", inner.zoneName());
        assertEquals("OUTER_RADIATION_BELT", outer.zoneName());
        assertTrue(leo.gravityMPerS2() > 8.4 && leo.gravityMPerS2() < 8.9);
        assertTrue(inner.totalDoseUsvPerHour() > 80_000.0);
        assertTrue(outer.totalDoseUsvPerHour() > 40_000.0);
        assertTrue(inner.totalDoseUsvPerHour() > leo.totalDoseUsvPerHour() * 100.0);
        assertTrue(slot.totalDoseUsvPerHour() < inner.totalDoseUsvPerHour() * 0.25);

        // Jupiter's massive 428 uT magnetosphere dwarfs Earth's belts
        var jupInner = VanAllenRadiationBelts.sample(
                VanAllenRadiationBelts.MagnetosphereSpec.JUPITER, 45_000_000.0, 0.0);
        assertEquals("INNER_RADIATION_BELT", jupInner.zoneName());
        assertTrue(jupInner.totalDoseUsvPerHour() > inner.totalDoseUsvPerHour() * 10.0);
    }

    @Test
    void polarEscapeAndUnmagnetizedBodiesHaveNoTrappedBelts() {
        var polar = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 4_100_000.0, 75.0);
        assertTrue(polar.innerProtonDoseUsvPerHour() < 1.0);
        assertNotEquals("INNER_RADIATION_BELT", polar.zoneName());

        var moon = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.MOON, 1_000_000.0, 0.0);
        assertEquals(0.0, moon.innerProtonDoseUsvPerHour(), 1e-9);
        assertEquals(0.0, moon.outerElectronDoseUsvPerHour(), 1e-9);
        assertEquals("INTERPLANETARY_GCR", moon.zoneName());
    }

    @Test
    void explorer1GeigerCounterSaturatesAndDropsNearZeroInInnerVanAllenBelt() {
        var inner = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 4_100_000.0, 0.0);
        assertTrue(inner.geigerSaturated());
        assertTrue(inner.geigerMeasuredCountsPerSec() < 5.0);
    }
}
