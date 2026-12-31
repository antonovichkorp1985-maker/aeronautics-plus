package dev.leeeonidys.aeronauticsplus.space.world.earth;

import dev.leeeonidys.aeronauticsplus.space.core.VanillaDimensionPolicy;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubePos;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicEarthTerrainGenerator;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicSection;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicWorldStorage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class Earth1to1AndCubicChunksTest {

    @Test
    void earthReliefModelSatisfiesIsostasyLongitudeWrapAndHypsometricSpan() {
        // 1:1 Earth equatorial circumference ~40,075 km
        assertEquals(40_075_017.0, Earth1to1ReliefModel.EQUATORIAL_CIRCUMFERENCE_M, 50.0);

        // Seamless east-west longitude wrap across the entire planetary circumference
        double x0 = 1_234_567.0;
        assertEquals(
                Earth1to1ReliefModel.wrapLongitude(x0),
                Earth1to1ReliefModel.wrapLongitude(x0 + Earth1to1ReliefModel.EQUATORIAL_CIRCUMFERENCE_M),
                1e-3);

        // Airy isostasy: continental crust floats above sea level, oceanic sits below
        assertTrue(Earth1to1ReliefModel.airyIsostaticElevation(true, 35_000.0) > 0.0);
        assertTrue(Earth1to1ReliefModel.airyIsostaticElevation(false, 7_000.0) < -3_500.0);

        // Planetary survey confirms bimodal ocean + continental relief with high alpine peaks & deep ocean
        long seed = 42_123_456L;
        double minElev = Double.POSITIVE_INFINITY;
        double maxElev = Double.NEGATIVE_INFINITY;
        int oceanSamples = 0;
        int landSamples = 0;

        for (int ix = -18; ix <= 18; ix++) {
            for (int iz = -9; iz <= 9; iz++) {
                double wx = ix * 950_000.0;
                double wz = iz * 950_000.0;
                Earth1to1ReliefModel.EarthSample s = Earth1to1ReliefModel.sample(seed, wx, wz);
                assertTrue(s.elevationMeters() >= Earth1to1ReliefModel.MIN_TRENCH_ELEVATION_M);
                assertTrue(s.elevationMeters() <= Earth1to1ReliefModel.MAX_PEAK_ELEVATION_M);
                if (s.elevationMeters() < minElev) minElev = s.elevationMeters();
                if (s.elevationMeters() > maxElev) maxElev = s.elevationMeters();
                if (s.submerged()) oceanSamples++;
                else landSamples++;
            }
        }
        assertTrue(oceanSamples > 50, "Earth should have substantial ocean basins");
        assertTrue(landSamples > 20, "Earth should have continental landmasses");
        assertTrue(minElev < -4_500.0, "Ocean basins/trenches should exceed 4.5 km depth, got " + minElev);
        assertTrue(maxElev > 2_000.0, "Continental mountains should exceed 2 km elevation, got " + maxElev);
    }

    @Test
    void cubicCoordinatesSupportFull32BitVerticalRangeWithout12BitOverflow() {
        CubePos mariana = CubePos.fromBlock(12_345, -11_034, -98_765);
        CubePos everest = CubePos.fromBlock(12_345, 8_849, -98_765);
        CubePos karman = CubePos.fromBlock(12_345, 100_000, -98_765);

        assertEquals(-690, mariana.cy());
        assertEquals(553, everest.cy());
        assertEquals(6_250, karman.cy());
        assertTrue(mariana.minBlockY() <= -11_034 && mariana.maxBlockY() >= -11_034);
        assertTrue(everest.minBlockY() <= 8_849 && everest.maxBlockY() >= 8_849);
        assertTrue(karman.minBlockY() <= 100_000 && karman.maxBlockY() >= 100_000);
    }

    @Test
    void cubicSectionsUseZeroArrayAllocationForUniformAirAndDeepRock() {
        long seed = 99887766L;

        // Kármán line (+100 km) -> uniform air, 0-byte voxel array
        CubicSection spaceCube = CubicEarthTerrainGenerator.generateCube(seed, CubePos.fromBlock(0, 100_000, 0));
        assertTrue(spaceCube.isUniform());
        assertTrue(spaceCube.isEmptyAir());
        assertEquals(48L, spaceCube.estimatedHeapBytes());

        // Below Mariana Trench (-12 km) -> uniform deepslate, 0-byte voxel array
        CubicSection mantleCube = CubicEarthTerrainGenerator.generateCube(seed, CubePos.fromBlock(0, -12_000, 0));
        assertTrue(mantleCube.isUniform());
        assertEquals(CubicSection.MAT_DEEPSLATE, mantleCube.get(7, 8, 9));
        assertEquals(48L, mantleCube.estimatedHeapBytes());

        // Edit and revert compacts back to uniform zero-allocation storage
        spaceCube.set(3, 4, 5, CubicSection.MAT_STONE);
        assertFalse(spaceCube.isUniform());
        assertEquals(1, spaceCube.nonAirCount());
        spaceCube.set(3, 4, 5, CubicSection.MAT_AIR);
        assertTrue(spaceCube.compactIfUniform());
        assertTrue(spaceCube.isUniform());
        assertTrue(spaceCube.isEmptyAir());
    }

    @Test
    void cubicWorldStorageEnforcesBoundedCountAndHeapEviction() {
        long seed = 1337L;
        CubicWorldStorage storage = new CubicWorldStorage(64, 128 * 1024L);
        CubePos center = CubePos.fromBlock(0, 10_000, 0); // High-altitude flight

        storage.ensureWindowAround(center, 3, 2, pos -> CubicEarthTerrainGenerator.generateCube(seed, pos));
        assertTrue(storage.loadedCubeCount() <= 64, "Cube count must stay within cap");
        assertTrue(storage.estimatedHeapBytes() <= 128 * 1024L, "Heap bytes must stay within cap");
        assertNotNull(storage.getIfLoaded(center), "Focus cube at player must remain loaded after eviction");
    }

    @Test
    void planetaryReliefSpecGeneratesArbitraryPlanetsAndBlocksNetherAndEnd() {
        // Low-gravity oceanless planet (Mars-like physical parameters, no lookup tables)
        Earth1to1ReliefModel.PlanetaryReliefSpec marsLike = new Earth1to1ReliefModel.PlanetaryReliefSpec(
                3_396_200.0, 3.721, 3_400.0, 2_900.0, 3_050.0, 0.0,
                false, 0.0, 240.0, 90.0, 0.0025);
        assertTrue(marsLike.gravityReliefScale() > 2.5, "Lower gravity should allow taller relief");
        Earth1to1ReliefModel.EarthSample s = Earth1to1ReliefModel.sample(777L, 500_000.0, 250_000.0);
        assertNotNull(s);
        Earth1to1ReliefModel.EarthSample dry = Earth1to1ReliefModel.sample(marsLike, 777L, 500_000.0, 250_000.0);
        assertFalse(dry.submerged(), "Planet with hasOcean=false must never be submerged");

        // Nether and End are blocked; Overworld, Earth 1:1, Moon, and Mars remain allowed
        assertTrue(VanillaDimensionPolicy.isBlockedDimensionId("minecraft:the_nether"));
        assertTrue(VanillaDimensionPolicy.isBlockedDimensionId("minecraft:the_end"));
        assertFalse(VanillaDimensionPolicy.isBlockedDimensionId("minecraft:overworld"));
        assertFalse(VanillaDimensionPolicy.isBlockedDimensionId("aeronauticsplus:earth_1to1"));
        assertFalse(VanillaDimensionPolicy.isBlockedDimensionId("aeronauticsplus:moon"));
        assertFalse(VanillaDimensionPolicy.isBlockedDimensionId("aeronauticsplus:mars"));
    }

    @Test
    void tfc1to1ReliefAmplifierPreservesShorelinesAndScalesMountainsAndTrenches() {
        long seed = 42_000L;
        double sea = 63.0;

        // Beaches and TFC rivers near sea level stay untouched
        assertEquals(63.0, Tfc1to1ReliefAmplifier.amplifyHeight(63.0, sea, seed, 100, 200), 1e-9);
        assertEquals(66.0, Tfc1to1ReliefAmplifier.amplifyHeight(66.0, sea, seed, 100, 200), 1e-9);
        assertEquals(60.0, Tfc1to1ReliefAmplifier.amplifyHeight(60.0, sea, seed, 100, 200), 1e-9);

        // High TFC mountain (130 m above sea) amplifies smoothly without needle spires (>350 m, <=1280 m)
        double peak = Tfc1to1ReliefAmplifier.amplifyHeight(193.0, sea, seed, 5_000, -8_000);
        assertTrue(peak > 350.0 && peak <= Tfc1to1ReliefAmplifier.OVERWORLD_1TO1_MAX_Y,
                "Expected natural amplified mountain, got " + peak);

        // Deep ocean (-40 m below sea in TFC) deepens smoothly into an abyssal basin
        double trench = Tfc1to1ReliefAmplifier.amplifyHeight(23.0, sea, seed, -12_000, 9_000);
        assertTrue(trench < -40.0 && trench >= Tfc1to1ReliefAmplifier.OVERWORLD_1TO1_MIN_Y,
                "Expected deep ocean basin/trench, got " + trench);
    }
}
