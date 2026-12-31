package dev.leeeonidys.aeronauticsplus.client;

import com.mojang.brigadier.Command;
import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.world.LodVoxelPatchPayload;
import dev.leeeonidys.aeronauticsplus.space.world.MarsWorld;
import dev.leeeonidys.aeronauticsplus.space.world.MoonWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Client-side store and lifecycle manager for real-world server-sampled voxel LOD patches
 * ({@link LodVoxelPatchPayload}).
 *
 * <p>Zero synthetic/fake terrain: only authentic {@code ChunkGenerator} + {@code BiomeSource}
 * voxel columns streamed from the server are stored and uploaded to the GPU VBO. Automatically
 * yields if Distant Horizons or Voxy is installed.</p>
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class LodHorizonClientRuntime {
    private static final int MAX_CLIENT_PATCHES = 8_192;
    private static final double EVICT_DISTANCE_METERS = 195_000.0;

    private static final Map<ClientPatchKey, LodVoxelPatchPayload> PATCHES = new ConcurrentHashMap<>();
    private static final AtomicLong PATCH_VERSION = new AtomicLong();

    private static volatile boolean enabled = true;
    private static volatile String activeDimensionId = "";
    private static volatile String activeBodyId = "earth";
    private static volatile Boolean externalLodActive;

    private LodHorizonClientRuntime() {
    }

    /** Called on the client thread when a real-world LOD voxel patch arrives from the server. */
    public static void acceptServerPatch(LodVoxelPatchPayload payload) {
        if (payload == null || isExternalLodRendererActive()) {
            return;
        }
        if (!activeDimensionId.isEmpty() && !activeDimensionId.equals(payload.dimensionId())) {
            return;
        }
        if (PATCHES.size() >= MAX_CLIENT_PATCHES) {
            evictDistantPatches();
        }
        ClientPatchKey key = new ClientPatchKey(payload.lodLevel(), payload.patchX(), payload.patchZ());
        PATCHES.put(key, payload);
        PATCH_VERSION.incrementAndGet();
        LodHorizonRenderer.markPatchDirty(payload);
    }

    private static void evictDistantPatches() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        double maxDistSq = EVICT_DISTANCE_METERS * EVICT_DISTANCE_METERS;
        var it = PATCHES.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            LodVoxelPatchPayload p = entry.getValue();
            double cx = p.originX() + p.patchSpanMeters() * 0.5;
            double cz = p.originZ() + p.patchSpanMeters() * 0.5;
            double dx = cx - px;
            double dz = cz - pz;
            if ((dx * dx + dz * dz) > maxDistSq) {
                it.remove();
                LodHorizonRenderer.markPatchDirty(p);
            }
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        String dimId = level.dimension().location().toString();
        if (!dimId.equals(activeDimensionId)) {
            if (!activeDimensionId.isEmpty()) {
                // Genuine dimension switch (e.g. Overworld -> Moon): discard previous dimension data
                PATCHES.clear();
                PATCH_VERSION.incrementAndGet();
                LodHorizonRenderer.releaseGpuBuffer();
            } else {
                // First client tick after login: preserve patches that already arrived for this dimension!
                PATCHES.entrySet().removeIf(entry -> !dimId.equals(entry.getValue().dimensionId()));
                PATCH_VERSION.incrementAndGet();
            }
            activeDimensionId = dimId;
            activeBodyId = detectBodyId(level);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        shutdown();
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("aplod")
                .then(Commands.literal("on").executes(ctx -> {
                    setEnabled(true);
                    ctx.getSource().sendSuccess(() -> Component.literal("Aeronautics Plus Voxel LOD: ON"), false);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("off").executes(ctx -> {
                    setEnabled(false);
                    ctx.getSource().sendSuccess(() -> Component.literal("Aeronautics Plus Voxel LOD: OFF"), false);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("status").executes(ctx -> {
                    var q = LodHorizonRenderer.queueStats();
                    double pendingMiB = q.pendingBytes() / (1024.0 * 1024.0);
                    double vramMiB = LodHorizonRenderer.estimatedVramBytes() / (1024.0 * 1024.0);
                    String header = String.format(Locale.ROOT,
                            "AP Voxel LOD: %s | dim=%s | patches=%d | regions=%d (drawn=%d) | GPU quads=%d (VRAM~%.2f MiB) | queue: ready=%d (%.2f MiB) inFlight=%d dirty=%d replaced=%d stale=%d | extLOD=%s",
                            enabled ? "ON" : "OFF",
                            activeDimensionId,
                            PATCHES.size(),
                            LodHorizonRenderer.uploadedRegionCount(),
                            LodHorizonRenderer.lastDrawnRegionCount(),
                            LodHorizonRenderer.uploadedQuadCount(),
                            vramMiB,
                            q.readyMeshes(),
                            pendingMiB,
                            q.inFlightTasks(),
                            q.dirtyRegions(),
                            q.replacedCount(),
                            q.staleDroppedCount(),
                            isExternalLodRendererActive());
                    String detail = LodHorizonRenderer.formatDetailedDiagnostics(PATCHES);
                    AeronauticsPlus.LOGGER.info("AP LOD DIAG:\n{}\n{}", header, detail);
                    ctx.getSource().sendSuccess(() -> Component.literal(header), false);
                    for (String line : detail.split("\n")) {
                        ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                    }
                    return Command.SINGLE_SUCCESS;
                })));
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (!value) {
            LodHorizonRenderer.releaseGpuBuffer();
        }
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

    public static Map<ClientPatchKey, LodVoxelPatchPayload> patches() {
        return Collections.unmodifiableMap(PATCHES);
    }

    public static long patchVersion() {
        return PATCH_VERSION.get();
    }

    public static String activeDimensionId() {
        return activeDimensionId;
    }

    public static String activeBodyId() {
        return activeBodyId;
    }

    public static void shutdown() {
        PATCHES.clear();
        PATCH_VERSION.incrementAndGet();
        activeDimensionId = "";
        LodHorizonRenderer.releaseGpuBuffer();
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

    public record ClientPatchKey(int lodLevel, int patchX, int patchZ) {
    }
}
