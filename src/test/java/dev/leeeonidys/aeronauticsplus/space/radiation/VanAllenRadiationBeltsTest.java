package dev.leeeonidys.aeronauticsplus.space.radiation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class VanAllenRadiationBeltsTest {

    @Test
    void earthHasDistinctInnerAndOuterVanAllenBeltsAndSafeSlotBetweenThem() {
        // Low Earth Orbit (400 km, ISS): below inner belt peak, relatively low dose
        var leo = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 400_000.0, 0.0);
        // Inner belt peak (~4,100 km equatorial, L ~ 1.65)
        var inner = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 4_100_000.0, 0.0);
        // Slot region (~10,000 km, L ~ 2.57)
        var slot = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 10_000_000.0, 0.0);
        // Outer belt peak (~22,300 km equatorial, L ~ 4.5)
        var outer = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 22_300_000.0, 0.0);

        assertEquals("INNER_VAN_ALLEN_BELT", inner.zoneName());
        assertEquals("OUTER_VAN_ALLEN_BELT", outer.zoneName());
        assertTrue(inner.totalDoseUsvPerHour() > 80_000.0);
        assertTrue(outer.totalDoseUsvPerHour() > 40_000.0);
        assertTrue(inner.totalDoseUsvPerHour() > leo.totalDoseUsvPerHour() * 10.0);
        assertTrue(slot.totalDoseUsvPerHour() < inner.totalDoseUsvPerHour() * 0.25);
    }

    @Test
    void polarEscapeAndUnmagnetizedBodiesHaveNoTrappedBelts() {
        // High polar latitude (75 deg) at 4,100 km escapes the dipole trapped belt
        var polar = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 4_100_000.0, 75.0);
        assertTrue(polar.innerProtonDoseUsvPerHour() < 1.0);
        assertNotEquals("INNER_VAN_ALLEN_BELT", polar.zoneName());

        // Moon has no global dipole -> zero trapped belts, only GCR
        var moon = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.MOON, 1_000_000.0, 0.0);
        assertEquals(0.0, moon.innerProtonDoseUsvPerHour(), 1e-9);
        assertEquals(0.0, moon.outerElectronDoseUsvPerHour(), 1e-9);
        assertEquals("INTERPLANETARY_GCR", moon.zoneName());
    }

    @Test
    void explorer1GeigerCounterSaturatesAndDropsNearZeroInInnerVanAllenBelt() {
        var inner = VanAllenRadiationBelts.sample(VanAllenRadiationBelts.MagnetosphereSpec.EARTH, 4_100_000.0, 0.0);
        assertTrue(inner.geigerSaturated(), "Analog Geiger counter must saturate inside inner Van Allen belt");
        // Peak measurable rate is 1 / (e * tau) ~ 1839 cps; under 50,000+ cps overload, reading collapses toward 0!
        assertTrue(inner.geigerMeasuredCountsPerSec() < 5.0,
                "Overloaded Geiger counter should go nearly silent, got " + inner.geigerMeasuredCountsPerSec());
    }
}
