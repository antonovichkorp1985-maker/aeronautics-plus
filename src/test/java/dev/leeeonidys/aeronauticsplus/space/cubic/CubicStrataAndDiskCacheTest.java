package dev.leeeonidys.aeronauticsplus.space.cubic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

final class CubicStrataAndDiskCacheTest {

    @Test
    void verticalStrataMapsEverestAndMarianaIntoSafe12BitWindowWithoutOverflow() {
        // Mount Everest (+8 849 m) -> stratum +9, localY strictly inside [-512..+511]
        int everestStratum = VerticalStrataMapper.stratumForTrueY(8_849);
        int everestLocalY = VerticalStrataMapper.toLocalY(8_849, everestStratum);
        assertEquals(9, everestStratum);
        assertTrue(everestLocalY >= -512 && everestLocalY <= 511);
        assertEquals(8_849, VerticalStrataMapper.toTrueY(everestLocalY, everestStratum));

        // Mariana Trench (-11 034 m) -> stratum -11, localY strictly inside [-512..+511]
        int marianaStratum = VerticalStrataMapper.stratumForTrueY(-11_034);
        int marianaLocalY = VerticalStrataMapper.toLocalY(-11_034, marianaStratum);
        assertEquals(-11, marianaStratum);
        assertTrue(marianaLocalY >= -512 && marianaLocalY <= 511);
        assertEquals(-11_034, VerticalStrataMapper.toTrueY(marianaLocalY, marianaStratum));

        // Kármán line (+100 000 m) -> stratum +98, localY strictly inside [-512..+511]
        int karmanStratum = VerticalStrataMapper.stratumForTrueY(100_000);
        int karmanLocalY = VerticalStrataMapper.toLocalY(100_000, karmanStratum);
        assertTrue(karmanLocalY >= -512 && karmanLocalY <= 511);
        assertEquals(100_000, VerticalStrataMapper.toTrueY(karmanLocalY, karmanStratum));
    }

    @Test
    void verticalStrataTransitionUsesHysteresisAndPreservesTrueAltitude() {
        // Inside hysteresis band (+550 <= +576): no flicker switch
        VerticalStrataMapper.StratumTransition noSwitch = VerticalStrataMapper.checkTransition(0, 550.0);
        assertFalse(noSwitch.switched());
        assertEquals(0, noSwitch.newStratum());

        // Above upper threshold (+590 > +576): switches to stratum +1 and preserves exact true altitude
        VerticalStrataMapper.StratumTransition up = VerticalStrataMapper.checkTransition(0, 590.0);
        assertTrue(up.switched());
        assertEquals(1, up.newStratum());
        assertEquals(590.0, up.newLocalY() + VerticalStrataMapper.stratumOffsetY(up.newStratum()), 1e-9);

        // Below lower threshold (-590 < -576): switches to stratum -1 and preserves exact true altitude
        VerticalStrataMapper.StratumTransition down = VerticalStrataMapper.checkTransition(0, -590.0);
        assertTrue(down.switched());
        assertEquals(-1, down.newStratum());
        assertEquals(-590.0, down.newLocalY() + VerticalStrataMapper.stratumOffsetY(down.newStratum()), 1e-9);
    }

    @Test
    void cubicRegionDiskCacheRoundTripsUniformAndDenseCubes(@TempDir Path tempDir) {
        String dim = "aeronauticsplus:earth_1to1";
        CubePos uniformPos = CubePos.fromBlock(0, 100_000, 0);
        CubePos densePos = CubePos.fromBlock(32, 8_849, -48);

        CubicSection uniform = CubicSection.uniform(uniformPos, CubicSection.MAT_AIR);
        CubicSection dense = CubicSection.uniform(densePos, CubicSection.MAT_STONE);
        dense.set(1, 2, 3, CubicSection.MAT_SNOW);
        dense.set(14, 15, 12, CubicSection.MAT_AIR);

        CubicRegionDiskCache writer = new CubicRegionDiskCache(tempDir);
        writer.put(dim, uniform);
        writer.put(dim, dense);
        writer.flushAndClear();

        CubicRegionDiskCache reader = new CubicRegionDiskCache(tempDir);
        Optional<CubicSection> readUniform = reader.get(dim, uniformPos);
        Optional<CubicSection> readDense = reader.get(dim, densePos);

        assertTrue(readUniform.isPresent());
        assertTrue(readUniform.get().isUniform());
        assertTrue(readUniform.get().isEmptyAir());

        assertTrue(readDense.isPresent());
        assertFalse(readDense.get().isUniform());
        assertEquals(CubicSection.MAT_SNOW, readDense.get().get(1, 2, 3));
        assertEquals(CubicSection.MAT_AIR, readDense.get().get(14, 15, 12));
        assertEquals(CubicSection.MAT_STONE, readDense.get().get(0, 0, 0));
    }

