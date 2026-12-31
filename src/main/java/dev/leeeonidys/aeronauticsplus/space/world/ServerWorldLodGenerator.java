package dev.leeeonidys.aeronauticsplus.space.world;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;
import dev.leeeonidys.aeronauticsplus.space.lod.LodAltitudeProfile;
import dev.leeeonidys.aeronauticsplus.space.lod.LodRegionDiskCache;
import dev.leeeonidys.aeronauticsplus.space.lod.PredictiveFlightCorridor;
import dev.leeeonidys.aeronauticsplus.space.world.earth.Earth1to1ChunkGenerator;
import dev.leeeonidys.aeronauticsplus.space.world.earth.Earth1to1ReliefModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Parallel server-side real-world LOD sampler with persistent binary disk cache, grid-aligned
 * concentric quadtree squares (starting at 0 m under the player so there is never a gap or
 * high-altitude donut hole), and authentic TerraFirmaCraft climate/flora/bathymetry colours.
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class ServerWorldLodGenerator {
    public static final int PATCH_GRID_SIZE = 8;
    /** Grid snap step (metres) for watertight square LOD ring transitions (zero shifting cubes). */
    public static final int GRID_SNAP_METERS = 256;
    /** Coarse full-coverage fallback tier (32 m cells, 256 m/patch) generated first to prevent holes. */
    public static final int FALLBACK_LOD_LEVEL = 5;
    /** Supported LOD tiers: LOD 3 (8 m) .. LOD 10 (1024 m, ~180 km high-altitude horizon). */
    private static final int[] ALL_LOD_LEVELS = {3, 4, 5, 6, 7, 8, 9, 10};

    private static final int MAX_SENDS_PER_TICK_PER_PLAYER = 24;
    private static final int MAX_IN_FLIGHT_PATCHES = 36;
    private static final int MAX_CACHE_SIZE = 20_480;
    private static final int DISK_FLUSH_INTERVAL_TICKS = 600;
    private static final double PRUNE_SENT_DISTANCE_METERS = 195_000.0;

    private static final PredictiveFlightCorridor CORRIDOR = PredictiveFlightCorridor.defaultCorridor();
    private static final Map<PatchKey, LodVoxelPatchPayload> CACHE = new ConcurrentHashMap<>();
    private static final Set<PatchKey> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Set<PatchKey>> SENT_TO_PLAYER = new ConcurrentHashMap<>();
    private static final Map<UUID, Vector3d> LAST_PLAYER_VEL = new ConcurrentHashMap<>();
    private static final AtomicBoolean LOGGED_GEN_ERROR = new AtomicBoolean(false);
    private static final AtomicBoolean LOGGED_FIRST_PATCH = new AtomicBoolean(false);
    private static final java.util.concurrent.atomic.AtomicLong COMPLETED_PATCHES =
            new java.util.concurrent.atomic.AtomicLong();
    private static volatile int lastServerBaseLod = -1;
    private static volatile String lastGenError = "none";

    private static volatile ExecutorService workers;
    private static volatile LodRegionDiskCache diskCache;

    // Optional cached reflection handles for TFC ChunkData & fast ChunkHeightFiller
    private static volatile boolean tfcReflectionChecked = false;
    private static volatile Method tfcGetChunkDataGen;
    private static volatile Method tfcCreateAndGenerate;
    private static volatile Method tfcGetRainfall;
    private static volatile Method tfcGetTemp;
    private static volatile Method tfcGetForestType;
    private static volatile Method tfcCreateHeightFiller;
    private static volatile Method tfcSampleHeight;

    private ServerWorldLodGenerator() {
    }

    /**
     * Select the finest active LOD level based on altitude above sea level and speed.
     * Delegates to {@link LodAltitudeProfile#selectClientBaseLod(double, double)} so server
     * patch generation and client mesh rendering ALWAYS agree on {@code baseLod} (preventing
     * high-altitude holes underneath the player when climbing above 1,200 m or 3,500 m).
     */
    public static int selectBaseLodLevel(double altitudeAboveSeaMeters, double speedMetersPerSecond) {
        return LodAltitudeProfile.selectClientBaseLod(altitudeAboveSeaMeters, speedMetersPerSecond);
    }

    /** Snap a world coordinate to the nearest {@link #GRID_SNAP_METERS} grid centre. */
    public static double snapCoordinate(double coord) {
        return Math.floor(coord / GRID_SNAP_METERS) * GRID_SNAP_METERS + (GRID_SNAP_METERS * 0.5);
    }

    /**
     * Outer Chebyshev square half-extent (metres, multiple of 256) for a given {@code lodLevel}.
     * Delegates to {@link LodAltitudeProfile#squareOuterHalfExtentMeters(int)}.
     */
    public static double squareOuterHalfExtentMeters(int lodLevel) {
        return LodAltitudeProfile.squareOuterHalfExtentMeters(lodLevel);
    }

    /**
     * Inner Chebyshev square half-extent (metres) for {@code lodLevel} given {@code baseLod}.
     * Delegates to {@link LodAltitudeProfile#squareInnerHalfExtentMeters(int, int)}.
     */
    public static double squareInnerHalfExtentMeters(int lodLevel, int baseLod) {
        return LodAltitudeProfile.squareInnerHalfExtentMeters(lodLevel, baseLod);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if ((player.tickCount & 3) != 0) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        ensureWorkers(level);
        if (player.tickCount % DISK_FLUSH_INTERVAL_TICKS == 0) {
            LodRegionDiskCache dc = diskCache;
            ExecutorService exec = workers;
            if (dc != null && exec != null) {
                exec.submit(dc::flushDirty);
            }
        }

        Entity craft = player.getVehicle() != null ? player.getVehicle() : player;
        Vec3 p = craft.position();
        Vec3 vTick = craft.getDeltaMovement();
        Vector3d pos = new Vector3d(p.x, p.y, p.z);
        Vector3d vel = new Vector3d(vTick.x * 20.0, vTick.y * 20.0, vTick.z * 20.0);
        Vector3d prevVel = LAST_PLAYER_VEL.put(player.getUUID(), vel);
        Vector3d accel = prevVel != null ? vel.subtract(prevVel).multiply(5.0) : Vector3d.ZERO;

        double altitudeAboveSea = Math.max(0.0, p.y - level.getSeaLevel());
        int baseLod = selectBaseLodLevel(altitudeAboveSea, vel.magnitude());
        lastServerBaseLod = baseLod;
        String dimId = level.dimension().location().toString();
        Set<PatchKey> sent = SENT_TO_PLAYER.computeIfAbsent(player.getUUID(), id -> ConcurrentHashMap.newKeySet());

        // Prune out-of-range sent keys periodically so returning players always receive evicted patches again
        if ((player.tickCount & 63) == 0 && sent.size() > 1024) {
            double maxDistSq = PRUNE_SENT_DISTANCE_METERS * PRUNE_SENT_DISTANCE_METERS;
            sent.removeIf(k -> {
                if (!dimId.equals(k.dimensionId())) {
                    return true;
                }
                int span = PATCH_GRID_SIZE * (1 << k.lodLevel());
                double dx = (k.patchX() + 0.5) * span - p.x;
                double dz = (k.patchZ() + 0.5) * span - p.z;
                return (dx * dx + dz * dz) > maxDistSq;
            });
        }

        List<PatchCandidate> candidates = collectCandidates(dimId, pos, vel, accel, baseLod);
        int sentNow = 0;

        for (PatchCandidate c : candidates) {
            if (sent.contains(c.key)) {
                continue;
            }
            LodVoxelPatchPayload cached = CACHE.get(c.key);
            if (cached != null) {
                PacketDistributor.sendToPlayer(player, cached);
                sent.add(c.key);
                if (++sentNow >= MAX_SENDS_PER_TICK_PER_PLAYER) {
                    break;
                }
            } else if (IN_FLIGHT.size() < MAX_IN_FLIGHT_PATCHES && IN_FLIGHT.add(c.key)) {
                schedulePatchGeneration(level, c.key);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() != null) {
            SENT_TO_PLAYER.remove(event.getEntity().getUUID());
            LAST_PLAYER_VEL.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() != null) {
            SENT_TO_PLAYER.remove(event.getEntity().getUUID());
            LAST_PLAYER_VEL.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        shutdown();
    }

    public static void shutdown() {
        ExecutorService exec = workers;
        workers = null;
        if (exec != null) {
            exec.shutdownNow();
        }
        LodRegionDiskCache dc = diskCache;
        diskCache = null;
        if (dc != null) {
            dc.flushAndClear();
        }
        CACHE.clear();
        IN_FLIGHT.clear();
        SENT_TO_PLAYER.clear();
        LAST_PLAYER_VEL.clear();
        COMPLETED_PATCHES.set(0L);
        lastServerBaseLod = -1;
        lastGenError = "none";
    }

    /** Server-side LOD generator diagnostic line for /apcubic status. */
    public static String formatServerDiagnostics() {
        return String.format(java.util.Locale.ROOT,
                "ServerLOD: baseLod=%d inFlight=%d/%d cache=%d completed=%d err=%s",
                lastServerBaseLod, IN_FLIGHT.size(), MAX_IN_FLIGHT_PATCHES,
                CACHE.size(), COMPLETED_PATCHES.get(), lastGenError);
    }

    private static List<PatchCandidate> collectCandidates(
            String dimId,
            Vector3d pos,
            Vector3d vel,
            Vector3d accel,
            int baseLod) {
        double snapX = snapCoordinate(pos.x());
        double snapZ = snapCoordinate(pos.z());
        // Use HORIZONTAL speed & forward magnitude for the horizontal flight cone so vertical freefall
        // or rocket ascent never divides by vertical forwardMag and culls the 360-degree horizon!
        double horizSpeed = Math.hypot(vel.x(), vel.z());
        Vector3d predicted = CORRIDOR.predictPosition(pos, vel, accel, 4.0);
        Vector3d forward = predicted.subtract(pos);
        double horizForwardMag = Math.hypot(forward.x(), forward.z());
        double halfCone = CORRIDOR.reachableConeHalfAngleRadians(horizSpeed);

        List<PatchCandidate> result = new ArrayList<>();
        double altEst = Math.max(0.0, pos.y() - 63.0);
        for (int lod : ALL_LOD_LEVELS) {
            if (lod < baseLod) {
                continue;
            }
            // Only stream ultra-long-range L9 (90 km) and L10 (180 km) at altitude / high speed (0 cost on ground!)
            if (lod == 9 && altEst < 350.0 && horizSpeed < 60.0) {
                continue;
            }
            if (lod >= 10 && altEst < 1_200.0 && horizSpeed < 150.0) {
                continue;
            }
            int cellSize = 1 << lod;
            int span = PATCH_GRID_SIZE * cellSize;
            int activeFallbackLod = LodAltitudeProfile.activeFallbackLod(baseLod);
            // Always cover 0..outerHalf for the active fallback tier so there is NEVER a hole under the player!
            double innerHalf = (lod == activeFallbackLod) ? 0.0 : squareInnerHalfExtentMeters(lod, baseLod);
            double outerHalf = squareOuterHalfExtentMeters(lod);
            int radiusPatches = (int) Math.ceil(outerHalf / span) + 1;

            int basePx = Math.floorDiv((int) Math.floor(snapX), span);
            int basePz = Math.floorDiv((int) Math.floor(snapZ), span);

            for (int dx = -radiusPatches; dx <= radiusPatches; dx++) {
                for (int dz = -radiusPatches; dz <= radiusPatches; dz++) {
                    int px = basePx + dx;
                    int pz = basePz + dz;
                    double cx = (px + 0.5) * span;
                    double cz = (pz + 0.5) * span;
                    double boxDist = Math.max(Math.abs(cx - snapX), Math.abs(cz - snapZ));
                    if (boxDist + span < innerHalf || boxDist - span > outerHalf) {
                        continue;
                    }
                    double euclid = Math.hypot(cx - pos.x(), cz - pos.z());
                    // Prioritize active fallback tier directly beneath the player first so ground fills immediately
                    double priority = (lod == activeFallbackLod && euclid < outerHalf) ? (euclid * 0.25) : euclid;
                    if (horizSpeed > 35.0 && horizForwardMag > 1.0 && euclid > 512.0) {
                        double cosA = ((cx - pos.x()) * forward.x() + (cz - pos.z()) * forward.z())
                                / (euclid * horizForwardMag);
                        if (cosA < Math.cos(Math.min(Math.PI, halfCone + 0.35))) {
                            continue;
                        }
                        priority *= (1.0 - 0.5 * cosA);
                    }
                    result.add(new PatchCandidate(new PatchKey(dimId, lod, px, pz), priority));
                }
            }
        }
        result.sort(Comparator.comparingDouble(PatchCandidate::priority));
        return result;
    }

    private static void schedulePatchGeneration(ServerLevel level, PatchKey key) {
        ExecutorService exec = workers;
        if (exec == null) {
            IN_FLIGHT.remove(key);
            return;
        }
        ServerChunkCache chunkSource = level.getChunkSource();
        ChunkGenerator generator = chunkSource.getGenerator();
        RandomState randomState = chunkSource.randomState();
        int seaLevel = level.getSeaLevel();

        exec.submit(() -> {
            long startNs = System.nanoTime();
            try {
                LodRegionDiskCache dc = diskCache;
                if (dc != null) {
                    Optional<LodRegionDiskCache.CachedPatch> hit =
                            dc.get(key.dimensionId(), key.lodLevel(), key.patchX(), key.patchZ());
                    if (hit.isPresent()) {
                        LodRegionDiskCache.CachedPatch cp = hit.get();
                        CACHE.put(key, new LodVoxelPatchPayload(
                                cp.dimensionId(), cp.lodLevel(), cp.patchX(), cp.patchZ(),
                                cp.cellSizeMeters(), cp.gridSize(), cp.seaLevel(), cp.heights(), cp.rgbColors()));
                        return;
                    }
                }

                int cellSize = 1 << key.lodLevel();
                int originX = key.patchX() * PATCH_GRID_SIZE * cellSize;
                int originZ = key.patchZ() * PATCH_GRID_SIZE * cellSize;
                int count = PATCH_GRID_SIZE * PATCH_GRID_SIZE;
                int[] heights = new int[count];
                int[] colors = new int[count];
                Map<Long, Object> tfcChunkCache = new HashMap<>();
                Map<Long, Object> tfcHeightFillerCache = new HashMap<>();

                for (int iz = 0; iz < PATCH_GRID_SIZE; iz++) {
                    int zBase = originZ + iz * cellSize;
                    for (int ix = 0; ix < PATCH_GRID_SIZE; ix++) {
                        int xBase = originX + ix * cellSize;
                        int idx = iz * PATCH_GRID_SIZE + ix;

                        int cx = xBase + (cellSize / 2);
                        int cz = zBase + (cellSize / 2);
                        if (generator instanceof Earth1to1ChunkGenerator earthGen) {
                            // True 1:1 Earth relief (-11 034 m .. +8 849 m) directly from tectonic model
                            Earth1to1ReliefModel.EarthSample sample = earthGen.sampleTrue1to1(randomState, cx, cz);
                            int trueY = (int) Math.floor(sample.elevationMeters());
                            heights[idx] = Math.max(trueY, seaLevel);
                            int r = Math.max(0, Math.min(255, Math.round(sample.red() * 255.0f)));
                            int g = Math.max(0, Math.min(255, Math.round(sample.green() * 255.0f)));
                            int b = Math.max(0, Math.min(255, Math.round(sample.blue() * 255.0f)));
                            colors[idx] = (r << 16) | (g << 8) | b;
                            continue;
                        }

                        int rawY;
                        if (key.lodLevel() >= 5) {
                            int q = Math.max(1, cellSize / 4);
                            int y1 = sampleHeightFast(generator, level, randomState, xBase + q, zBase + q, tfcHeightFillerCache);
                            int y2 = sampleHeightFast(generator, level, randomState, xBase + cellSize - q, zBase + cellSize - q, tfcHeightFillerCache);
                            rawY = (y1 + y2) / 2;
                        } else {
                            rawY = sampleHeightFast(generator, level, randomState, cx, cz, tfcHeightFillerCache);
                        }
                        heights[idx] = Math.max(rawY, seaLevel);
                        colors[idx] = sampleRichSurfaceColor(generator, randomState, cx, rawY, cz, seaLevel, tfcChunkCache);
                    }
                }
                if (CACHE.size() >= MAX_CACHE_SIZE) {
                    CACHE.clear();
                }
                LodVoxelPatchPayload payload = new LodVoxelPatchPayload(
                        key.dimensionId(), key.lodLevel(), key.patchX(), key.patchZ(),
                        cellSize, PATCH_GRID_SIZE, seaLevel, heights, colors);
                CACHE.put(key, payload);
                COMPLETED_PATCHES.incrementAndGet();
                if (dc != null) {
                    dc.put(new LodRegionDiskCache.CachedPatch(
                            key.dimensionId(), key.lodLevel(), key.patchX(), key.patchZ(),
                            cellSize, PATCH_GRID_SIZE, seaLevel, heights, colors));
                }
                if (LOGGED_FIRST_PATCH.compareAndSet(false, true)) {
                    long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                    AeronauticsPlus.LOGGER.info("AP ServerWorldLodGenerator v2 active: first patch in {} ms for {} ({})",
                            elapsedMs, key.dimensionId(), generator.getClass().getSimpleName());
                }
            } catch (Throwable t) {
                lastGenError = t.getClass().getSimpleName() + ": " + t.getMessage();
                if (LOGGED_GEN_ERROR.compareAndSet(false, true)) {
                    AeronauticsPlus.LOGGER.warn("AP ServerWorldLodGenerator failed on {} ({}): {}",
                            key.dimensionId(), generator.getClass().getSimpleName(), t.toString());
                }
            } finally {
                IN_FLIGHT.remove(key);
            }
        });
    }

    /**
     * Rich, natural surface colour from real TFC {@code ChunkData} (temperature, rainfall, forest,
     * seabed bathymetry, beaches, alpine rock/snow) or vanilla {@code BiomeSource} with subtle
     * natural micro-variation so landscapes never look like flat plastic tiles.
     */
    private static int sampleRichSurfaceColor(
            ChunkGenerator generator,
            RandomState randomState,
            int wx,
            int rawY,
            int wz,
            int seaLevel,
            Map<Long, Object> tfcChunkCache) {
        // Subtle deterministic ±4% micro-variation per coordinate
        long hash = (wx * 0x9E3779B97F4A7C15L) ^ (wz * 0xC2B2AE3D27D4EB4FL);
        hash = (hash ^ (hash >>> 30)) * 0xBF58476D1CE4E5B9L;
        double jitter = 0.96 + (((hash >>> 40) & 0xFF) / 255.0) * 0.08;

        // 1. Water / Ocean with real bathymetry shading (deep slate -> coastal teal, NO neon blue!)
        if (rawY <= seaLevel) {
            int depth = Math.max(0, seaLevel - rawY);
            double t = Math.min(1.0, depth / 28.0);
            int r = (int) ((56 * (1.0 - t) + 26 * t) * jitter);
            int g = (int) ((118 * (1.0 - t) + 64 * t) * jitter);
            int b = (int) ((138 * (1.0 - t) + 102 * t) * jitter);
            return clampRgb(r, g, b);
        }

        int altAboveSea = rawY - seaLevel;

        // 2. Try authentic TerraFirmaCraft ChunkData climate & forest colours
        Integer tfcCol = trySampleTfcColor(generator, wx, rawY, wz, altAboveSea, jitter, tfcChunkCache);
        if (tfcCol != null) {
            return tfcCol;
        }

        // 3. Vanilla / generic modded BiomeSource fallback
        try {
            Holder<Biome> holder = generator.getBiomeSource().getNoiseBiome(
                    QuartPos.fromBlock(wx),
                    QuartPos.fromBlock(rawY),
                    QuartPos.fromBlock(wz),
                    randomState.sampler());
            Biome biome = holder.value();
            if (biome.coldEnoughToSnow(new BlockPos(wx, rawY, wz))) {
                return applyJitter(0xE2EAF2, jitter);
            }
            if (altAboveSea > 92) {
                return applyJitter(0x7C8084, jitter);
            }
            if (altAboveSea <= 2) {
                return applyJitter(0xC6B88E, jitter);
            }
            return applyJitter(biome.getGrassColor(wx, wz), jitter);
        } catch (Throwable ignored) {
            return applyJitter(0x557D3E, jitter);
        }
    }

    private static Integer trySampleTfcColor(
            ChunkGenerator generator,
            int wx,
            int rawY,
            int wz,
            int altAboveSea,
            double jitter,
            Map<Long, Object> tfcChunkCache) {
        initTfcReflection(generator);
        if (tfcGetChunkDataGen == null || tfcCreateAndGenerate == null) {
            return null;
        }
        try {
            int cx = wx >> 4;
            int cz = wz >> 4;
            long ck = ChunkPos.asLong(cx, cz);
            Object chunkData = tfcChunkCache.get(ck);
            if (chunkData == null) {
                Object cdg = tfcGetChunkDataGen.invoke(generator);
                chunkData = tfcCreateAndGenerate.invoke(cdg, new ChunkPos(cx, cz));
                tfcChunkCache.put(ck, chunkData);
            }
            int lx = wx & 15;
            int lz = wz & 15;
            float tempC = ((Number) tfcGetTemp.invoke(chunkData, lx, lz)).floatValue();
            float rainMm = ((Number) tfcGetRainfall.invoke(chunkData, lx, lz)).floatValue();
            String forest = String.valueOf(tfcGetForestType.invoke(chunkData));

            // Real TFC/tropospheric altitude lapse rate (~1.6°C per 100 m in TFC scale; was 0.16f = 16°C/100m!)
            // Snow requires BOTH sub-freezing local temperature AND sufficient precipitation — no fake white caps on warm cliffs.
            float localTemp = tempC - (altAboveSea * 0.016f);
            if (localTemp < -2.0f && rainMm > 60.0f) {
                return applyJitter(0xE4ECF4, jitter); // True snow peak
            }
            if (altAboveSea > 95) {
                return applyJitter(0x7A7E82, jitter); // Bare alpine rock (no fake snow)
            }
            if (altAboveSea <= 2 && rainMm < 360.0f) {
                return applyJitter(0xC5B58C, jitter); // Sandy TFC shoreline
            }
            if (rainMm < 110.0f) {
                return applyJitter(tempC > 12.0f ? 0xC8B07C : 0x9E9672, jitter); // Desert / cold dry steppe
            }
            if (rainMm < 200.0f) {
                return applyJitter(0x939856, jitter); // Dry savanna / scrubland
            }
            boolean denseForest = !"NONE".equals(forest) && !"SPARSE".equals(forest);
            if (localTemp < 3.0f) {
                return applyJitter(denseForest ? 0x35583C : 0x5C7552, jitter); // Boreal conifer / taiga
            }
            if (denseForest) {
                // Lush TFC broadleaf / rainforest canopy (distinct dark forest green!)
                int base = (rainMm > 340.0f && localTemp > 18.0f) ? 0x2B6329 : 0x386930;
                return applyJitter(base, jitter);
            }
            // Open TFC grassland / meadow varied smoothly by moisture
            double wet = Math.min(1.0, (rainMm - 200.0) / 250.0);
            int r = (int) ((108 * (1.0 - wet) + 74 * wet) * jitter);
            int g = (int) ((142 * (1.0 - wet) + 134 * wet) * jitter);
            int b = (int) ((68 * (1.0 - wet) + 56 * wet) * jitter);
            return clampRgb(r, g, b);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void initTfcReflection(ChunkGenerator generator) {
        if (tfcReflectionChecked) {
            return;
        }
        synchronized (ServerWorldLodGenerator.class) {
            if (tfcReflectionChecked) {
                return;
            }
            try {
                if ("TFCChunkGenerator".equals(generator.getClass().getSimpleName())) {
                    Method getCdg = generator.getClass().getMethod("chunkDataGenerator");
                    Class<?> cdgClass = Class.forName("net.dries007.tfc.world.chunkdata.ChunkDataGenerator");
                    Class<?> cdClass = Class.forName("net.dries007.tfc.world.chunkdata.ChunkData");
                    tfcCreateAndGenerate = cdgClass.getMethod("createAndGenerate", ChunkPos.class);
                    tfcGetRainfall = cdClass.getMethod("getAverageRainfall", int.class, int.class);
                    tfcGetTemp = cdClass.getMethod("getAverageSeaLevelTemp", int.class, int.class);
                    tfcGetForestType = cdClass.getMethod("getForestType");
                    tfcGetChunkDataGen = getCdg;
                    Class<?> hfClass = Class.forName("net.dries007.tfc.world.ChunkHeightFiller");
                    tfcCreateHeightFiller = generator.getClass().getMethod("createHeightFillerForChunk", ChunkPos.class);
                    tfcSampleHeight = hfClass.getMethod("sampleHeight", int.class, int.class);
                }
            } catch (Throwable ignored) {
                tfcGetChunkDataGen = null;
                tfcCreateHeightFiller = null;
            } finally {
                tfcReflectionChecked = true;
            }
        }
    }

    /** Fast cached height lookup: reuses TFC ChunkHeightFiller per ChunkPos (4x faster at LOD 3!). */
    private static int sampleHeightFast(
            ChunkGenerator generator,
            ServerLevel level,
            RandomState randomState,
            int wx,
            int wz,
            Map<Long, Object> tfcHeightFillerCache) {
        initTfcReflection(generator);
        if (tfcCreateHeightFiller != null && tfcSampleHeight != null) {
            try {
                int cx = wx >> 4;
                int cz = wz >> 4;
                long ck = ChunkPos.asLong(cx, cz);
                Object filler = tfcHeightFillerCache.get(ck);
                if (filler == null) {
                    filler = tfcCreateHeightFiller.invoke(generator, new ChunkPos(cx, cz));
                    tfcHeightFillerCache.put(ck, filler);
                }
                return ((Number) tfcSampleHeight.invoke(filler, wx, wz)).intValue();
            } catch (Throwable ignored) {
                // Fall back to standard ChunkGenerator.getBaseHeight
            }
        }
        return generator.getBaseHeight(wx, wz, Heightmap.Types.WORLD_SURFACE_WG, level, randomState);
    }

    private static int applyJitter(int rgb, double jitter) {
        int r = (int) (((rgb >> 16) & 0xFF) * jitter);
        int g = (int) (((rgb >> 8) & 0xFF) * jitter);
        int b = (int) ((rgb & 0xFF) * jitter);
        return clampRgb(r, g, b);
    }

    private static int clampRgb(int r, int g, int b) {
        int cr = Math.max(0, Math.min(255, r));
        int cg = Math.max(0, Math.min(255, g));
        int cb = Math.max(0, Math.min(255, b));
        return (cr << 16) | (cg << 8) | cb;
    }

    private static void ensureWorkers(ServerLevel level) {
        if (workers != null && diskCache != null) {
            return;
        }
        synchronized (ServerWorldLodGenerator.class) {
            if (diskCache == null) {
                Path cacheRoot = level.getServer().getWorldPath(LevelResource.ROOT)
                        .resolve("data").resolve("ap_lod_v3");
                diskCache = new LodRegionDiskCache(cacheRoot);
            }
            if (workers == null) {
                int threads = Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
                AtomicInteger idx = new AtomicInteger(1);
                workers = Executors.newFixedThreadPool(threads, r -> {
                    Thread t = new Thread(r, "ap-server-lod-" + idx.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                });
            }
        }
    }

    public record PatchKey(String dimensionId, int lodLevel, int patchX, int patchZ) {
    }

    private record PatchCandidate(PatchKey key, double priority) {
    }
}
