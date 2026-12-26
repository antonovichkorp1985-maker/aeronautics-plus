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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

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
    private static final float LOD_NEAR_PLANE = 8.0f;
    private static final float LOD_FAR_PLANE = 180_000.0f;
    private static final int MAX_SKIRT_DEPTH_METERS = 18;
    private static final int REGION_SHIFT = 2; // 4x4 patches per GPU VBO region
    private static final int MAX_VBO_UPLOADS_PER_FRAME = 6;

    // Normalized sun light direction for crisp mountain slope shading
    private static final double SUN_X = 0.43;
    private static final double SUN_Y = 0.79;
    private static final double SUN_Z = 0.43;

    private static final Map<RegionKey, GpuRegionVbo> GPU_REGIONS = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<AsyncRegionMesh> READY_MESHES = new ConcurrentLinkedQueue<>();
    private static final AtomicBoolean MESH_JOB_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile ExecutorService mesher;

    private static long scheduledPatchVersion = -1L;
    private static String scheduledDimId = "";
    private static int scheduledBaseLod = -1;
    private static double scheduledSnapX = Double.NaN;
    private static double scheduledSnapZ = Double.NaN;
    private static volatile int totalUploadedQuads = 0;
    private static volatile int lastDrawnRegions = 0;
    private static boolean loggedFirstVbo = false;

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
        event.setNearPlaneDistance(3_000.0f * clarity);
        event.setFarPlaneDistance(Math.min(55_000.0f, 18_000.0f * clarity));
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
        Entity craft = mc.player.getVehicle() != null ? mc.player.getVehicle() : mc.player;
        double speedMPerS = craft.getDeltaMovement().length() * 20.0;
        double camAlt = Math.max(0.0, camPos.y - mc.level.getSeaLevel());

        int baseLod = ServerWorldLodGenerator.selectBaseLodLevel(camAlt, speedMPerS);
        double snapX = ServerWorldLodGenerator.snapCoordinate(camPos.x);
        double snapZ = ServerWorldLodGenerator.snapCoordinate(camPos.z);
        long patchVer = LodHorizonClientRuntime.patchVersion();
        String dimId = LodHorizonClientRuntime.activeDimensionId();
        String bodyId = LodHorizonClientRuntime.activeBodyId();

        // Only re-mesh when new patches arrive, base LOD shifts, or player crosses a 256m snapped grid cell
        boolean needsMesh = patchVer != scheduledPatchVersion
                || !dimId.equals(scheduledDimId)
                || baseLod != scheduledBaseLod
                || snapX != scheduledSnapX
                || snapZ != scheduledSnapZ;

        if (needsMesh && MESH_JOB_IN_FLIGHT.compareAndSet(false, true)) {
            scheduledPatchVersion = patchVer;
            scheduledDimId = dimId;
            scheduledBaseLod = baseLod;
            scheduledSnapX = snapX;
            scheduledSnapZ = snapZ;
            float[] fogCol = RenderSystem.getShaderFogColor().clone();
            List<LodVoxelPatchPayload> snapshot = new ArrayList<>(patches.values());
            scheduleAsyncMeshing(snapshot, snapX, snapZ, camAlt, baseLod, bodyId, fogCol);
        }

        drainReadyMeshes();

        if (GPU_REGIONS.isEmpty()) {
            return;
        }
        ShaderInstance shader = GameRenderer.getPositionColorShader();
        if (shader == null) {
            return;
        }

        Matrix4f extendedProj = extendProjectionFarPlane(event.getProjectionMatrix(), LOD_NEAR_PLANE, LOD_FAR_PLANE);
        float skyLight = Math.max(0.22f, Math.min(1.0f, 1.0f - (mc.level.getSkyDarken() / 12.0f)));
        float clarity = altitudeClarityFactor(camAlt);

        float savedFogStart = RenderSystem.getShaderFogStart();
        float savedFogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(3_000.0f * clarity);
        RenderSystem.setShaderFogEnd(Math.min(55_000.0f, 18_000.0f * clarity));

        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(skyLight, skyLight, skyLight, 1.0f);
        GL11.glDepthRange(0.99993, 0.999995);

        Frustum frustum = event.getFrustum();
        int drawn = 0;
        for (GpuRegionVbo region : GPU_REGIONS.values()) {
            if (region.quadCount <= 0 || region.vbo == null) {
                continue;
            }
            if (frustum != null && !frustum.isVisible(region.worldBounds)) {
                continue;
            }
            // Region VBO vertices have exact world Y (anchorY == 0), so -camPos.y tracks descent instantaneously!
            Matrix4f mv = new Matrix4f(event.getModelViewMatrix());
            mv.translate(
                    (float) (region.anchorX - camPos.x),
                    (float) (-camPos.y),
                    (float) (region.anchorZ - camPos.z));
            region.vbo.bind();
            region.vbo.drawWithShader(mv, extendedProj, shader);
            drawn++;
        }
        VertexBuffer.unbind();
        lastDrawnRegions = drawn;

        GL11.glDepthRange(0.0, 1.0);
        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.setShaderFogStart(savedFogStart);
        RenderSystem.setShaderFogEnd(savedFogEnd);
    }

    public static int uploadedQuadCount() {
        return totalUploadedQuads;
    }

    public static int uploadedRegionCount() {
        return GPU_REGIONS.size();
    }

    public static int lastDrawnRegionCount() {
        return lastDrawnRegions;
    }

    public static void releaseGpuBuffer() {
        READY_MESHES.clear();
        for (GpuRegionVbo region : GPU_REGIONS.values()) {
            if (region.vbo != null) {
                region.vbo.close();
            }
        }
        GPU_REGIONS.clear();
        scheduledPatchVersion = -1L;
        scheduledSnapX = Double.NaN;
        scheduledSnapZ = Double.NaN;
        totalUploadedQuads = 0;
        lastDrawnRegions = 0;
    }

    /** Altitude clarity multiplier from real ISA/ChemMod air density. */
    public static float altitudeClarityFactor(double altitudeMeters) {
        double rho = ChemAtmosphereHooks.densityKgPerM3(Math.max(0.0, altitudeMeters));
        double ratio = Math.max(0.18, Math.min(1.0, rho / 1.225));
        return (float) Math.min(3.5, 1.0 / Math.sqrt(ratio));
    }

    private static void scheduleAsyncMeshing(
            List<LodVoxelPatchPayload> snapshot,
            double snapX,
            double snapZ,
            double camAltitudeMeters,
            int baseLod,
            String bodyId,
            float[] fogCol) {
        ensureMesher().submit(() -> {
            try {
                float clarity = altitudeClarityFactor(camAltitudeMeters);
                double hazeStart = 2_800.0 * clarity;
                double hazeRange = 16_000.0 * clarity;

                Map<RegionKey, List<LodVoxelPatchPayload>> byRegion = new HashMap<>();
                Set<LodHorizonClientRuntime.ClientPatchKey> presentPatches = new HashSet<>(snapshot.size() * 2);
                for (LodVoxelPatchPayload patch : snapshot) {
                    if (patch.lodLevel() < baseLod) {
                        continue;
                    }
                    presentPatches.add(new LodHorizonClientRuntime.ClientPatchKey(
                            patch.lodLevel(), patch.patchX(), patch.patchZ()));
                    RegionKey rk = new RegionKey(
                            patch.lodLevel(),
                            patch.patchX() >> REGION_SHIFT,
                            patch.patchZ() >> REGION_SHIFT);
                    byRegion.computeIfAbsent(rk, k -> new ArrayList<>()).add(patch);
                }

                // Queue empty removals for stale regions (e.g. finer LODs retired when climbing to Mach 3)
                Set<RegionKey> existingKeys = new HashSet<>(GPU_REGIONS.keySet());
                for (RegionKey oldKey : existingKeys) {
                    if (!byRegion.containsKey(oldKey)) {
                        READY_MESHES.add(new AsyncRegionMesh(
                                oldKey, new AABB(0, 0, 0, 1, 1, 1), 0.0, 0.0, new float[0], new float[0], 0));
                    }
                }

                for (Map.Entry<RegionKey, List<LodVoxelPatchPayload>> entry : byRegion.entrySet()) {
                    AsyncRegionMesh built = buildRegionMeshOffThread(
                            entry.getKey(), entry.getValue(), presentPatches, snapX, snapZ, baseLod,
                            bodyId, fogCol, hazeStart, hazeRange);
                    READY_MESHES.add(built);
                }
            } finally {
                MESH_JOB_IN_FLIGHT.set(false);
            }
        });
    }

    private static AsyncRegionMesh buildRegionMeshOffThread(
            RegionKey regionKey,
            List<LodVoxelPatchPayload> patches,
            Set<LodHorizonClientRuntime.ClientPatchKey> presentPatches,
            double snapX,
            double snapZ,
            int baseLod,
            String bodyId,
            float[] fogCol,
            double hazeStart,
            double hazeRange) {
        int lod = regionKey.lodLevel();
        double innerHalf = ServerWorldLodGenerator.squareInnerHalfExtentMeters(lod, baseLod);
        double outerHalf = ServerWorldLodGenerator.squareOuterHalfExtentMeters(lod);
        boolean isFallbackLayer = (lod == ServerWorldLodGenerator.FALLBACK_LOD_LEVEL && baseLod < lod);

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

                    // Strict grid-aligned square bounds; if a finer patch hasn't arrived yet, FALLBACK_LOD_LEVEL fills the gap!
                    double boxDist = Math.max(Math.abs(cx - snapX), Math.abs(cz - snapZ));
                    if (boxDist >= outerHalf) {
                        continue;
                    }
                    boolean fallbackFill = false;
                    if (boxDist < innerHalf) {
                        if (!isFallbackLayer || hasFinerPatchCovering(presentPatches, baseLod, lod, cx, cz, snapX, snapZ)) {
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

                    // 3D directional sunlight + slope normal shading (sunlit mountain ridges & shaded valleys)
                    double nx = -(hEast - hWest);
                    double nySlope = 2.0 * cell;
                    double nz = -(hSouth - hNorth);
                    double nLen = Math.sqrt(nx * nx + nySlope * nySlope + nz * nz);
                    double nDotL = (nx * SUN_X + nySlope * SUN_Y + nz * SUN_Z) / nLen;
                    float sunShade = (float) Math.max(0.70, Math.min(1.14, 0.55 + 0.58 * nDotL));

                    int packed = colors[idx];
                    float baseR = Math.min(1.0f, (((packed >> 16) & 0xFF) / 255.0f) * sunShade);
                    float baseG = Math.min(1.0f, (((packed >> 8) & 0xFF) / 255.0f) * sunShade);
                    float baseB = Math.min(1.0f, ((packed & 0xFF) / 255.0f) * sunShade);

                    double horizDist = Math.hypot(cx - snapX, cz - snapZ);
                    float haze = (float) Math.max(0.0, Math.min(0.84, (horizDist - hazeStart) / hazeRange));
                    float r = baseR * (1.0f - haze) + fogCol[0] * haze;
                    float gCol = baseG * (1.0f - haze) + fogCol[1] * haze;
                    float b = baseB * (1.0f - haze) + fogCol[2] * haze;

                    double curvDrop = PlanetaryReliefSampler.curvatureDropMeters(bodyId, horizDist);
                    double worldYTop = hTop + curvDrop - (fallbackFill ? 0.75 : 0.0);
                    double worldYBot = worldYTop - MAX_SKIRT_DEPTH_METERS;

                    if (x0 < minX) minX = x0;
                    if (x1 > maxX) maxX = x1;
                    if (z0 < minZ) minZ = z0;
                    if (z1 > maxZ) maxZ = z1;
                    if (worldYBot < minY) minY = worldYBot;
                    if (worldYTop > maxY) maxY = worldYTop;

                    // Store EXACT world Y (anchorY = 0) so vertical camera motion has zero lag!
                    float yTop = (float) worldYTop;
                    float yBot = (float) worldYBot;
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

                    // Boundary skirts prevent cracks across LOD tier transitions
                    int skirtNorth = (iz > 0) ? hNorth : hTop - MAX_SKIRT_DEPTH_METERS;
                    int skirtSouth = (iz + 1 < g) ? hSouth : hTop - MAX_SKIRT_DEPTH_METERS;
                    int skirtWest = (ix > 0) ? hWest : hTop - MAX_SKIRT_DEPTH_METERS;
                    int skirtEast = (ix + 1 < g) ? hEast : hTop - MAX_SKIRT_DEPTH_METERS;

                    if (hTop > skirtNorth) {
                        float ny = Math.max(yBot, (float) (skirtNorth + curvDrop));
                        appendQuad(xyz, rgb, fx0, yTop, fz0, fx1, yTop, fz0, fx1, ny, fz0, fx0, ny, fz0,
                                r * 0.74f, gCol * 0.74f, b * 0.74f);
                        quads++;
                    }
                    if (hTop > skirtSouth) {
                        float sy = Math.max(yBot, (float) (skirtSouth + curvDrop));
                        appendQuad(xyz, rgb, fx1, yTop, fz1, fx0, yTop, fz1, fx0, sy, fz1, fx1, sy, fz1,
                                r * 0.74f, gCol * 0.74f, b * 0.74f);
                        quads++;
                    }
                    if (hTop > skirtWest) {
                        float wy = Math.max(yBot, (float) (skirtWest + curvDrop));
                        appendQuad(xyz, rgb, fx0, yTop, fz1, fx0, yTop, fz0, fx0, wy, fz0, fx0, wy, fz1,
                                r * 0.86f, gCol * 0.86f, b * 0.86f);
                        quads++;
                    }
                    if (hTop > skirtEast) {
                        float ey = Math.max(yBot, (float) (skirtEast + curvDrop));
                        appendQuad(xyz, rgb, fx1, yTop, fz0, fx1, yTop, fz1, fx1, ey, fz1, fx1, ey, fz0,
                                r * 0.86f, gCol * 0.86f, b * 0.86f);
                        quads++;
                    }
                }
            }
        }

        AABB bounds = (quads > 0)
                ? new AABB(minX, minY, minZ, maxX, maxY, maxZ)
                : new AABB(anchorX, 0, anchorZ, anchorX + 1, 1, anchorZ + 1);
        return new AsyncRegionMesh(regionKey, bounds, anchorX, anchorZ, xyz.toArray(), rgb.toArray(), quads);
    }

    /** Check whether a finer LOD patch covering (cx, cz) has already arrived from the server. */
    private static boolean hasFinerPatchCovering(
            Set<LodHorizonClientRuntime.ClientPatchKey> presentPatches,
            int baseLod,
            int fallbackLod,
            double cx,
            double cz,
            double snapX,
            double snapZ) {
        double boxDist = Math.max(Math.abs(cx - snapX), Math.abs(cz - snapZ));
        for (int finer = baseLod; finer < fallbackLod; finer++) {
            double fMin = ServerWorldLodGenerator.squareInnerHalfExtentMeters(finer, baseLod);
            double fMax = ServerWorldLodGenerator.squareOuterHalfExtentMeters(finer);
            if (boxDist >= fMin && boxDist < fMax) {
                int span = ServerWorldLodGenerator.PATCH_GRID_SIZE * (1 << finer);
                int px = Math.floorDiv((int) Math.floor(cx), span);
                int pz = Math.floorDiv((int) Math.floor(cz), span);
                return presentPatches.contains(new LodHorizonClientRuntime.ClientPatchKey(finer, px, pz));
            }
        }
        return false;
    }

    private static void drainReadyMeshes() {
        int uploads = 0;
        while (uploads < MAX_VBO_UPLOADS_PER_FRAME) {
            AsyncRegionMesh meshData = READY_MESHES.poll();
            if (meshData == null) {
                break;
            }
            if (meshData.quadCount == 0) {
                GpuRegionVbo removed = GPU_REGIONS.remove(meshData.key);
                if (removed != null) {
                    totalUploadedQuads = Math.max(0, totalUploadedQuads - removed.quadCount);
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
            }
            vbo.bind();
            vbo.upload(built);
            VertexBuffer.unbind();

            GPU_REGIONS.put(meshData.key, new GpuRegionVbo(
                    vbo, meshData.worldBounds, meshData.anchorX, meshData.anchorZ, meshData.quadCount));
            totalUploadedQuads += meshData.quadCount;
            uploads++;

            if (!loggedFirstVbo) {
                loggedFirstVbo = true;
                AeronauticsPlus.LOGGER.info("AP LodHorizonRenderer v2 active: {} quads across {} regions",
                        totalUploadedQuads, GPU_REGIONS.size());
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

        GpuRegionVbo(VertexBuffer vbo, AABB worldBounds, double anchorX, double anchorZ, int quadCount) {
            this.vbo = vbo;
            this.worldBounds = worldBounds;
            this.anchorX = anchorX;
            this.anchorZ = anchorZ;
            this.quadCount = quadCount;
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