    @Test
    void sparseSectionStatsTracksPoolingPromotionsAndCompaction() {
        SparseSectionStats.reset();
        SparseSectionStats.recordPooledEmpty();
        SparseSectionStats.recordPooledEmpty();
        SparseSectionStats.recordPooledEmpty();
        SparseSectionStats.recordCopyOnWrite();
        SparseSectionStats.recordCompactedToEmpty();
        SparseSectionStats.recordCompactedUniformSolid();
        SparseSectionStats.recordCompactedUniformSolid();

        assertEquals(3L, SparseSectionStats.pooledEmptyCount());
        assertEquals(1L, SparseSectionStats.copyOnWritePromotions());
        assertEquals(1L, SparseSectionStats.compactedToEmptyCount());
        assertEquals(2L, SparseSectionStats.compactedUniformSolidCount());
        assertEquals(5L, SparseSectionStats.netActivePooledSections());
        assertEquals(5L * SparseSectionStats.ESTIMATED_BYTES_PER_CONTAINER, SparseSectionStats.estimatedSavedBytes());
    }

    @Test
    void verticalZoneManagerMapsEverestMarianaAndKolaInto12BitBlockPosLongSafeWindows() {
        // Surface Overworld -> Zone 0, zero offset
        var surface = VerticalZoneManager.resolve(0, 64, 0);
        assertEquals(0, surface.zoneIndex());
        assertEquals(0, surface.zoneOffsetY());
        assertEquals(64, surface.localY());
        assertTrue(VerticalZoneManager.isBlockPosLongSafe(surface.localY()));

        // Mount Everest (+8,849 m) -> Zone +2, 12-bit safe localY
        var everest = VerticalZoneManager.resolve(100, 8_849, -200);
        assertEquals(2, everest.zoneIndex());
        assertTrue(VerticalZoneManager.isBlockPosLongSafe(everest.localY()));
        assertEquals(8_849, VerticalZoneManager.toTrueY(everest.localY(), everest.zoneIndex()));

        // Mariana Trench (-11,034 m) -> Zone -3, 12-bit safe localY
        var mariana = VerticalZoneManager.resolve(0, -11_034, 0);
        assertEquals(-3, mariana.zoneIndex());
        assertTrue(VerticalZoneManager.isBlockPosLongSafe(mariana.localY()));
        assertEquals(-11_034, VerticalZoneManager.toTrueY(mariana.localY(), mariana.zoneIndex()));

        // Kola Superdeep Borehole (-12,262 m) -> Zone -3, 12-bit safe localY
        var kola = VerticalZoneManager.resolve(0, -12_262, 0);
        assertEquals(-3, kola.zoneIndex());
        assertTrue(VerticalZoneManager.isBlockPosLongSafe(kola.localY()));
        assertEquals(-12_262, VerticalZoneManager.toTrueY(kola.localY(), kola.zoneIndex()));

        // Floating Origin shift preserves exact planetary altitude across zone boundaries
        var shiftDown = VerticalZoneManager.checkShift(0, -1_950.0);
        assertTrue(shiftDown.shifted());
        assertEquals(-1, shiftDown.newZoneIndex());
        assertEquals(-1_950.0,
                shiftDown.newLocalY() + VerticalZoneManager.zoneOffsetY(shiftDown.newZoneIndex()), 1e-9);

        // Continuous deep-crust stepping preserves exact trueY from -961 m down past Kola (-12,262 m) and back up
        var stepDown = VerticalZoneManager.checkContinuousDeepStep(0, -965.5);
        assertTrue(stepDown.shifted());
        assertEquals(-800, stepDown.newOffsetY());
        assertEquals(-965.5, stepDown.newLocalY() + stepDown.newOffsetY(), 1e-9);

        var stepUp = VerticalZoneManager.checkContinuousDeepStep(-800, -115.25);
        assertTrue(stepUp.shifted());
        assertEquals(0, stepUp.newOffsetY());
        assertEquals(-915.25, stepUp.newLocalY() + stepUp.newOffsetY(), 1e-9);

        // No oscillation inside hysteresis band [-960 .. -120]
        assertFalse(VerticalZoneManager.checkContinuousDeepStep(-800, -500.0).shifted());

        // Instant /tp @s ~ -9000 ~ resolves in ONE tick above -1024 bedrock so vanilla void never kills the player!
        var tp9000 = VerticalZoneManager.checkContinuousDeepStep(0, -9_000.0);
        assertTrue(tp9000.shifted());
        assertTrue(tp9000.newLocalY() >= -960.0 && tp9000.newLocalY() <= -160.0,
                "Expected safe localY in [-960..-160], got " + tp9000.newLocalY());
        assertEquals(-9_000.0, tp9000.newLocalY() + tp9000.newOffsetY(), 1e-9);

        // Planetary interior physics at Kola SG-3 (12,262 m): hot crust (~326 C, ~343 MPa)
        var kolaInterior = dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration
                .samplePlanetaryInterior(12_262.0);
        assertEquals("CRUST", kolaInterior.layerName());
        assertTrue(kolaInterior.temperatureCelsius() > 280.0 && kolaInterior.temperatureCelsius() < 360.0);
        assertTrue(kolaInterior.pressureMPa() > 300.0 && kolaInterior.pressureMPa() < 400.0);

        // Mariana Trench (11,034 m) ocean hydrostatic pressure: ~111.5 MPa (~1,100 atm)
        double marianaHydroMPa = dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration
                .hydrostaticPressureMPa(11_034.0, 1_030.0, 9.80665);
        assertEquals(111.45, marianaHydroMPa, 1.0);

        // Kola SG-3 (12,262 m) borehole drilling physics: steel snaps under self-weight, titanium survives tensile stress
        var steelKola = dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration
                .evaluateDeepBoreholeDrilling(12_262.0, 18.0, 7_850.0, 700.0, 1_350.0, 2_750.0, 10.0);
        var tiKola = dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration
                .evaluateDeepBoreholeDrilling(12_262.0, 18.0, 4_500.0, 880.0, 1_350.0, 2_750.0, 10.0);
        assertTrue(steelKola.drillStringSnapsUnderSelfWeight(), "12.26 km steel pipe must snap under self-weight");
        assertFalse(tiKola.drillStringSnapsUnderSelfWeight(), "12.26 km titanium pipe must survive tensile self-weight");
        assertTrue(steelKola.boreholeClosesByPlasticCreep(), "Rock walls must exhibit ductile plastic creep at Kola depth");
    }

