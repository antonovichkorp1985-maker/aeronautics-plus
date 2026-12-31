package dev.leeeonidys.aeronauticsplus.space.lod;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodAltitudeProfileTest {

    @Test
    void clientBaseLodCoarsensProgressivelyWithAltitudeAndSpeed() {
        // Walking at surface -> finest LOD 3 (8 m)
        assertEquals(3, LodAltitudeProfile.selectClientBaseLod(10.0, 5.0));
        // Low climb / slow aircraft -> LOD 4 (16 m)
        assertEquals(4, LodAltitudeProfile.selectClientBaseLod(220.0, 10.0));
        assertEquals(4, LodAltitudeProfile.selectClientBaseLod(50.0, 45.0));
        // Mid altitude / balloon at 900 m or subsonic aircraft -> LOD 5 (32 m)
        assertEquals(5, LodAltitudeProfile.selectClientBaseLod(900.0, 0.0));
        assertEquals(5, LodAltitudeProfile.selectClientBaseLod(100.0, 120.0));
        // High altitude (2 km) or fast aircraft -> LOD 6 (64 m)
        assertEquals(6, LodAltitudeProfile.selectClientBaseLod(2_000.0, 0.0));
        assertEquals(6, LodAltitudeProfile.selectClientBaseLod(200.0, 300.0));
        // Stratosphere (10 km) or Mach 3 (1020 m/s) -> LOD 7 (128 m)
        assertEquals(7, LodAltitudeProfile.selectClientBaseLod(10_000.0, 0.0));
        assertEquals(7, LodAltitudeProfile.selectClientBaseLod(500.0, 1_020.0));
    }

    @Test
    void horizonHazeDissolvesOuterSquareEdgeCompletelyIntoFog() {
        double outer = LodAltitudeProfile.CURRENT_MAX_HORIZON_METERS;
        // Close to player: minimal haze
        float nearHaze = LodAltitudeProfile.computeHorizonHaze(500.0, 500.0, 2_800.0, 16_000.0, outer);
        assertEquals(0.0f, nearHaze, 1e-6f);

        // Mid-distance: partial atmospheric haze
        float midHaze = LodAltitudeProfile.computeHorizonHaze(12_000.0, 12_000.0, 2_800.0, 16_000.0, outer);
        assertTrue(midHaze > 0.2f && midHaze < 0.85f, "Expected partial mid haze, got " + midHaze);

        // Outer square edge (98%+ of 45 km): 100% dissolved into horizon fog (no hard square edge!)
        float edgeHaze = LodAltitudeProfile.computeHorizonHaze(outer, outer * 0.99, 2_800.0, 16_000.0, outer);
        assertEquals(1.0f, edgeHaze, 1e-5f);
    }

    @Test
    void terrainFogAndGeometricHorizonScaleNaturallyWithAltitude() {
        var groundFog = LodAltitudeProfile.computeTerrainFog(0.0, 32, 1.0f);
        var highFog = LodAltitudeProfile.computeTerrainFog(1_000.0, 32, 1.1f);
        assertTrue(groundFog.nearMeters() >= 32 * 16 * 0.80f);
        assertTrue(highFog.nearMeters() > groundFog.nearMeters());
        assertTrue(highFog.farMeters() <= LodAltitudeProfile.CURRENT_MAX_HORIZON_METERS);

        // Earth geometric horizon sanity: ~112.9 km at 1 km alt, ~357.1 km at 10 km alt
        assertEquals(112_885.0, LodAltitudeProfile.geometricHorizonMeters(6_371_000.0, 1_000.0), 250.0);
        assertEquals(357_100.0, LodAltitudeProfile.geometricHorizonMeters(6_371_000.0, 10_000.0), 500.0);
    }

    @Test
    void activeFallbackAndBaseLodAlwaysCoverDirectlyUnderneathPlayerAtHighAltitude() {
        double[][] samples = {
                {0.0, 0.0},
                {220.0, 10.0},
                {900.0, 0.0},
                {1_944.0, 0.0},
                {4_000.0, 0.0},
                {500.0, 1_020.0}
        };
        for (double[] s : samples) {
            int baseLod = LodAltitudeProfile.selectClientBaseLod(s[0], s[1]);
            int fallbackLod = LodAltitudeProfile.activeFallbackLod(baseLod);
            assertTrue(fallbackLod >= baseLod,
                    "Fallback LOD must never be dropped below baseLod at alt=" + s[0]);
            assertEquals(0.0, LodAltitudeProfile.squareInnerHalfExtentMeters(baseLod, baseLod), 1e-6,
                    "Active baseLod must cover 0 m directly underneath the player");
            assertTrue(LodAltitudeProfile.squareOuterHalfExtentMeters(baseLod) > 0.0);
        }
    }
}
