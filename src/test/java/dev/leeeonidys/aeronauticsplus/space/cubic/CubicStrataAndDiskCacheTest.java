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

        assertEquals(3L, SparseSectionStats.pooledEmptyCount());
        assertEquals(1L, SparseSectionStats.copyOnWritePromotions());
        assertEquals(1L, SparseSectionStats.compactedToEmptyCount());
        assertEquals(3L, SparseSectionStats.netActivePooledSections());
        assertEquals(3L * SparseSectionStats.ESTIMATED_BYTES_PER_CONTAINER, SparseSectionStats.estimatedSavedBytes());
    }
}