    @Test
    void planetaryEnvironmentPhysicsEvaluatesDeepOceanBarotraumaAndGeothermalHeat() {
        // Surface and shallow 20 m swim: nominal, zero hazard
        var surface = PlanetaryEnvironmentPhysics.evaluate(0.0, false, false);
        assertFalse(surface.isHazardous());
        var shallowDive = PlanetaryEnvironmentPhysics.evaluate(20.0, true, false);
        assertFalse(shallowDive.isHazardous());

        // Deep 150 m unpressurized dive (~1.5 MPa): barotrauma hazard; pressurized craft shields crew
        var deepDive = PlanetaryEnvironmentPhysics.evaluate(150.0, true, false);
        assertTrue(deepDive.isHazardous());
        assertEquals("BAROTRAUMA", deepDive.statusTag());
        assertTrue(deepDive.barotraumaDamagePerSec() > 0.5f);

        var deepSub = PlanetaryEnvironmentPhysics.evaluate(11_034.0, true, true);
        assertFalse(deepSub.isHazardous());
        assertEquals("SHIELDED", deepSub.statusTag());

        // Moderate 500 m underground mine (~32 C): still safe
        var mine500 = PlanetaryEnvironmentPhysics.evaluate(500.0, false, false);
        assertFalse(mine500.isHazardous());

        // Kola SG-3 (12,262 m, ~326 C): severe geothermal heat hazard without thermal protection
        var kolaHeat = PlanetaryEnvironmentPhysics.evaluate(12_262.0, false, false);
        assertTrue(kolaHeat.isHazardous());
        assertEquals("GEOTHERMAL_HEAT", kolaHeat.statusTag());
        assertTrue(kolaHeat.thermalDamagePerSec() > 5.0f);

        // Deep strata geochemistry transitions across metamorphic facies with real depth
        assertEquals(DeepStrataGeochemistry.CrustalFacies.UPPER_CRUST,
                DeepStrataGeochemistry.faciesAt(300.0, 27.0));
        assertEquals(DeepStrataGeochemistry.CrustalFacies.HYDROTHERMAL_BASIN,
                DeepStrataGeochemistry.faciesAt(2_500.0, 82.0));
        assertEquals(DeepStrataGeochemistry.CrustalFacies.AMPHIBOLITE_PEGMATITE,
                DeepStrataGeochemistry.faciesAt(6_000.0, 170.0));
        var kolaGeo = DeepStrataGeochemistry.sampleAt(42L, 0, -12_200, 0, 12_262.0);
        assertEquals(DeepStrataGeochemistry.CrustalFacies.GRANULITE_BASEMENT, kolaGeo.facies());
        assertEquals("DEEP_PEGMATITE_REDUCING", kolaGeo.province().geochemicalZone());
    }
}
