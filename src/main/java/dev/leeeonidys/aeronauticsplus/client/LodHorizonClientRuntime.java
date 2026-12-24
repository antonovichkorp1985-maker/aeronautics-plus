package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;
import dev.leeeonidys.aeronauticsplus.space.lod.CubicSectionKey;
import dev.leeeonidys.aeronauticsplus.space.lod.ParallelLodBatchStreamer;
import dev.leeeonidys.aeronauticsplus.space.lod.PlanetaryReliefSampler;
import dev.leeeonidys.aeronauticsplus.space.lod.PredictiveFlightCorridor;
import dev.leeeonidys.aeronauticsplus.space.lod.VelocityAdaptiveLodPolicy;
import dev.leeeonidys.aeronauticsplus.space.world.MarsWorld;
import dev.leeeonidys.aeronauticsplus.space.world.MoonWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.List;
import java.util.Map;

/**
 * Live client-side runtime driver for the 3D cubic velocity-adaptive predictive LOD streamer.
 *
 * <p>Tracks camera/craft position, velocity, and turning acceleration every tick, captures
 * real loaded terrain surfaces (including TerraFirmaCraft mountains, valleys, and oceans)
 * into {@link PlanetaryReliefSampler}, dispatches parallel background batches to
 * {@link ParallelLodBatchStreamer}, and commits finished samples under a bounded per-tick
 * budget. Automatically yields horizon rendering if Distant Horizons or Voxy is installed.</p>
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class LodHorizonClientRuntime {
    private static final int SHELL_RADIUS_CUBES = 3;
    private static final int MAX_COMMITS_PER_TICK = 24;
    private static final double MIN_WORLD_Y = -11_000.0;
    private static final double MAX_WORLD_Y = 8_848.0;

    private static final VelocityAdaptiveLodPolicy POLICY = VelocityAdaptiveLodPolicy.defaultPolicy();
    private static final PredictiveFlightCorridor CORRIDOR = PredictiveFlightCorridor.defaultCorridor();

    private static volatile ParallelLodBatchStreamer streamer;
    private static volatile String activeBodyId = "earth";
    private static volatile long activeSeed = 0L;
    private static volatile Boolean externalLodActive;
    private static Vector3d lastVelocity = Vector3d.ZERO;
    private static int tickCounter = 0;

    private LodHorizonClientRuntime() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (isExternalLodRendererActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        String bodyId = detectBodyId(level);
        long seed = level.dimension().location().toString().hashCode();
        ensureStreamer(bodyId, seed);

        Entity cameraEntity = mc.player.getVehicle() != null ? mc.player.getVehicle() : mc.player;
        Vec3 p = cameraEntity.position();
        Vec3 vTick = cameraEntity.getDeltaMovement();
        Vector3d pos = new Vector3d(p.x, p.y, p.z);
        Vector3d vel = new Vector3d(vTick.x * 20.0, vTick.y * 20.0, vTick.z * 20.0);
        Vector3d accel = vel.subtract(lastVelocity).multiply(20.0);
        lastVelocity = vel;

        // Observe real loaded world surface (TFC / modded terrain) in a tiny O(1) probe per tick
        sampleRealLoadedSurface(level, (int) Math.floor(p.x), (int) Math.floor(p.z));

        ParallelLodBatchStreamer current = streamer;
        if (current == null) {
            return;
        }
        if ((tickCounter++ & 1) == 0) {
            List<CubicSectionKey> desired = POLICY.buildPredictiveStreamingSet(
                    pos, vel, accel, CORRIDOR, SHELL_RADIUS_CUBES, MIN_WORLD_Y, MAX_WORLD_Y);
            current.scheduleBatches(desired);
        }
        current.commitBudget(MAX_COMMITS_PER_TICK);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        shutdown();
    }

    /** True when Distant Horizons or Voxy is loaded so we yield horizon drawing cleanly. */
    public static boolean isExternalLodRendererActive() {
        Boolean cached = externalLodActive;
        if (cached != null) {
            return cached;
        }
        boolean found = false;
        try {
            ModList mods = ModList.get();
            if (mods != null) {
                found = mods.isLoaded("distanthorizons") || mods.isLoaded("voxy");
            }
        } catch (Throwable ignored) {
            // Headless / test environment
        }
        externalLodActive = found;
        return found;
    }

    public static Map<CubicSectionKey, ParallelLodBatchStreamer.CubicLodSample> committedSamples() {
        ParallelLodBatchStreamer current = streamer;
        return current != null ? current.committedSamples() : Map.of();
    }

    public static long commitVersion() {
        ParallelLodBatchStreamer current = streamer;
        return current != null ? current.commitVersion() : 0L;
    }

    public static String activeBodyId() {
        return activeBodyId;
    }

    public static long activeSeed() {
        return activeSeed;
    }

    public static void shutdown() {
        ParallelLodBatchStreamer current = streamer;
        streamer = null;
        lastVelocity = Vector3d.ZERO;
        PlanetaryReliefSampler.clearObservedCache();
        LodHorizonRenderer.releaseGpuBuffer();
        if (current != null) {
            current.close();
        }
    }

    private static void ensureStreamer(String bodyId, long seed) {
        if (streamer != null && bodyId.equals(activeBodyId) && seed == activeSeed) {
            return;
        }
        shutdown();
        activeBodyId = bodyId;
        activeSeed = seed;
        int workers = Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
        streamer = new ParallelLodBatchStreamer(
                workers, 16, key -> PlanetaryReliefSampler.generateCubicSample(bodyId, seed, key));
    }

    private static void sampleRealLoadedSurface(ClientLevel level, int px, int pz) {
        // Sample center + one rotating offset within loaded chunks to capture TFC / modded heights
        int step = (tickCounter % 4) * 32;
        int sx = px + (((tickCounter & 4) == 0) ? step : -step);
        int sz = pz + (((tickCounter & 8) == 0) ? step : -step);
        if (!level.hasChunkAt(new BlockPos(sx, 0, sz))) {
            return;
        }
        int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, sx, sz);
        if (surfaceY <= level.getMinBuildHeight()) {
            return;
        }
        BlockPos topPos = new BlockPos(sx, surfaceY - 1, sz);
        BlockState state = level.getBlockState(topPos);
        MapColor mapColor = state.getMapColor(level, topPos);
        int rgb = mapColor.col;
        float r = ((rgb >> 16) & 0xFF) / 255.0f;
        float g = ((rgb >> 8) & 0xFF) / 255.0f;
        float b = (rgb & 0xFF) / 255.0f;
        boolean submerged = !state.getFluidState().isEmpty();
        PlanetaryReliefSampler.recordObservedSurface(
                sx, sz, new PlanetaryReliefSampler.ReliefSample(surfaceY, r, g, b, submerged));
    }

    private static String detectBodyId(ClientLevel level) {
        if (MoonWorld.isMoon(level)) {
            return "moon";
        }
        if (MarsWorld.isMars(level)) {
            return "mars";
        }
        return "earth";
    }
}
