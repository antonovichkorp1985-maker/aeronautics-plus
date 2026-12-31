package dev.leeeonidys.aeronauticsplus.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.compat.ChemAtmosphereHooks;
import dev.leeeonidys.aeronauticsplus.space.lod.BoundedLodMeshQueue;
import dev.leeeonidys.aeronauticsplus.space.lod.LodAltitudeProfile;
import dev.leeeonidys.aeronauticsplus.space.lod.PlanetaryReliefSampler;
import dev.leeeonidys.aeronauticsplus.space.world.LodVoxelPatchPayload;
import dev.leeeonidys.aeronauticsplus.space.world.ServerWorldLodGenerator;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Async off-thread meshed, regional GPU-VBO, frustum-culled voxel LOD renderer (0 m to 45 km).
 *
 * <p>Eliminates all five visual defects:
 * <ol>
 *   <li><b>Zero gap ("щель") & zero 1 km donut hole:</b> finest active LOD renders all the way to
 *       {@code 0 m} underneath the player; {@code glDepthRange(0.99993, 0.999995)} lets loaded
 *       real chunks occlude LOD automatically and immediately fills any unloaded chunk or
 *       high-altitude terrain directly below the aircraft.</li>
 *   <li><b>Zero floating on descent:</b> every region VBO uses a fixed {@code Y = 0} anchor so
 *       vertical camera motion {@code -camPos.y} applies instantaneously every frame.</li>
 *   <li><b>Zero shifting/popping cubes:</b> strict {@code 256 m}-snapped Chebyshev square bounds
 *       keep LOD transitions locked to world-grid edges.</li>
 *   <li><b>3D directional sun + slope shading & TFC colours:</b> terrain surface normals modulate
 *       brightness for Distant-Horizons-style mountain ridges and valleys.</li>
 * </ol></p>
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class LodHorizonRenderer {
    private static final float LOD_NEAR_PLANE = 64.0f;
    private static final float LOD_FAR_PLANE = 260_000.0f;
    private static final int MAX_SKIRT_DEPTH_METERS = 18;
    private static final int REGION_SHIFT = 2; // 4x4 patches per GPU VBO region
    private static final int REGION_PATCHES_SIDE = 1 << REGION_SHIFT;
    private static final int MAX_VBO_UPLOADS_PER_FRAME = 6;
    /** Hard byte cap across both ready and in-flight client LOD meshes (48 MiB). */
    public static final long MAX_PENDING_AND_INFLIGHT_BYTES = 48L * 1024L * 1024L;
    /** Hard count cap for distinct ready meshes awaiting Render thread VBO upload. */
    public static final int MAX_READY_MESHES = 64;
    /** Hard cap on concurrently scheduled/in-flight region mesh build tasks. */
    public static final int MAX_IN_FLIGHT_TASKS = 4;
    /** Hard estimated VRAM budget for uploaded GPU region VBOs (256 MiB). */
    public static final long MAX_GPU_VRAM_BYTES = 256L * 1024L * 1024L;
    /** Hard count cap for uploaded GPU region VBOs before farthest-region eviction. */
    public static final int MAX_GPU_REGIONS = 1_024;
    /** POSITION_COLOR vertex format: 4 vertices * (12B pos + 4B color) = 64 bytes per quad. */
    private static final long BYTES_PER_GPU_QUAD = 64L;
    private static final long ESTIMATED_BYTES_PER_PATCH = 32_768L;
    private static final long MIN_NON_EMPTY_REGION_ESTIMATE_BYTES = 65_536L;
    private static final long EMPTY_REMOVAL_MESH_BYTES = 256L;

    // Normalized sun light direction for crisp mountain slope shading
    private static final double SUN_X = 0.43;
    private static final double SUN_Y = 0.79;
    private static final double SUN_Z = 0.43;

    private static final Map<RegionKey, GpuRegionVbo> GPU_REGIONS = new ConcurrentHashMap<>();
    private static final BoundedLodMeshQueue<RegionKey, AsyncRegionMesh> MESH_QUEUE =
            new BoundedLodMeshQueue<>(MAX_PENDING_AND_INFLIGHT_BYTES, MAX_READY_MESHES, MAX_IN_FLIGHT_TASKS);
    private static volatile ExecutorService mesher;

    private static String scheduledDimId = "";
    private static int scheduledBaseLod = -1;
    private static double scheduledSnapX = Double.NaN;
    private static double scheduledSnapZ = Double.NaN;
    private static volatile int totalUploadedQuads = 0;
    private static volatile long totalUploadedVramBytes = 0L;
    private static volatile int lastDrawnRegions = 0;
    private static boolean loggedFirstVbo = false;

    // Lightweight per-frame telemetry for /aplod status diagnostics
    private static final int[] LAST_DRAWN_BY_LOD = new int[11];
    private static final int[] LAST_CULLED_BY_LOD = new int[11];
    private static final Map<RegionKey, Boolean> LAST_FRUSTUM_VIS = new ConcurrentHashMap<>();
    private static volatile double lastCamX = Double.NaN;
    private static volatile double lastCamY = Double.NaN;
    private static volatile double lastCamZ = Double.NaN;
    private static volatile int activeStratumOffsetY = 0;

    /** Set active vertical stratum Y offset (metres) so LOD horizon stays locked across 1:1 strata. */
    public static void setActiveStratumOffsetY(int offsetY) {
        activeStratumOffsetY = offsetY;
    }

    public static int getActiveStratumOffsetY() {
        return activeStratumOffsetY;
    }
    private static volatile double lastLookX = 0.0;
    private static volatile double lastLookZ = 1.0;
    private static volatile int lastSeaLevel = 63;
    private static volatile int lastBaseLod = -1;
    private static volatile int lastRenderDistChunks = 0;
    private static volatile float lastVanillaNear = 0.0f;
    private static volatile float lastVanillaFar = 0.0f;
    private static volatile float lastFogStartBefore = 0.0f;
    private static volatile float lastFogEndBefore = 0.0f;

    private static boolean irisChecked = false;
    private static Object irisApiInstance;
    private static Method irisIsShadowPassMethod;

    private LodHorizonRenderer() {
    }

    /** Push vanilla's terrain fog curtain out to the altitude-scaled LOD horizon. */
    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) {
            return;
        }
        if (totalUploadedQuads <= 0
                || !LodHorizonClientRuntime.isEnabled()
                || LodHorizonClientRuntime.isExternalLodRendererActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        double alt = (mc.player != null && mc.level != null)
                ? Math.max(0.0, mc.player.getY() - mc.level.getSeaLevel())
                : 0.0;
        float clarity = altitudeClarityFactor(alt);
        int renderDist = mc.options != null ? mc.options.getEffectiveRenderDistance() : 16;
        LodAltitudeProfile.FogPlanes fog = LodAltitudeProfile.computeTerrainFog(alt, renderDist, clarity);
        event.setNearPlaneDistance(fog.nearMeters());
        event.setFarPlaneDistance(fog.farMeters());
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            return;
        }
        if (!LodHorizonClientRuntime.isEnabled()
                || LodHorizonClientRuntime.isExternalLodRendererActive()
                || isIrisShadowPass()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        Map<LodHorizonClientRuntime.ClientPatchKey, LodVoxelPatchPayload> patches =
                LodHorizonClientRuntime.patches();
        if (patches.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        // Hide surface LOD horizon when the camera is deep underground so the surface never floats overhead
        if (camPos.y + activeStratumOffsetY < mc.level.getSeaLevel() - 32.0) {
            return;
        }
        Entity craft = mc.player.getVehicle() != null ? mc.player.getVehicle() : mc.player;
        double speedMPerS = craft.getDeltaMovement().length() * 20.0;
        double camAlt = Math.max(0.0, camPos.y - mc.level.getSeaLevel());

        int baseLod = LodAltitudeProfile.selectClientBaseLod(camAlt, speedMPerS);
        double snapX = ServerWorldLodGenerator.snapCoordinate(camPos.x);
        double snapZ = ServerWorldLodGenerator.snapCoordinate(camPos.z);
        String dimId = LodHorizonClientRuntime.activeDimensionId();
        String bodyId = LodHorizonClientRuntime.activeBodyId();

        // Full invalidation ONLY when dimension, base LOD, or 256m grid snap changes
        boolean fullInvalidation = !dimId.equals(scheduledDimId)
                || baseLod != scheduledBaseLod
                || snapX != scheduledSnapX
                || snapZ != scheduledSnapZ;

        if (fullInvalidation) {
            scheduledDimId = dimId;
            scheduledBaseLod = baseLod;
            scheduledSnapX = snapX;
            scheduledSnapZ = snapZ;
            MESH_QUEUE.invalidateAll(true);

            int minKeepLod = Math.min(baseLod, ServerWorldLodGenerator.FALLBACK_LOD_LEVEL);
            Set<RegionKey> allRegions = new HashSet<>(GPU_REGIONS.keySet());
            for (LodHorizonClientRuntime.ClientPatchKey pk : patches.keySet()) {
                if (pk.lodLevel() >= minKeepLod) {
                    allRegions.add(new RegionKey(pk.lodLevel(), pk.patchX() >> REGION_SHIFT, pk.patchZ() >> REGION_SHIFT));
                }
            }
            MESH_QUEUE.markAllDirty(allRegions);
        }

        // Drain completed VBO uploads on Render thread first so pending byte budget frees immediately
        drainReadyMeshes();
        evictFarthestGpuRegionsIfOverBudget(camPos.x, camPos.z);

        if (MESH_QUEUE.hasDirty()) {
            float[] fogCol = RenderSystem.getShaderFogColor().clone();
            Comparator<RegionKey> nearestFirst = Comparator.comparingDouble(rk -> regionDistanceSq(rk, snapX, snapZ));
            while (true) {
                Optional<BoundedLodMeshQueue.AcquiredTask<RegionKey>> acquired = MESH_QUEUE.tryAcquireNextDirty(
                        nearestFirst,
                        rk -> estimateRegionMeshBytes(rk, patches, baseLod));
                if (acquired.isEmpty()) {
                    break;
                }
                BoundedLodMeshQueue.AcquiredTask<RegionKey> task = acquired.get();
                List<LodVoxelPatchPayload> regionPatches = collectRegionPatches(task.key(), patches, baseLod);
                scheduleSingleRegionMesh(task, regionPatches, snapX, snapZ, camAlt, baseLod, bodyId, fogCol);
            }
        }

        if (GPU_REGIONS.isEmpty()) {
            return;
        }
        ShaderInstance shader = GameRenderer.getPositionColorShader();
        if (shader == null) {
            return;
        }

        Matrix4f baseProj = event.getProjectionMatrix();
        Matrix4f extendedProj = extendProjectionFarPlane(baseProj, LOD_NEAR_PLANE, LOD_FAR_PLANE);
        // Match vanilla lightmap brightness across overcast/twilight/night instead of crushing LOD to black
        float skyLight = Math.max(0.45f, Math.min(1.0f, 1.0f - (mc.level.getSkyDarken() * 0.048f)));
        float clarity = altitudeClarityFactor(camAlt);

        float savedFogStart = RenderSystem.getShaderFogStart();
        float savedFogEnd = RenderSystem.getShaderFogEnd();
        int renderDist = mc.options != null ? mc.options.getEffectiveRenderDistance() : 16;

        // Capture lightweight diagnostic telemetry for /aplod status
        lastCamX = camPos.x;
        lastCamY = camPos.y;
        lastCamZ = camPos.z;
        var look = camera.getLookVector();
        lastLookX = look.x();
        lastLookZ = look.z();
        lastSeaLevel = mc.level.getSeaLevel();
        lastBaseLod = baseLod;
        lastRenderDistChunks = renderDist;
        lastFogStartBefore = savedFogStart;
        lastFogEndBefore = savedFogEnd;
        float m22 = baseProj.m22();
        float m32 = baseProj.m32();
        if (Math.abs(m22 - 1.0f) > 1e-6f && Math.abs(m22 + 1.0f) > 1e-6f) {
            lastVanillaNear = m32 / (m22 - 1.0f);
            lastVanillaFar = m32 / (m22 + 1.0f);
        }

        LodAltitudeProfile.FogPlanes fog = LodAltitudeProfile.computeTerrainFog(camAlt, renderDist, clarity);
        RenderSystem.setShaderFogStart(fog.nearMeters());
        RenderSystem.setShaderFogEnd(fog.farMeters());

        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(skyLight, skyLight, skyLight, 1.0f);

        // Build LOD frustum using extendedProj (180 km far plane) instead of vanilla's 2 km frustum,
        // which was culling nearly all L6/L7/L8 horizon regions!
        double effectiveCamY = camPos.y + activeStratumOffsetY;
        Frustum frustum = new Frustum(event.getModelViewMatrix(), extendedProj);
        frustum.prepare(camPos.x, effectiveCamY, camPos.z);
        int[] drawnByLod = new int[11];
        int[] culledByLod = new int[11];
        int drawn = 0;

        // Pass 1: coarse & continuous fallback sheet (LOD 5..8) in back depth slice [0.99995, 0.999995].
        // Guarantees 100% gap-free ground/ocean right up to vanilla chunks even while finer LOD 3/4 streams in.
        GL11.glDepthRange(0.99995, 0.999995);
        for (Map.Entry<RegionKey, GpuRegionVbo> entry : GPU_REGIONS.entrySet()) {
            int lod = entry.getKey().lodLevel();
            if (lod < ServerWorldLodGenerator.FALLBACK_LOD_LEVEL) {
                continue;
            }
            GpuRegionVbo region = entry.getValue();
            if (region.quadCount <= 0 || region.vbo == null) {
                continue;
            }
            boolean visible = (frustum == null) || frustum.isVisible(region.worldBounds);
            LAST_FRUSTUM_VIS.put(entry.getKey(), visible);
            if (!visible) {
                if (lod >= 0 && lod < culledByLod.length) {
                    culledByLod[lod]++;
                }
                continue;
            }
            Matrix4f mv = new Matrix4f(event.getModelViewMatrix());
            mv.translate(
                    (float) (region.anchorX - camPos.x),
                    (float) (-effectiveCamY),
                    (float) (region.anchorZ - camPos.z));
            region.vbo.bind();
            region.vbo.drawWithShader(mv, extendedProj, shader);
            drawn++;
            if (lod >= 0 && lod < drawnByLod.length) {
                drawnByLod[lod]++;
            }
        }

        // Pass 2: fine near-field LOD (LOD 3..4) in front depth slice [0.99991, 0.99995].
        // Strictly behind loaded vanilla chunks (<= 0.999902 at 512 m) and strictly in front of LOD 5 fallback.
        GL11.glDepthRange(0.99991, 0.99995);
        for (Map.Entry<RegionKey, GpuRegionVbo> entry : GPU_REGIONS.entrySet()) {
            int lod = entry.getKey().lodLevel();
            if (lod >= ServerWorldLodGenerator.FALLBACK_LOD_LEVEL) {
                continue;
            }
            GpuRegionVbo region = entry.getValue();
            if (region.quadCount <= 0 || region.vbo == null) {
                continue;
            }
            boolean visible = (frustum == null) || frustum.isVisible(region.worldBounds);
            LAST_FRUSTUM_VIS.put(entry.getKey(), visible);
            if (!visible) {
                if (lod >= 0 && lod < culledByLod.length) {
                    culledByLod[lod]++;
                }
                continue;
            }
            Matrix4f mv = new Matrix4f(event.getModelViewMatrix());
            mv.translate(
                    (float) (region.anchorX - camPos.x),
                    (float) (-effectiveCamY),
                    (float) (region.anchorZ - camPos.z));
            region.vbo.bind();
            region.vbo.drawWithShader(mv, extendedProj, shader);
            drawn++;
            if (lod >= 0 && lod < drawnByLod.length) {
                drawnByLod[lod]++;
            }
        }
        VertexBuffer.unbind();
        lastDrawnRegions = drawn;
        System.arraycopy(drawnByLod, 0, LAST_DRAWN_BY_LOD, 0, drawnByLod.length);
        System.arraycopy(culledByLod, 0, LAST_CULLED_BY_LOD, 0, culledByLod.length);

        GL11.glDepthRange(0.0, 1.0);
        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.setShaderFogStart(savedFogStart);
        RenderSystem.setShaderFogEnd(savedFogEnd);
    }

    public static int uploadedQuadCount() {
        return totalUploadedQuads;
    }

    public static long estimatedVramBytes() {
        return totalUploadedVramBytes;
    }

    public static int uploadedRegionCount() {
        return GPU_REGIONS.size();
    }

    public static int lastDrawnRegionCount() {
        return lastDrawnRegions;
    }

    public static BoundedLodMeshQueue.QueueStats queueStats() {
        return MESH_QUEUE.stats();
    }

    /** Full diagnostic breakdown for /aplod status (also logged to latest.log). */
    public static String formatDetailedDiagnostics(
            Map<LodHorizonClientRuntime.ClientPatchKey, LodVoxelPatchPayload> patches) {
        int[] patchByLod = new int[11];
        for (LodHorizonClientRuntime.ClientPatchKey pk : patches.keySet()) {
            int l = pk.lodLevel();
            if (l >= 0 && l < patchByLod.length) {
                patchByLod[l]++;
            }
        }
        int[] gpuByLod = new int[11];
        for (RegionKey rk : GPU_REGIONS.keySet()) {
            int l = rk.lodLevel();
            if (l >= 0 && l < gpuByLod.length) {
                gpuByLod[l]++;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(java.util.Locale.ROOT,
                "cam=(%.1f,%.1f,%.1f) sea=%d baseLod=%d snap=(%.0f,%.0f) rd=%d proj=[%.3f..%.1f] fogBefore=[%.1f..%.1f]",
                lastCamX, lastCamY, lastCamZ, lastSeaLevel, lastBaseLod,
                scheduledSnapX, scheduledSnapZ, lastRenderDistChunks,
                lastVanillaNear, lastVanillaFar, lastFogStartBefore, lastFogEndBefore));
        sb.append("\nTiers (patches/gpu/drawn/culled):");
        for (int l = 3; l <= 10; l++) {
            if (patchByLod[l] > 0 || gpuByLod[l] > 0 || LAST_DRAWN_BY_LOD[l] > 0 || l <= 8) {
                sb.append(String.format(java.util.Locale.ROOT,
                        " L%d=%d/%d/%d/%d", l, patchByLod[l], gpuByLod[l], LAST_DRAWN_BY_LOD[l], LAST_CULLED_BY_LOD[l]));
            }
        }
        if (Double.isFinite(lastCamX) && Double.isFinite(lastCamZ)) {
            double lookHoriz = Math.hypot(lastLookX, lastLookZ);
            double dx = lookHoriz > 1e-4 ? lastLookX / lookHoriz : 1.0;
            double dz = lookHoriz > 1e-4 ? lastLookZ / lookHoriz : 0.0;
            double aheadX = lastCamX + dx * 550.0;
            double aheadZ = lastCamZ + dz * 550.0;
            sb.append("\nProbe@self: ")
                    .append(probePoint(3, lastCamX, lastCamZ, patches)).append(" | ")
                    .append(probePoint(5, lastCamX, lastCamZ, patches));
            sb.append("\nProbe@+550m: ")
                    .append(probePoint(3, aheadX, aheadZ, patches)).append(" | ")
                    .append(probePoint(5, aheadX, aheadZ, patches));
        }
        return sb.toString();
    }

    private static String probePoint(
            int lod,
            double wx,
            double wz,
            Map<LodHorizonClientRuntime.ClientPatchKey, LodVoxelPatchPayload> patches) {
        int span = ServerWorldLodGenerator.PATCH_GRID_SIZE * (1 << lod);
        int px = Math.floorDiv((int) Math.floor(wx), span);
        int pz = Math.floorDiv((int) Math.floor(wz), span);
        RegionKey rk = new RegionKey(lod, px >> REGION_SHIFT, pz >> REGION_SHIFT);
        int basePx = rk.rx() << REGION_SHIFT;
        int basePz = rk.rz() << REGION_SHIFT;
        int patchCnt = 0;
        for (int ix = 0; ix < REGION_PATCHES_SIDE; ix++) {
            for (int iz = 0; iz < REGION_PATCHES_SIDE; iz++) {
                if (patches.containsKey(new LodHorizonClientRuntime.ClientPatchKey(lod, basePx + ix, basePz + iz))) {
                    patchCnt++;
                }
            }
        }
        GpuRegionVbo vbo = GPU_REGIONS.get(rk);
        Boolean vis = LAST_FRUSTUM_VIS.get(rk);
        if (vbo == null) {
            return String.format(java.util.Locale.ROOT,
                    "L%d r(%d,%d) p=%d/16 gpu=NO", lod, rk.rx(), rk.rz(), patchCnt);
        }
        return String.format(java.util.Locale.ROOT,
                "L%d r(%d,%d) p=%d/16 quads=%d vis=%s y=[%.0f..%.0f]",
                lod, rk.rx(), rk.rz(), patchCnt, vbo.quadCount, vis,
                vbo.worldBounds.minY, vbo.worldBounds.maxY);
    }

    /** Mark only the region affected by an incoming or evicted patch as dirty. */
    public static void markPatchDirty(LodVoxelPatchPayload payload) {
        if (payload == null) {
            return;
        }
        int lod = payload.lodLevel();
        MESH_QUEUE.markDirty(new RegionKey(lod, payload.patchX() >> REGION_SHIFT, payload.patchZ() >> REGION_SHIFT));
    }

    public static void releaseGpuBuffer() {
        MESH_QUEUE.invalidateAll(true);
        for (GpuRegionVbo region : GPU_REGIONS.values()) {
            if (region.vbo != null) {
                region.vbo.close();
            }
        }
        GPU_REGIONS.clear();
        LAST_FRUSTUM_VIS.clear();
        scheduledDimId = "";
        scheduledBaseLod = -1;
        scheduledSnapX = Double.NaN;
        scheduledSnapZ = Double.NaN;
        totalUploadedQuads = 0;
        totalUploadedVramBytes = 0L;
        lastDrawnRegions = 0;
    }

    /** Altitude clarity multiplier from real ISA/ChemMod air density. */
    public static float altitudeClarityFactor(double altitudeMeters) {
        double rho = ChemAtmosphereHooks.densityKgPerM3(Math.max(0.0, altitudeMeters));
        double ratio = Math.max(0.18, Math.min(1.0, rho / 1.225));
        return (float) Math.min(3.5, 1.0 / Math.sqrt(ratio));
    }

    private static double regionDistanceSq(RegionKey rk, double snapX, double snapZ) {
        int regionSpan = REGION_PATCHES_SIDE * ServerWorldLodGenerator.PATCH_GRID_SIZE * (1 << rk.lodLevel());
        double cx = (rk.rx() + 0.5) * regionSpan;
        double cz = (rk.rz() + 0.5) * regionSpan;
        double dx = cx - snapX;
        double dz = cz - snapZ;
        return dx * dx + dz * dz;
    }

    private static long estimateRegionMeshBytes(
            RegionKey rk,
            Map<LodHorizonClientRuntime.ClientPatchKey, LodVoxelPatchPayload> patches,
            int baseLod) {
        if (rk.lodLevel() < Math.min(baseLod, ServerWorldLodGenerator.FALLBACK_LOD_LEVEL)) {
            return EMPTY_REMOVAL_MESH_BYTES;
        }
        int basePx = rk.rx() << REGION_SHIFT;
        int basePz = rk.rz() << REGION_SHIFT;
        int count = 0;
        for (int dx = 0; dx < REGION_PATCHES_SIDE; dx++) {
            for (int dz = 0; dz < REGION_PATCHES_SIDE; dz++) {
                if (patches.containsKey(new LodHorizonClientRuntime.ClientPatchKey(rk.lodLevel(), basePx + dx, basePz + dz))) {
                    count++;
                }
            }
        }
        if (count == 0) {
            return EMPTY_REMOVAL_MESH_BYTES;
        }
        return Math.max(MIN_NON_EMPTY_REGION_ESTIMATE_BYTES, count * ESTIMATED_BYTES_PER_PATCH);
    }

    private static List<LodVoxelPatchPayload> collectRegionPatches(
            RegionKey rk,
            Map<LodHorizonClientRuntime.ClientPatchKey, LodVoxelPatchPayload> patches,
            int baseLod) {
        if (rk.lodLevel() < Math.min(baseLod, ServerWorldLodGenerator.FALLBACK_LOD_LEVEL)) {
            return List.of();
        }
        int basePx = rk.rx() << REGION_SHIFT;
        int basePz = rk.rz() << REGION_SHIFT;
        List<LodVoxelPatchPayload> out = new ArrayList<>(REGION_PATCHES_SIDE * REGION_PATCHES_SIDE);
        for (int dx = 0; dx < REGION_PATCHES_SIDE; dx++) {
            for (int dz = 0; dz < REGION_PATCHES_SIDE; dz++) {
                LodVoxelPatchPayload p = patches.get(
                        new LodHorizonClientRuntime.ClientPatchKey(rk.lodLevel(), basePx + dx, basePz + dz));
                if (p != null) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    private static long estimateBuiltMeshBytes(AsyncRegionMesh mesh) {
        if (mesh == null) {
            return 0L;
        }
        return (long) mesh.xyz.length * 4L + (long) mesh.rgb.length * 4L + 160L;
    }

    private static void scheduleSingleRegionMesh(
            BoundedLodMeshQueue.AcquiredTask<RegionKey> task,
            List<LodVoxelPatchPayload> regionPatches,
            double snapX,
            double snapZ,
            double camAltitudeMeters,
            int baseLod,
            String bodyId,
            float[] fogCol) {
        ensureMesher().submit(() -> {
            try {
                if (task.epoch() != MESH_QUEUE.currentEpoch()) {
                    MESH_QUEUE.failInFlight(task, false);
                    return;
                }
                int minKeepLod = Math.min(baseLod, ServerWorldLodGenerator.FALLBACK_LOD_LEVEL);
                if (regionPatches.isEmpty() || task.key().lodLevel() < minKeepLod) {
                    AsyncRegionMesh empty = new AsyncRegionMesh(
                            task.key(), new AABB(0, 0, 0, 1, 1, 1), 0.0, 0.0, new float[0], new float[0], 0);
                    MESH_QUEUE.completeInFlight(task, empty, EMPTY_REMOVAL_MESH_BYTES);
                    return;
                }

                float clarity = altitudeClarityFactor(camAltitudeMeters);
                double hazeStart = 2_800.0 * clarity;
                double hazeRange = 16_000.0 * clarity;

                AsyncRegionMesh built = buildRegionMeshOffThread(
                        task.key(), regionPatches, LodHorizonClientRuntime.patches(), snapX, snapZ, baseLod,
                        bodyId, fogCol, hazeStart, hazeRange,
                        LodAltitudeProfile.activeMaxHorizonMeters(camAltitudeMeters, 0.0));
                MESH_QUEUE.completeInFlight(task, built, estimateBuiltMeshBytes(built));
            } catch (Throwable t) {
                MESH_QUEUE.failInFlight(task, false);
            }
        });
    }

    private static AsyncRegionMesh buildRegionMeshOffThread(
            RegionKey regionKey,
            List<LodVoxelPatchPayload> patches,
            Map<LodHorizonClientRuntime.ClientPatchKey, LodVoxelPatchPayload> presentPatches,
            double snapX,
            double snapZ,
            int baseLod,
            String bodyId,
            float[] fogCol,
            double hazeStart,
            double hazeRange,
            double activeMaxHorizonMeters) {
        int lod = regionKey.lodLevel();
        double innerHalf = ServerWorldLodGenerator.squareInnerHalfExtentMeters(lod, baseLod);
        double outerHalf = ServerWorldLodGenerator.squareOuterHalfExtentMeters(lod);
        // Keep FALLBACK_LOD_LEVEL (L5, 0..4608 m) rendered slightly below (-0.75 m) even when climbing
        // to baseLod >= 6 so there is NEVER a square hole under the player while inner L6/L7 streams in.
        boolean isFallbackLayer = (lod == ServerWorldLodGenerator.FALLBACK_LOD_LEVEL && baseLod != lod);

        int regionSpan = (1 << REGION_SHIFT) * ServerWorldLodGenerator.PATCH_GRID_SIZE * (1 << lod);
        double anchorX = (regionKey.rx() + 0.5) * regionSpan;
        double anchorZ = (regionKey.rz() + 0.5) * regionSpan;

        FloatArray xyz = new FloatArray(1024);
        FloatArray rgb = new FloatArray(1024);
        int quads = 0;

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;

        for (LodVoxelPatchPayload patch : patches) {
            int g = patch.gridSize();
            int cell = patch.cellSizeMeters();
            int ox = patch.originX();
            int oz = patch.originZ();
            int seaLevel = patch.seaLevel();
            int[] heights = patch.heights();
            int[] colors = patch.rgbColors();

            for (int iz = 0; iz < g; iz++) {
                double z0 = oz + iz * (double) cell;
                double z1 = z0 + cell;
                double cz = z0 + 0.5 * cell;

                for (int ix = 0; ix < g; ix++) {
                    double x0 = ox + ix * (double) cell;
                    double x1 = x0 + cell;
                    double cx = x0 + 0.5 * cell;

                    // Strict grid-aligned square bounds; FALLBACK_LOD_LEVEL always stays continuous from 0 m to outerHalf
                    // (rendered in the back depth slice so finer LOD 3/4 cleanly wins in front with zero gaps or z-fighting).
                    double boxDist = Math.max(Math.abs(cx - snapX), Math.abs(cz - snapZ));
                    if (boxDist >= outerHalf) {
                        continue;
                    }
                    boolean fallbackFill = isFallbackLayer && (baseLod > lod);
                    if (boxDist < innerHalf) {
                        if (!isFallbackLayer) {
                            continue;
                        }
                        fallbackFill = true;
                    }

                    int idx = iz * g + ix;
                    int hTop = heights[idx];
                    int hNorth = (iz > 0) ? heights[(iz - 1) * g + ix] : hTop;
                    int hSouth = (iz + 1 < g) ? heights[(iz + 1) * g + ix] : hTop;
                    int hWest = (ix > 0) ? heights[iz * g + (ix - 1)] : hTop;
                    int hEast = (ix + 1 < g) ? heights[iz * g + (ix + 1)] : hTop;

                    // 3D directional sunlight + slope normal shading (tempered to match TFC shaded foliage/grass)
                    double nx = -(hEast - hWest);
                    double nySlope = 2.0 * cell;
                    double nz = -(hSouth - hNorth);
                    double nLen = Math.sqrt(nx * nx + nySlope * nySlope + nz * nz);
                    double nDotL = (nx * SUN_X + nySlope * SUN_Y + nz * SUN_Z) / nLen;
                    float sunShade = (float) Math.max(0.60, Math.min(1.02, 0.48 + 0.50 * nDotL));

                    int packed = colors[idx];
                    float baseR = Math.min(1.0f, (((packed >> 16) & 0xFF) / 255.0f) * sunShade);
                    float baseG = Math.min(1.0f, (((packed >> 8) & 0xFF) / 255.0f) * sunShade);
                    float baseB = Math.min(1.0f, ((packed & 0xFF) / 255.0f) * sunShade);

                    double horizDist = Math.hypot(cx - snapX, cz - snapZ);
                    // Dissolve ONLY the outermost active horizon edge into fog (never internal L8/L9 tier seams!)
                    double outerHorizonForHaze = Math.max(activeMaxHorizonMeters, outerHalf);
                    float haze = LodAltitudeProfile.computeHorizonHaze(
                            horizDist, boxDist, hazeStart, hazeRange, outerHorizonForHaze);
                    float r = baseR * (1.0f - haze) + fogCol[0] * haze;
                    float gCol = baseG * (1.0f - haze) + fogCol[1] * haze;
                    float b = baseB * (1.0f - haze) + fogCol[2] * haze;

                    double curvDrop = PlanetaryReliefSampler.curvatureDropMeters(bodyId, horizDist);
                    double worldYTop = hTop + curvDrop - (fallbackFill ? 0.75 : 0.0);
                    // Flat ocean cells sit at uniform seaLevel across adjacent patches; skipping deep dark
                    // boundary skirts on flat water eliminates the 512 m patch-grid artifact and cuts ocean quads.
                    int boundarySkirtDepth = (hTop <= seaLevel)
                            ? 0
                            : Math.min(512, Math.max(MAX_SKIRT_DEPTH_METERS, cell * 2));
                    int minNeighborH = Math.min(Math.min(hNorth, hSouth), Math.min(hWest, hEast));
                    double worldYBot = Math.min(worldYTop - boundarySkirtDepth, minNeighborH + curvDrop - 1.0);

                    if (x0 < minX) minX = x0;
                    if (x1 > maxX) maxX = x1;
                    if (z0 < minZ) minZ = z0;
                    if (z1 > maxZ) maxZ = z1;
                    if (worldYBot < minY) minY = worldYBot;
                    if (worldYTop > maxY) maxY = worldYTop;

                    // Store EXACT world Y (anchorY = 0) so vertical camera motion has zero lag!
                    float yTop = (float) worldYTop;
                    float fx0 = (float) (x0 - anchorX);
                    float fx1 = (float) (x1 - anchorX);
                    float fz0 = (float) (z0 - anchorZ);
                    float fz1 = (float) (z1 - anchorZ);

                    appendQuad(xyz, rgb,
                            fx0, yTop, fz0,
                            fx0, yTop, fz1,
                            fx1, yTop, fz1,
                            fx1, yTop, fz0,
                            r, gCol, b);
                    quads++;

                    // Full-depth cliff walls clamped to (seaLevel - 2) so steep mountains never show sky
                    // slits, while never extruding 500 m underwater pillars that Z-fight through the ocean!
                    int minSkirtY = seaLevel - 2;
                    int skirtNorth = Math.max(minSkirtY, (iz > 0) ? hNorth : hTop - boundarySkirtDepth);
                    int skirtSouth = Math.max(minSkirtY, (iz + 1 < g) ? hSouth : hTop - boundarySkirtDepth);
                    int skirtWest = Math.max(minSkirtY, (ix > 0) ? hWest : hTop - boundarySkirtDepth);
                    int skirtEast = Math.max(minSkirtY, (ix + 1 < g) ? hEast : hTop - boundarySkirtDepth);

                    if (hTop > skirtNorth) {
                        float ny = (float) (skirtNorth + curvDrop - 1.0);
                        appendQuad(xyz, rgb, fx0, yTop, fz0, fx1, yTop, fz0, fx1, ny, fz0, fx0, ny, fz0,
                                r * 0.78f, gCol * 0.78f, b * 0.78f);
                        quads++;
                    }
                    if (hTop > skirtSouth) {
                        float sy = (float) (skirtSouth + curvDrop - 1.0);
                        appendQuad(xyz, rgb, fx1, yTop, fz1, fx0, yTop, fz1, fx0, sy, fz1, fx1, sy, fz1,
                                r * 0.78f, gCol * 0.78f, b * 0.78f);
                        quads++;
                    }
                    if (hTop > skirtWest) {
                        float wy = (float) (skirtWest + curvDrop - 1.0);
                        appendQuad(xyz, rgb, fx0, yTop, fz1, fx0, yTop, fz0, fx0, wy, fz0, fx0, wy, fz1,
                                r * 0.88f, gCol * 0.88f, b * 0.88f);
                        quads++;
                    }
                    if (hTop > skirtEast) {
                        float ey = (float) (skirtEast + curvDrop - 1.0);
                        appendQuad(xyz, rgb, fx1, yTop, fz0, fx1, yTop, fz1, fx1, ey, fz1, fx1, ey, fz0,
                                r * 0.88f, gCol * 0.88f, b * 0.88f);
                        quads++;
                    }
                }
            }
        }

        double padXZ = ServerWorldLodGenerator.PATCH_GRID_SIZE * (1 << lod);
        AABB bounds = (quads > 0)
                ? new AABB(minX - padXZ, minY - 32.0, minZ - padXZ, maxX + padXZ, maxY + 32.0, maxZ + padXZ)
                : new AABB(anchorX, 0, anchorZ, anchorX + 1, 1, anchorZ + 1);
        return new AsyncRegionMesh(regionKey, bounds, anchorX, anchorZ, xyz.toArray(), rgb.toArray(), quads);
    }

    private static void drainReadyMeshes() {
        long activeEpoch = MESH_QUEUE.currentEpoch();
        List<BoundedLodMeshQueue.PolledMesh<RegionKey, AsyncRegionMesh>> readyBatch =
                MESH_QUEUE.pollReady(MAX_VBO_UPLOADS_PER_FRAME);
        for (BoundedLodMeshQueue.PolledMesh<RegionKey, AsyncRegionMesh> polled : readyBatch) {
            if (polled.epoch() != activeEpoch) {
                continue;
            }
            AsyncRegionMesh meshData = polled.mesh();
            if (meshData == null) {
                continue;
            }
            if (meshData.quadCount == 0) {
                GpuRegionVbo removed = GPU_REGIONS.remove(meshData.key);
                if (removed != null) {
                    totalUploadedQuads = Math.max(0, totalUploadedQuads - removed.quadCount);
                    totalUploadedVramBytes = Math.max(0L, totalUploadedVramBytes - removed.vramBytes);
                    if (removed.vbo != null) {
                        removed.vbo.close();
                    }
                }
                continue;
            }

            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder buffer = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            float[] xyz = meshData.xyz;
            float[] rgb = meshData.rgb;
            int verts = meshData.quadCount * 4;
            for (int i = 0; i < verts; i++) {
                int p = i * 3;
                buffer.addVertex(xyz[p], xyz[p + 1], xyz[p + 2])
                        .setColor(rgb[p], rgb[p + 1], rgb[p + 2], 1.0f);
            }
            MeshData built = buffer.build();
            if (built == null) {
                continue;
            }

            GpuRegionVbo existing = GPU_REGIONS.get(meshData.key);
            VertexBuffer vbo = (existing != null && existing.vbo != null)
                    ? existing.vbo
                    : new VertexBuffer(VertexBuffer.Usage.STATIC);
            if (existing != null) {
                totalUploadedQuads = Math.max(0, totalUploadedQuads - existing.quadCount);
                totalUploadedVramBytes = Math.max(0L, totalUploadedVramBytes - existing.vramBytes);
            }
            vbo.bind();
            vbo.upload(built);
            VertexBuffer.unbind();

            long vramBytes = (long) meshData.quadCount * BYTES_PER_GPU_QUAD;
            GPU_REGIONS.put(meshData.key, new GpuRegionVbo(
                    vbo, meshData.worldBounds, meshData.anchorX, meshData.anchorZ, meshData.quadCount, vramBytes));
            totalUploadedQuads += meshData.quadCount;
            totalUploadedVramBytes += vramBytes;

            if (!loggedFirstVbo) {
                loggedFirstVbo = true;
                AeronauticsPlus.LOGGER.info("AP LodHorizonRenderer v2 active: {} quads across {} regions",
                        totalUploadedQuads, GPU_REGIONS.size());
            }
        }
    }

    /** Render-thread farthest-region eviction when GPU VBO cache exceeds VRAM or region count cap. */
    private static void evictFarthestGpuRegionsIfOverBudget(double camX, double camZ) {
        while (totalUploadedVramBytes > MAX_GPU_VRAM_BYTES || GPU_REGIONS.size() > MAX_GPU_REGIONS) {
            RegionKey farthestKey = null;
            double farthestDistSq = -1.0;
            for (Map.Entry<RegionKey, GpuRegionVbo> entry : GPU_REGIONS.entrySet()) {
                GpuRegionVbo r = entry.getValue();
                double dx = r.anchorX - camX;
                double dz = r.anchorZ - camZ;
                double dSq = dx * dx + dz * dz;
                if (dSq > farthestDistSq) {
                    farthestDistSq = dSq;
                    farthestKey = entry.getKey();
                }
            }
            if (farthestKey == null) {
                break;
            }
            GpuRegionVbo evicted = GPU_REGIONS.remove(farthestKey);
            if (evicted != null) {
                totalUploadedQuads = Math.max(0, totalUploadedQuads - evicted.quadCount);
                totalUploadedVramBytes = Math.max(0L, totalUploadedVramBytes - evicted.vramBytes);
                if (evicted.vbo != null) {
                    evicted.vbo.close();
                }
            }
        }
    }

    private static void appendQuad(
            FloatArray xyz, FloatArray rgb,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float r, float g, float b) {
        xyz.add(x0, y0, z0); rgb.add(r, g, b);
        xyz.add(x1, y1, z1); rgb.add(r, g, b);
        xyz.add(x2, y2, z2); rgb.add(r, g, b);
        xyz.add(x3, y3, z3); rgb.add(r, g, b);
    }

    private static Matrix4f extendProjectionFarPlane(Matrix4f baseProj, float nearPlane, float farPlane) {
        Matrix4f proj = new Matrix4f(baseProj);
        float invRange = 1.0f / (nearPlane - farPlane);
        proj.m22((farPlane + nearPlane) * invRange);
        proj.m32((2.0f * farPlane * nearPlane) * invRange);
        return proj;
    }

    private static ExecutorService ensureMesher() {
        ExecutorService current = mesher;
        if (current != null) {
            return current;
        }
        synchronized (LodHorizonRenderer.class) {
            if (mesher == null) {
                mesher = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "ap-lod-mesher");
                    t.setDaemon(true);
                    return t;
                });
            }
            return mesher;
        }
    }

    private static boolean isIrisShadowPass() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApiInstance = apiClass.getMethod("getInstance").invoke(null);
                irisIsShadowPassMethod = apiClass.getMethod("isRenderingShadowPass");
            } catch (Throwable ignored) {
                irisApiInstance = null;
                irisIsShadowPassMethod = null;
            }
        }
        if (irisApiInstance == null || irisIsShadowPassMethod == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(irisIsShadowPassMethod.invoke(irisApiInstance));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private record RegionKey(int lodLevel, int rx, int rz) {
    }

    private record AsyncRegionMesh(
            RegionKey key,
            AABB worldBounds,
            double anchorX,
            double anchorZ,
            float[] xyz,
            float[] rgb,
            int quadCount) {
    }

    private static final class GpuRegionVbo {
        final VertexBuffer vbo;
        final AABB worldBounds;
        final double anchorX;
        final double anchorZ;
        final int quadCount;
        final long vramBytes;

        GpuRegionVbo(VertexBuffer vbo, AABB worldBounds, double anchorX, double anchorZ, int quadCount, long vramBytes) {
            this.vbo = vbo;
            this.worldBounds = worldBounds;
            this.anchorX = anchorX;
            this.anchorZ = anchorZ;
            this.quadCount = quadCount;
            this.vramBytes = vramBytes;
        }
    }

    private static final class FloatArray {
        private float[] data;
        private int size;

        FloatArray(int initialCapacity) {
            this.data = new float[initialCapacity];
        }

        void add(float a, float b, float c) {
            if (size + 3 > data.length) {
                data = java.util.Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = a;
            data[size++] = b;
            data[size++] = c;
        }

        float[] toArray() {
            return java.util.Arrays.copyOf(data, size);
        }
    }
}
