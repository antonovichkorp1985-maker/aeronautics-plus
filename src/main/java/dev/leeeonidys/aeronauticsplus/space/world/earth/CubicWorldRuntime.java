package dev.leeeonidys.aeronauticsplus.space.world.earth;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubePos;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicEarthTerrainGenerator;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicRegionDiskCache;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicSection;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicWorldStorage;
import dev.leeeonidys.aeronauticsplus.space.cubic.PlanetaryEnvironmentPhysics;
import dev.leeeonidys.aeronauticsplus.space.cubic.SparseSectionStats;
import dev.leeeonidys.aeronauticsplus.space.cubic.VerticalZoneManager;
import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Non-destructive 3D Cubic Chunks runtime & 1:1 planetary telemetry for TFC / Overworld worlds.
 *
 * <p>Never overwrites live TFC chunks with destructive {@code setBlock(AIR)} calls and never
 * traps falling players in stratum-teleport loops. Live terrain comes continuously from
 * {@code Tfc1to1HeightScaleMixin} (matching Voxel LOD 1:1), while players and aircraft can fly
 * freely up to {@code +100 000+ m} in native 64-bit {@code double} coordinates.</p>
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class CubicWorldRuntime {
    private static final int STREAM_HORIZ_RADIUS = 3;
    private static final int STREAM_VERT_RADIUS = 2;
    private static final int FLUSH_INTERVAL_TICKS = 600;

    private static final CubicWorldStorage STORAGE = new CubicWorldStorage();
    private static final Map<UUID, Integer> PLAYER_OFFSET_Y = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> PLAYER_LAST_SHIFT_TICK = new ConcurrentHashMap<>();
    private static volatile CubicRegionDiskCache diskCache;

    private CubicWorldRuntime() {
    }

    /** Active Floating-Origin Y offset (metres) for {@code player} (0 = surface Overworld). */
    public static int activeOffsetY(ServerPlayer player) {
        return player == null ? 0 : PLAYER_OFFSET_Y.getOrDefault(player.getUUID(), 0);
    }

    /** True 32-bit planetary Y coordinate (metres) for {@code player}. */
    public static double truePlanetaryY(ServerPlayer player) {
        return player.getY() + activeOffsetY(player);
    }

    /** Returns {@code true} if {@code level} has 1:1 planetary scale enabled. */
    public static boolean isCubicPlanetaryLevel(ServerLevel level) {
        return level != null && (Earth1to1World.isEarth1to1(level)
                || level.getChunkSource().getGenerator() instanceof Earth1to1ChunkGenerator
                || (level.dimension().equals(Level.OVERWORLD) && PlanetaryScaleSettings.is1to1Enabled(level)));
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (!isCubicPlanetaryLevel(level)) {
            return;
        }
        ensureDiskCache(level);

        // Seamless continuous deep-crust Floating-Origin transitions (down to Kola -12,262 m / Mariana -11,034 m)
        if (level.dimension().equals(Level.OVERWORLD) && level.getMinBuildHeight() <= -1_024) {
            int curOffset = activeOffsetY(player);
            if (curOffset < 0 && player.getY() >= level.getSeaLevel() - 32.0) {
                // Player teleported or respawned back on the surface: reset deep offset cleanly instead of pulling underground
                PLAYER_OFFSET_Y.put(player.getUUID(), 0);
                PLAYER_LAST_SHIFT_TICK.remove(player.getUUID());
                PacketDistributor.sendToPlayer(player, new CubicStratumSyncPayload(
                        level.dimension().location().toString(), 0, 0));
            } else {
                long now = level.getGameTime();
                long lastShift = PLAYER_LAST_SHIFT_TICK.getOrDefault(player.getUUID(), -100L);
                boolean emergencyVoidRescue = player.getY() < level.getMinBuildHeight();
                if (emergencyVoidRescue || (now - lastShift) >= 20L) {
                    VerticalZoneManager.DeepShift shift =
                            VerticalZoneManager.checkContinuousDeepStep(curOffset, player.getY());
                    if (shift.shifted()) {
                        PLAYER_OFFSET_Y.put(player.getUUID(), shift.newOffsetY());
                        PLAYER_LAST_SHIFT_TICK.put(player.getUUID(), now);
                        int zoneIdx = VerticalZoneManager.zoneForTrueY(
                                (int) Math.floor(shift.newLocalY() + shift.newOffsetY()));
                        PacketDistributor.sendToPlayer(player, new CubicStratumSyncPayload(
                                level.dimension().location().toString(), zoneIdx, shift.newOffsetY()));
                        player.teleportTo(level, player.getX(), shift.newLocalY(), player.getZ(),
                                player.getYRot(), player.getXRot());
                    }
                }
            }
        }

        double trueY = truePlanetaryY(player);
        if ((level.getGameTime() % 10L) == 0L) {
            long seed = level.getSeed();
            String dimId = level.dimension().location().toString();
            CubePos focus = CubePos.fromWorldMeters(player.getX(), trueY, player.getZ());
            STORAGE.ensureWindowAround(focus, STREAM_HORIZ_RADIUS, STREAM_VERT_RADIUS, pos -> {
                CubicRegionDiskCache dc = diskCache;
                if (dc != null) {
                    Optional<CubicSection> cached = dc.get(dimId, pos);
                    if (cached.isPresent()) {
                        return cached.get();
                    }
                }
                return CubicEarthTerrainGenerator.generateCube(seed, pos);
            });
        }

        // First-principles deep ocean hydrostatic pressure & geothermal crust heat for Survival players
        if ((level.getGameTime() % 20L) == 0L && !player.isCreative() && !player.isSpectator()) {
            double depthBelowSea = Math.max(0.0, level.getSeaLevel() - trueY);
            if (depthBelowSea >= 16.0) {
                boolean insideCraft = player.getVehicle() != null;
                PlanetaryEnvironmentPhysics.EnvironmentHazard hazard =
                        PlanetaryEnvironmentPhysics.evaluate(depthBelowSea, player.isUnderWater(), insideCraft);
                if (hazard.barotraumaDamagePerSec() > 0.0f) {
                    player.hurt(level.damageSources().drown(), hazard.barotraumaDamagePerSec());
                } else if (hazard.thermalDamagePerSec() > 0.0f) {
                    player.hurt(level.damageSources().onFire(), hazard.thermalDamagePerSec());
                }
            }
        }

        if ((level.getGameTime() % FLUSH_INTERVAL_TICKS) == 0L) {
            CubicRegionDiskCache dc = diskCache;
            if (dc != null) {
                dc.flushDirty();
            }
        }
    }

    @SubscribeEvent
    public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !isCubicPlanetaryLevel(level)) {
            return;
        }
        recordBlockMutation(level, event.getPos(), event.getPlacedBlock());
    }

    @SubscribeEvent
    public static void onBlockBroken(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !isCubicPlanetaryLevel(level)) {
            return;
        }
        recordBlockMutation(level, event.getPos(), Blocks.AIR.defaultBlockState());
        if (event.getPlayer() instanceof ServerPlayer player && !player.isCreative()) {
            int offsetY = activeOffsetY(player);
            if (offsetY < 0) {
                int trueY = event.getPos().getY() + offsetY;
                double depthM = Math.max(0.0, level.getSeaLevel() - trueY);
                if (depthM >= 1_000.0 && !event.getState().isAir() && event.getState().getFluidState().isEmpty()) {
                    var sample = dev.leeeonidys.aeronauticsplus.space.cubic.DeepStrataGeochemistry.sampleAt(
                            level.getSeed(), event.getPos().getX(), trueY, event.getPos().getZ(), depthM);
                    if (sample.inMineralSeam()) {
                        var rl = net.minecraft.resources.ResourceLocation.tryParse(sample.depositBlockId());
                        if (rl != null) {
                            net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(rl)
                                    .filter(item -> item != net.minecraft.world.item.Items.AIR)
                                    .ifPresent(item -> net.minecraft.world.level.block.Block.popResource(
                                            level, event.getPos(), new net.minecraft.world.item.ItemStack(item)));
                        }
                        var prov = sample.province();
                        player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                                "[%.0fm | %s] Deep vein: %s (%s) + %s",
                                depthM, sample.facies().shortLabel(),
                                prov.primaryFormula(), prov.primaryFamily(), prov.secondaryFormula())), true);
                    }
                }
            }
        }
    }

    private static void recordBlockMutation(ServerLevel level, BlockPos pos, BlockState state) {
        ensureDiskCache(level);
        CubePos cubePos = CubePos.fromBlock(pos.getX(), pos.getY(), pos.getZ());
        long seed = level.getSeed();
        String dimId = level.dimension().location().toString();
        CubicSection sec = STORAGE.getOrGenerate(cubePos, p -> {
            CubicRegionDiskCache dc = diskCache;
            if (dc != null) {
                Optional<CubicSection> hit = dc.get(dimId, p);
                if (hit.isPresent()) {
                    return hit.get();
                }
            }
            return CubicEarthTerrainGenerator.generateCube(seed, p);
        });
        sec.set(pos.getX() & CubePos.CUBE_MASK, pos.getY() & CubePos.CUBE_MASK, pos.getZ() & CubePos.CUBE_MASK,
                materialByteOf(state));
        CubicRegionDiskCache dc = diskCache;
        if (dc != null) {
            dc.put(dimId, sec);
        }
    }

    private static byte materialByteOf(BlockState state) {
        if (state.isAir()) return CubicSection.MAT_AIR;
        if (state.is(Blocks.WATER)) return CubicSection.MAT_WATER;
        if (state.is(Blocks.DEEPSLATE)) return CubicSection.MAT_DEEPSLATE;
        if (state.is(Blocks.DIRT)) return CubicSection.MAT_DIRT;
        if (state.is(Blocks.GRASS_BLOCK)) return CubicSection.MAT_GRASS;
        if (state.is(Blocks.SAND)) return CubicSection.MAT_SAND;
        if (state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.SNOW)) return CubicSection.MAT_SNOW;
        if (state.is(Blocks.ICE) || state.is(Blocks.PACKED_ICE)) return CubicSection.MAT_ICE;
        return CubicSection.MAT_STONE;
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PLAYER_OFFSET_Y.put(player.getUUID(), 0);
            PacketDistributor.sendToPlayer(player, new CubicStratumSyncPayload(
                    player.serverLevel().dimension().location().toString(), 0, 0));
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() != null) {
            PLAYER_OFFSET_Y.remove(event.getEntity().getUUID());
            PLAYER_LAST_SHIFT_TICK.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PLAYER_OFFSET_Y.put(player.getUUID(), 0);
            PLAYER_LAST_SHIFT_TICK.remove(player.getUUID());
            PacketDistributor.sendToPlayer(player, new CubicStratumSyncPayload(
                    player.serverLevel().dimension().location().toString(), 0, 0));
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PLAYER_OFFSET_Y.put(player.getUUID(), 0);
            PLAYER_LAST_SHIFT_TICK.remove(player.getUUID());
            PacketDistributor.sendToPlayer(player, new CubicStratumSyncPayload(
                    player.serverLevel().dimension().location().toString(), 0, 0));
        }
    }

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        long seed = event.getServer().getWorldData().worldGenOptions().seed();
        PlanetaryScaleSettings.setActiveServerState(
                PlanetaryScaleSettings.isPendingCreateWorldEnabled(), seed);
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(Level.OVERWORLD)) {
            boolean enabled = PlanetaryScaleSettings.is1to1Enabled(level);
            PlanetaryScaleSettings.setActiveServerState(enabled, level.getSeed());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        shutdown();
    }

    public static void shutdown() {
        PlanetaryScaleSettings.clearActiveServerState();
        CubicRegionDiskCache dc = diskCache;
        diskCache = null;
        if (dc != null) {
            dc.flushAndClear();
        }
        STORAGE.clear();
        PLAYER_OFFSET_Y.clear();
        PLAYER_LAST_SHIFT_TICK.clear();
    }

    private static void ensureDiskCache(ServerLevel level) {
        if (diskCache == null && level.getServer() != null) {
            Path dir = level.getServer().getWorldPath(LevelResource.ROOT).resolve("aeronauticsplus_cubic");
            diskCache = new CubicRegionDiskCache(dir);
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("apcubic")
                .then(Commands.literal("status").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ServerLevel level = player.serverLevel();
                    CubePos cube = CubePos.fromWorldMeters(player.getX(), player.getY(), player.getZ());
                    ChunkGenerator gen = level.getChunkSource().getGenerator();
                    RandomState rs = level.getChunkSource().randomState();
                    int realSurfY = gen.getBaseHeight(
                            (int) Math.floor(player.getX()),
                            (int) Math.floor(player.getZ()),
                            Heightmap.Types.WORLD_SURFACE_WG, level, rs);
                    boolean fsPlates = ChemModIntegration.isTectonicPlateEnginePresent();
                    CubicRegionDiskCache dc = diskCache;
                    double trueYExact = truePlanetaryY(player);
                    int trueY = (int) Math.floor(trueYExact);
                    CubePos trueCube = CubePos.fromWorldMeters(player.getX(), trueYExact, player.getZ());
                    VerticalZoneManager.ZoneAddress zoneAddr = VerticalZoneManager.resolve(
                            (int) Math.floor(player.getX()), trueY, (int) Math.floor(player.getZ()));
                    double depthBelowSea = Math.max(0.0, level.getSeaLevel() - trueYExact);
                    ChemModIntegration.PlanetaryInteriorSnapshot interior =
                            ChemModIntegration.samplePlanetaryInterior(depthBelowSea);
                    var geoSample = dev.leeeonidys.aeronauticsplus.space.cubic.DeepStrataGeochemistry.sampleAt(
                            level.getSeed(), (int) Math.floor(player.getX()), trueY, (int) Math.floor(player.getZ()),
                            depthBelowSea);
                    var prov = geoSample.province();
                    String msg = String.format(Locale.ROOT,
                            "AP Cubic 1:1 | dim=%s | Y=%.1fm (surface=%dm, range=[%d..%d]) | zone=%d (localY=%d) | cube=(%d,%d,%d)\n"
                                    + "Storage: cubes=%d heap=%.2f MiB diskRegions=%d | Tectonics=%s | 1:1=%s\n"
                                    + "Interior: depth=%.0fm layer=%s facies=%s T=%.1fC P=%.1fMPa | Vein: %s (%s) + %s\n"
                                    + "COW Sparse: air=%d solid=%d cow=%d saved~%.2f MiB\n"
                                    + "%s",
                            level.dimension().location(),
                            trueYExact, realSurfY,
                            level.getMinBuildHeight(), level.getMaxBuildHeight(),
                            zoneAddr.zoneIndex(), zoneAddr.localY(),
                            trueCube.cx(), trueCube.cy(), trueCube.cz(),
                            STORAGE.loadedCubeCount(),
                            STORAGE.estimatedHeapBytes() / (1024.0 * 1024.0),
                            dc == null ? 0 : dc.loadedRegionCount(),
                            fsPlates ? "FundamentalScience" : "Standalone",
                            PlanetaryScaleSettings.isActiveServer1to1() ? "ON" : "OFF",
                            depthBelowSea, interior.layerName(), geoSample.facies().shortLabel(),
                            interior.temperatureCelsius(), interior.pressureMPa(),
                            prov.primaryFormula(), prov.primaryFamily(), prov.secondaryFormula(),
                            SparseSectionStats.pooledEmptyCount() + SparseSectionStats.compactedToEmptyCount(),
                            SparseSectionStats.compactedUniformSolidCount(),
                            SparseSectionStats.copyOnWritePromotions(),
                            SparseSectionStats.estimatedSavedBytes() / (1024.0 * 1024.0),
                            dev.leeeonidys.aeronauticsplus.space.world.ServerWorldLodGenerator.formatServerDiagnostics());
                    ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                    return 1;
                }))
                .then(Commands.literal("depth")
                        .then(Commands.argument("meters", IntegerArgumentType.integer(0, 6_371_000))
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    int depthM = IntegerArgumentType.getInteger(ctx, "meters");
                                    int targetTrueY = player.serverLevel().getSeaLevel() - depthM;
                                    VerticalZoneManager.ZoneAddress addr = VerticalZoneManager.resolve(
                                            (int) Math.floor(player.getX()), targetTrueY, (int) Math.floor(player.getZ()));
                                    ChemModIntegration.PlanetaryInteriorSnapshot interior =
                                            ChemModIntegration.samplePlanetaryInterior(depthM);
                                    double oceanHydroMPa = ChemModIntegration.hydrostaticPressureMPa(
                                            depthM, 1_030.0, 9.80665);
                                    ChemModIntegration.DeepBoreholeSnapshot steelDrill =
                                            ChemModIntegration.evaluateDeepBoreholeDrilling(
                                                    depthM, 18.0, 7_850.0, 700.0, 1_350.0, 2_750.0, 10.0);
                                    ChemModIntegration.DeepBoreholeSnapshot tiDrill =
                                            ChemModIntegration.evaluateDeepBoreholeDrilling(
                                                    depthM, 18.0, 4_500.0, 880.0, 1_350.0, 2_750.0, 10.0);
                                    String msg = String.format(Locale.ROOT,
                                            "Planetary Depth %d m (trueY=%d m) | zone=%d (offset=%d, localY=%d, 12bitSafe=%s) | cube=(%d,%d,%d)\n"
                                                    + "Interior (%s): layer=%s | T=%.1f C (%.1f K) | Litho P=%.1f MPa | Ocean Hydro P=%.1f MPa | rho=%.0f kg/m3\n"
                                                    + "Borehole: steel=%.0f MPa (snaps=%s) | titanium=%.0f MPa (snaps=%s) | plasticCreep=%s",
                                            depthM, targetTrueY,
                                            addr.zoneIndex(), addr.zoneOffsetY(), addr.localY(),
                                            VerticalZoneManager.isBlockPosLongSafe(addr.localY()),
                                            addr.cubePos().cx(), addr.cubePos().cy(), addr.cubePos().cz(),
                                            interior.fromChemMod() ? "FundamentalScience" : "Standalone",
                                            interior.layerName(),
                                            interior.temperatureCelsius(), interior.temperatureK(),
                                            interior.pressureMPa(), oceanHydroMPa, interior.densityKgPerM3(),
                                            steelDrill.drillStringTensileStressMPa(), steelDrill.drillStringSnapsUnderSelfWeight(),
                                            tiDrill.drillStringTensileStressMPa(), tiDrill.drillStringSnapsUnderSelfWeight(),
                                            steelDrill.boreholeClosesByPlasticCreep());
                                    ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                                    return 1;
                                })))
                .then(Commands.literal("zone")
                        .then(Commands.argument("index", IntegerArgumentType.integer(-4, 25))
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    int zoneIdx = IntegerArgumentType.getInteger(ctx, "index");
                                    int offsetY = VerticalZoneManager.zoneOffsetY(zoneIdx);
                                    PLAYER_OFFSET_Y.put(player.getUUID(), offsetY);
                                    PacketDistributor.sendToPlayer(player, new CubicStratumSyncPayload(
                                            player.serverLevel().dimension().location().toString(),
                                            zoneIdx, offsetY));
                                    ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                                            "Active vertical Floating-Origin zone set to %d (offsetY=%+d m, trueY=%.1f m)",
                                            zoneIdx, offsetY, player.getY() + offsetY)), false);
                                    return 1;
                                })))
                .then(Commands.literal("tp")
                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("y", IntegerArgumentType.integer(-16_000, 120_000))
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(ctx -> {
                                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                                    int x = IntegerArgumentType.getInteger(ctx, "x");
                                                    int y = IntegerArgumentType.getInteger(ctx, "y");
                                                    int z = IntegerArgumentType.getInteger(ctx, "z");
                                                    player.teleportTo(player.serverLevel(),
                                                            x + 0.5, y, z + 0.5, player.getYRot(), player.getXRot());
                                                    return 1;
                                                })))))
                .then(Commands.literal("surface").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ServerLevel level = player.serverLevel();
                    int surfY = level.getChunkSource().getGenerator().getBaseHeight(
                            (int) Math.floor(player.getX()),
                            (int) Math.floor(player.getZ()),
                            Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
                    double safeY = Math.max(surfY, level.getSeaLevel()) + 15.0;
                    PLAYER_OFFSET_Y.put(player.getUUID(), 0);
                    PacketDistributor.sendToPlayer(player, new CubicStratumSyncPayload(
                            level.dimension().location().toString(), 0, 0));
                    player.teleportTo(level, player.getX(), safeY, player.getZ(), player.getYRot(), player.getXRot());
                    ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                            "Teleported above live surface: Y=%.1f m (surface=%d m)", safeY, surfY)), false);
                    return 1;
                }))
                .then(Commands.literal("belts")
                        .then(Commands.argument("altKm", IntegerArgumentType.integer(0, 500_000))
                                .executes(ctx -> reportBelts(ctx.getSource(), "earth",
                                        IntegerArgumentType.getInteger(ctx, "altKm"), 0))
                                .then(Commands.argument("latDeg", IntegerArgumentType.integer(-90, 90))
                                        .executes(ctx -> reportBelts(ctx.getSource(), "earth",
                                                IntegerArgumentType.getInteger(ctx, "altKm"),
                                                IntegerArgumentType.getInteger(ctx, "latDeg")))))
                        .then(Commands.argument("body", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .then(Commands.argument("altKm", IntegerArgumentType.integer(0, 500_000))
                                        .executes(ctx -> reportBelts(ctx.getSource(),
                                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "body"),
                                                IntegerArgumentType.getInteger(ctx, "altKm"), 0))
                                        .then(Commands.argument("latDeg", IntegerArgumentType.integer(-90, 90))
                                                .executes(ctx -> reportBelts(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "body"),
                                                        IntegerArgumentType.getInteger(ctx, "altKm"),
                                                        IntegerArgumentType.getInteger(ctx, "latDeg")))))))
                .then(Commands.literal("veins").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    var found = dev.leeeonidys.aeronauticsplus.space.cubic.DeepCrustFiller.findNearestDeepDeposits(
                            player.serverLevel(), (int) Math.floor(player.getX()), (int) Math.floor(player.getZ()), 16, 4);
                    if (found.isEmpty()) {
                        ctx.getSource().sendSuccess(() -> Component.literal(
                                "No deep Fundamental Science deposits within 16 chunks (or Fundamental Science not installed)."), false);
                    } else {
                        ctx.getSource().sendSuccess(() -> Component.literal(
                                "Nearest tectonic deep-crust deposits:\n" + String.join("\n", found)), false);
                    }
                    return 1;
                }))
                .then(Commands.literal("peak").executes(ctx -> locateRealExtreme(ctx.getSource(), true)))
                .then(Commands.literal("trench").executes(ctx -> locateRealExtreme(ctx.getSource(), false))));
    }

    private static int reportBelts(CommandSourceStack source, String bodyId, int altKm, int latDeg) {
        var spec = dev.leeeonidys.aeronauticsplus.space.radiation.VanAllenRadiationBelts.MagnetosphereSpec.forBody(bodyId);
        var sample = dev.leeeonidys.aeronauticsplus.space.radiation.VanAllenRadiationBelts.sample(
                spec, altKm * 1_000.0, latDeg);
        String msg = String.format(Locale.ROOT,
                "Radiation Belt [%s] @ alt=%d km, lat=%d deg | zone=%s | L=%.2f | g=%.2f m/s2 | v_esc=%.0f m/s\n"
                        + "Dose: total=%.1f uSv/h (innerP=%.1f, outerE=%.1f, GCR=%.1f) | Geiger=%.1f cps (sat=%s)",
                sample.bodyId(), altKm, latDeg, sample.zoneName(), sample.lShell(),
                sample.gravityMPerS2(), sample.escapeVelocityMPerS(),
                sample.totalDoseUsvPerHour(), sample.innerProtonDoseUsvPerHour(),
                sample.outerElectronDoseUsvPerHour(), sample.gcrDoseUsvPerHour(),
                sample.geigerMeasuredCountsPerSec(), sample.geigerSaturated());
        source.sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    /**
     * Scans the actual active world generator (TFC + 1:1 amplifier) around the player so
     * {@code /apcubic peak} and {@code /apcubic trench} always point to REAL continuous mountains
     * and ocean basins in the current world — never a mismatched synthetic heightfield!
     */
    private static int locateRealExtreme(CommandSourceStack source, boolean findPeak) {
        try {
            ServerPlayer player = source.getPlayerOrException();
            ServerLevel level = player.serverLevel();
            ChunkGenerator gen = level.getChunkSource().getGenerator();
            RandomState rs = level.getChunkSource().randomState();
            Heightmap.Types hmType = findPeak ? Heightmap.Types.WORLD_SURFACE_WG : Heightmap.Types.OCEAN_FLOOR_WG;

            double startX = player.getX();
            double startZ = player.getZ();
            int bestX = (int) Math.floor(startX);
            int bestZ = (int) Math.floor(startZ);
            int bestY = findPeak ? Integer.MIN_VALUE : Integer.MAX_VALUE;

            // Spiral scan out to 16 km (step 256 m) using the real world generator
            int step = 256;
            for (int r = 1; r <= 64; r++) {
                for (int a = 0; a < 12; a++) {
                    double angle = (a * Math.PI * 2.0) / 12.0;
                    int wx = (int) Math.round(startX + Math.cos(angle) * r * step);
                    int wz = (int) Math.round(startZ + Math.sin(angle) * r * step);
                    int h = gen.getBaseHeight(wx, wz, hmType, level, rs);
                    if ((findPeak && h > bestY) || (!findPeak && h < bestY)) {
                        bestY = h;
                        bestX = wx;
                        bestZ = wz;
                    }
                }
            }
            final int fx = bestX, fz = bestZ, fy = bestY;
            final int tpY = Math.max(fy + 25, level.getSeaLevel() + 20);
            String label = findPeak ? "Highest Real Peak" : "Deepest Real Trench";
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "%s within 16 km: (%d, %d) | Y=%d m | /apcubic tp %d %d %d",
                    label, fx, fz, fy, fx, tpY, fz)), false);
            return 1;
        } catch (Exception e) {
            source.sendFailure(Component.literal("Must be run by a player."));
            return 0;
        }
    }
}
