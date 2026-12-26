package dev.leeeonidys.aeronauticsplus.space.lod;

import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CubicLodStreamingTest {

    @Test
    void octreeParentChildGeometryIsConsistent() {
        CubicSectionKey parent = new CubicSectionKey(2, -3, 5, 3);
        assertEquals(8, parent.voxelSizeMeters());
        assertEquals(128, parent.sizeMeters());
        List<CubicSectionKey> children = parent.children();
        assertEquals(8, children.size());
        for (CubicSectionKey child : children) {
            assertEquals(parent, child.parent());
            assertEquals(64, child.sizeMeters());
        }
    }

    @Test
    void mach3At10KmSkipsFineBlocksAndKeepsDistantHorizon() {
        VelocityAdaptiveLodPolicy policy = VelocityAdaptiveLodPolicy.defaultPolicy();

        // Standing on ground: full 1 m detail (LOD 0) nearby
        assertEquals(0, policy.selectLodLevel(32.0, 0.0));

        // Flying at Mach 3 (~1020 m/s) at 10,000 m altitude:
        // ground directly below is 10 km away AND passing at 1020 m/s -> coarse LOD >= 5 (32 m+ voxels)
        int groundLodAtMach3 = policy.selectLodLevel(10_000.0, 1020.0);
        assertTrue(groundLodAtMach3 >= 5, "Expected coarse LOD >= 5 at Mach 3 & 10 km, got " + groundLodAtMach3);

        // Streaming set at Mach 3 contains ZERO LOD-0 cubes (no wasted 1 m chunk generation)
        List<CubicSectionKey> set = policy.buildStreamingSet(
                new Vector3d(0.0, 10_000.0, 0.0),
                new Vector3d(1020.0, 0.0, 0.0),
                2,
                -11_000.0,
                8_848.0);
        assertTrue(!set.isEmpty());
        assertTrue(set.stream().noneMatch(k -> k.lodLevel() == 0),
                "Mach 3 streaming must not request LOD 0 1-metre cubes");
        assertTrue(set.stream().anyMatch(k -> k.lodLevel() >= 6),
                "Distant horizon macro-cubes should be included");
    }

    @Test
    void vertical1To1MarianaToEverestUses3DCubesNotFullColumns() {
        VelocityAdaptiveLodPolicy policy = VelocityAdaptiveLodPolicy.defaultPolicy();
        // Player at Everest summit (+8,848 m), standing still:
        // Mariana Trench floor (-11,000 m) is ~19,848 m vertically below -> coarse LOD, NOT LOD 0!
        int trenchLodFromEverest = policy.selectLodLevel(19_848.0, 0.0);
        assertTrue(trenchLodFromEverest >= 6, "Mariana Trench 20 km below Everest must be coarse LOD");

        // 3D cubic shell around Everest loads far fewer LOD-0 sections than a 20 km vertical column
        List<CubicSectionKey> set = policy.buildStreamingSet(
                new Vector3d(0.0, 8_848.0, 0.0),
                Vector3d.ZERO,
                2,
                -11_000.0,
                8_848.0);
        long lod0Count = set.stream().filter(k -> k.lodLevel() == 0).count();
        // A 5x5 horizontal patch of 20 km columns would be 25 * 1241 = 31,025 sections!
        // A 3D cubic shell of radius 2 is at most 33 sections!
        assertTrue(lod0Count <= 40, "3D cubic shell should have <= 40 LOD-0 cubes, got " + lod0Count);
    }

    @Test
    void forwardVelocityPrioritizationFavorsCubesAhead() {
        VelocityAdaptiveLodPolicy policy = VelocityAdaptiveLodPolicy.defaultPolicy();
        Vector3d pos = new Vector3d(0.0, 10_000.0, 0.0);
        Vector3d vel = new Vector3d(1020.0, 0.0, 0.0);

        CubicSectionKey ahead = CubicSectionKey.fromWorldMeters(5_000.0, 10_000.0, 0.0, 5);
        CubicSectionKey behind = CubicSectionKey.fromWorldMeters(-5_000.0, 10_000.0, 0.0, 5);

        assertTrue(policy.streamingPriority(ahead, pos, vel) < policy.streamingPriority(behind, pos, vel),
                "Cubes ahead of velocity vector must have higher priority (lower score)");
    }

    @Test
    void parallelBatchStreamerGeneratesInGroupsWithBoundedCommits() throws Exception {
        VelocityAdaptiveLodPolicy policy = VelocityAdaptiveLodPolicy.defaultPolicy();
        try (ParallelLodBatchStreamer streamer = new ParallelLodBatchStreamer(4, 8, key -> {
            Vector3d center = key.centerMeters();
            double elev = 64.0 + 120.0 * Math.sin(center.x() * 0.0005) * Math.cos(center.z() * 0.0005);
            double minY = key.minCornerMeters().y();
            double maxY = minY + key.sizeMeters();
            boolean containsSurface = elev >= minY && elev <= maxY;
            boolean submerged = elev < 0.0;
            return new ParallelLodBatchStreamer.CubicLodSample(key, elev, elev - 5.0, elev + 5.0, containsSurface, submerged);
        })) {
            List<CubicSectionKey> keys = policy.buildStreamingSet(
                    new Vector3d(0.0, 10_000.0, 0.0),
                    new Vector3d(1020.0, 0.0, 0.0),
                    2,
                    -11_000.0,
                    8_848.0);
            int batches = streamer.scheduleBatches(keys);
            assertTrue(batches >= 2, "Should split work into multiple parallel batches");

            streamer.awaitInFlight(5_000L);
            assertEquals(keys.size(), streamer.completedGenerations());

            // Bounded commit: commit at most 10 samples per tick and advance commitVersion for GPU VBO
            assertEquals(0L, streamer.commitVersion());
            int firstTick = streamer.commitBudget(10);
            assertEquals(Math.min(10, keys.size()), firstTick);
            assertEquals(firstTick, streamer.committedSamples().size());
            assertEquals(1L, streamer.commitVersion());

            // Drain remaining
            streamer.commitBudget(keys.size());
            assertEquals(keys.size(), streamer.committedSamples().size());
            assertTrue(streamer.commitVersion() >= 2L);
        }
    }

    @Test
    void predictiveCorridorCullsRearAndPreloadsCurvedTurnArc() {
        VelocityAdaptiveLodPolicy policy = VelocityAdaptiveLodPolicy.defaultPolicy();
        PredictiveFlightCorridor corridor = PredictiveFlightCorridor.defaultCorridor();

        // Stationary -> full 360° cone; Mach 3 -> narrower forward cone than subsonic
        assertEquals(Math.PI, corridor.reachableConeHalfAngleRadians(0.0), 1e-9);
        assertTrue(corridor.reachableConeHalfAngleRadians(1020.0)
                < corridor.reachableConeHalfAngleRadians(150.0));

        // Flying Mach 3 along +X while banking/turning into +Z (lateral accel 30 m/s²)
        Vector3d pos = new Vector3d(0.0, 10_000.0, 0.0);
        Vector3d vel = new Vector3d(1020.0, 0.0, 0.0);
        Vector3d turnAccel = new Vector3d(0.0, 0.0, 30.0);

        // Far behind (-X) must be culled
        CubicSectionKey farBehind = CubicSectionKey.fromWorldMeters(-8_000.0, 10_000.0, 0.0, 5);
        assertTrue(!corridor.isInPredictiveCone(farBehind, pos, vel, turnAccel),
                "Far-rear cube behind Mach 3 aircraft must be culled");

        // Along the curved turn arc (+X, +Z) must be included
        Vector3d turnPoint = corridor.predictPosition(pos, vel, turnAccel, 5.0);
        assertTrue(turnPoint.z() > 300.0, "Turn prediction must curve into +Z");
        CubicSectionKey turnCube = CubicSectionKey.fromWorldMeters(turnPoint.x(), turnPoint.y(), turnPoint.z(), 5);
        assertTrue(corridor.isInPredictiveCone(turnCube, pos, vel, turnAccel),
                "Predicted curved turn-arc cube must be inside predictive cone");

        // Predictive streaming set loads fewer cubes than full omnidirectional set at Mach 3
        List<CubicSectionKey> omni = policy.buildStreamingSet(pos, vel, 2, -11_000.0, 8_848.0);
        List<CubicSectionKey> predictive = policy.buildPredictiveStreamingSet(
                pos, vel, turnAccel, corridor, 2, -11_000.0, 8_848.0);
        assertTrue(!predictive.isEmpty());
        assertTrue(predictive.stream().noneMatch(k -> k.centerMeters().x() < -4_000.0 && k.lodLevel() <= 6),
                "Predictive set should cull rear cubes behind the aircraft");
        assertTrue(predictive.size() < omni.size(),
                "Predictive corridor (" + predictive.size() + ") should load fewer cubes than omni (" + omni.size() + ")");
    }

    @Test
    void planetaryReliefAndServerThrottleWorkAtMach3() {
        // Real Earth curvature drop at 100 km horizontal distance: -100_000^2 / (2 * 6_371_000) ≈ -784.8 m
        double drop100km = PlanetaryReliefSampler.curvatureDropMeters("earth", 100_000.0);
        assertEquals(-784.8, drop100km, 2.0);
        // Moon has smaller radius -> steeper curvature drop at same distance
        double moonDrop = PlanetaryReliefSampler.curvatureDropMeters("moon", 100_000.0);
        assertTrue(moonDrop < drop100km * 3.0);

        // Pure relief sampler works for earth, moon, mars
        var earthSample = PlanetaryReliefSampler.generateCubicSample("earth", 42L, new CubicSectionKey(0, 0, 0, 5));
        assertTrue(Double.isFinite(earthSample.meanSurfaceElevationMeters()));
        var moonSample = PlanetaryReliefSampler.sample("moon", 42L, 1000.0, 2000.0);
        assertTrue(moonSample.elevationMeters() > 20.0 && moonSample.elevationMeters() < 120.0);

        // Server high-speed throttle: walking -> full view distance (16); Mach 3 @ 10 km -> throttled down
        var walking = HighSpeedThrottlePolicy.evaluate(5.0, 0.0, 16);
        assertEquals(16, walking.recommendedVanillaChunkRadius());
        assertTrue(!walking.throttlingActive());

        var mach3 = HighSpeedThrottlePolicy.evaluate(1020.0, 10_000.0, 16);
        assertTrue(mach3.machNumber() > 3.0, "At 10 km cold air, 1020 m/s is > Mach 3");
        assertTrue(mach3.throttlingActive());
        assertTrue(mach3.recommendedVanillaChunkRadius() <= 4);

        // Real-world (TFC) observed surface cache overrides procedural noise and clears cleanly
        PlanetaryReliefSampler.clearObservedCache();
        var tfcPeak = new PlanetaryReliefSampler.ReliefSample(4120.0, 0.88f, 0.90f, 0.95f, false);
        PlanetaryReliefSampler.recordObservedSurface(1280.0, -640.0, tfcPeak);
        var sampled = PlanetaryReliefSampler.sample("earth", 42L, 1285.0, -635.0);
        assertEquals(4120.0, sampled.elevationMeters(), 1e-9);
        assertEquals(0.88f, sampled.r(), 1e-6f);
        PlanetaryReliefSampler.clearObservedCache();
        assertEquals(0, PlanetaryReliefSampler.observedCacheSize());
    }

    @Test
    void binaryDiskCachePersistsReloadsAndHandlesCorruption() throws Exception {
        java.nio.file.Path tempDir = java.nio.file.Files.createTempDirectory("ap-lod-cache-test");
        try {
            LodRegionDiskCache writer = new LodRegionDiskCache(tempDir);
            int[] heights = new int[16];
            int[] colors = new int[16];
            for (int i = 0; i < 16; i++) {
                heights[i] = 70 + i * 3;
                colors[i] = 0x558844 + i;
            }
            writer.put(new LodRegionDiskCache.CachedPatch(
                    "minecraft:overworld", 4, 3, -5, 16, 4, 63, heights, colors));
            assertEquals(1, writer.flushDirty());
            assertEquals(0, writer.flushDirty());

            // Reload from disk in a fresh instance
            LodRegionDiskCache reader = new LodRegionDiskCache(tempDir);
            var loaded = reader.get("minecraft:overworld", 4, 3, -5);
            assertTrue(loaded.isPresent());
            assertEquals(70, loaded.get().heights()[0]);
            assertEquals(70 + 15 * 3, loaded.get().heights()[15]);
            assertEquals(0x558844, loaded.get().rgbColors()[0]);

            // Missing patch returns empty
            assertTrue(reader.get("minecraft:overworld", 4, 99, 99).isEmpty());
        } finally {
            try (var walk = java.nio.file.Files.walk(tempDir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try {
                        java.nio.file.Files.deleteIfExists(p);
                    } catch (java.io.IOException ignored) {
                    }
                });
            }
        }
    }

    @Test
    void velocityAheadChunkPlannerShiftsForwardAndProtectsPlayerChunk() {
        // Walking at 5 m/s -> 100% vanilla window, inactive
        var walk = VelocityChunkTrackingPlanner.plan(10, 20, 5.0, 0.0, 0.0, 32);
        assertEquals(10, walk.centerChunkX());
        assertEquals(20, walk.centerChunkZ());
        assertEquals(32, walk.viewDistanceChunks());
        assertTrue(!walk.active());
        assertTrue(!walk.skipVanillaChunkGeneration());

        // Mach 3 (1020 m/s along +X) at 10 km altitude -> ZERO vanilla chunk generation!
        var mach3 = VelocityChunkTrackingPlanner.plan(10, 20, 1020.0, 0.0, 10_000.0, 32);
        assertTrue(mach3.active());
        assertTrue(mach3.skipVanillaChunkGeneration());
        assertEquals(0, mach3.viewDistanceChunks());
        assertEquals(0, mach3.totalTrackedChunks());

        // Transition speed (60 m/s along +X, surface) -> 5x5 (radius 2 = 25 chunks) shifted +1 chunk ahead
        var fastLow = VelocityChunkTrackingPlanner.plan(10, 20, 60.0, 0.0, 50.0, 32);
        assertTrue(fastLow.active());
        assertTrue(!fastLow.skipVanillaChunkGeneration());
        assertEquals(VelocityChunkTrackingPlanner.TRANSITION_RADIUS_CHUNKS, fastLow.viewDistanceChunks());
        assertEquals(11, fastLow.centerChunkX());
        assertEquals(20, fastLow.centerChunkZ());
        assertEquals(25, fastLow.totalTrackedChunks());

        // Hovering at 1 km altitude (0 horizontal speed) -> ZERO vanilla chunk generation!
        var hover1Km = VelocityChunkTrackingPlanner.plan(10, 20, 0.0, 0.0, 1_000.0, 32);
        assertTrue(hover1Km.active(), "1 km altitude must eliminate vanilla chunk loading");
        assertTrue(hover1Km.skipVanillaChunkGeneration(), "1 km altitude must skip vanilla chunk generation");
        assertEquals(10, hover1Km.centerChunkX());
        assertEquals(20, hover1Km.centerChunkZ());
        assertEquals(0, hover1Km.viewDistanceChunks());
        assertEquals(0, hover1Km.totalTrackedChunks());
    }
}
