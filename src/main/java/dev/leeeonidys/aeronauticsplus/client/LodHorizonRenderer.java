package dev.leeeonidys.aeronauticsplus.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.lod.CubicSectionKey;
import dev.leeeonidys.aeronauticsplus.space.lod.ParallelLodBatchStreamer;
import dev.leeeonidys.aeronauticsplus.space.lod.PlanetaryReliefSampler;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * GPU-accelerated (persistent {@link VertexBuffer} VBO) NeoForge renderer for distant 3D cubic
 * LOD terrain ("земная гладь", TFC mountain ranges, Everest peaks, and planetary curvature
 * beyond vanilla's loaded chunk radius).
 *
 * <p>Key optimizations & compatibility:
 * <ul>
 *   <li><b>GPU-resident VBO:</b> geometry is built relative to an anchor and uploaded once to a
 *       static GPU {@link VertexBuffer}; normal frames execute a single GPU draw call with a
 *       camera-offset matrix translation and zero per-frame CPU vertex building.</li>
 *   <li><b>Sodium / Iris compatible:</b> uses vanilla {@link VertexBuffer} and
 *       {@link GameRenderer#getPositionColorShader()}, restores GL state cleanly, and skips
 *       Iris shadow-map passes via reflection on {@code IrisApi}.</li>
 *   <li><b>Distant Horizons / Voxy compatible:</b> yields automatically when another full LOD
 *       renderer is installed.</li>
 * </ul></p>
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class LodHorizonRenderer {
    private static final double VBO_REBUILD_MOVE_METERS = 64.0;

    private static VertexBuffer gpuVbo;
    private static long uploadedCommitVersion = -1L;
    private static String uploadedBodyId = "";
    private static int uploadedRenderDistance = -1;
    private static Vec3 vboAnchor = Vec3.ZERO;
    private static boolean vboHasGeometry = false;

    private static boolean irisChecked = false;
    private static Object irisApiInstance;
    private static Method irisIsShadowPassMethod;

    private LodHorizonRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            return;
        }
        if (LodHorizonClientRuntime.isExternalLodRendererActive() || isIrisShadowPass()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        Map<CubicSectionKey, ParallelLodBatchStreamer.CubicLodSample> samples =
                LodHorizonClientRuntime.committedSamples();
        if (samples.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        int renderDistChunks = mc.options.getEffectiveRenderDistance();
        long commitVer = LodHorizonClientRuntime.commitVersion();
        String bodyId = LodHorizonClientRuntime.activeBodyId();

        boolean needsRebuild = gpuVbo == null
                || commitVer != uploadedCommitVersion
                || !bodyId.equals(uploadedBodyId)
                || renderDistChunks != uploadedRenderDistance
                || camPos.distanceToSqr(vboAnchor) > (VBO_REBUILD_MOVE_METERS * VBO_REBUILD_MOVE_METERS);

        if (needsRebuild) {
            rebuildGpuVbo(samples, camPos, renderDistChunks, bodyId, LodHorizonClientRuntime.activeSeed(), commitVer);
        }
        if (!vboHasGeometry || gpuVbo == null) {
            return;
        }

        ShaderInstance shader = GameRenderer.getPositionColorShader();
        if (shader == null) {
            return;
        }

        // Single GPU draw call: translate VBO anchor into current camera-relative space
        Matrix4f modelView = new Matrix4f(event.getModelViewMatrix());
        modelView.translate(
                (float) (vboAnchor.x - camPos.x),
                (float) (vboAnchor.y - camPos.y),
                (float) (vboAnchor.z - camPos.z));

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableCull();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

        gpuVbo.bind();
        gpuVbo.drawWithShader(modelView, event.getProjectionMatrix(), shader);
        VertexBuffer.unbind();

        RenderSystem.enableCull();
    }

    /** Release GPU VBO cleanly on logout or dimension change. */
    public static void releaseGpuBuffer() {
        if (gpuVbo != null) {
            gpuVbo.close();
            gpuVbo = null;
        }
        uploadedCommitVersion = -1L;
        vboHasGeometry = false;
    }

    private static void rebuildGpuVbo(
            Map<CubicSectionKey, ParallelLodBatchStreamer.CubicLodSample> samples,
            Vec3 anchor,
            int renderDistChunks,
            String bodyId,
            long seed,
            long commitVer) {
        double vanillaRadiusMeters = Math.max(64.0, (renderDistChunks - 1) * 16.0);
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        boolean anyQuad = false;

        for (ParallelLodBatchStreamer.CubicLodSample sample : samples.values()) {
            if (!sample.containsSurface() || sample.key().lodLevel() == 0) {
                continue;
            }
            CubicSectionKey key = sample.key();
            double size = key.sizeMeters();
            double x0 = key.cx() * size;
            double z0 = key.cz() * size;
            double cx = x0 + 0.5 * size;
            double cz = z0 + 0.5 * size;

            double dx = cx - anchor.x;
            double dz = cz - anchor.z;
            double horizDist = Math.hypot(dx, dz);
            if (horizDist < vanillaRadiusMeters) {
                continue;
            }

            PlanetaryReliefSampler.ReliefSample relief =
                    PlanetaryReliefSampler.sample(bodyId, seed, cx, cz);
            double curvDrop = PlanetaryReliefSampler.curvatureDropMeters(bodyId, horizDist);
            float y = (float) (relief.elevationMeters() + curvDrop - anchor.y);

            float haze = (float) Math.min(0.65, horizDist / 80_000.0);
            float r = relief.r() * (1.0f - haze) + 0.55f * haze;
            float g = relief.g() * (1.0f - haze) + 0.70f * haze;
            float b = relief.b() * (1.0f - haze) + 0.88f * haze;

            float fx0 = (float) (x0 - anchor.x);
            float fz0 = (float) (z0 - anchor.z);
            float fx1 = (float) (x0 + size - anchor.x);
            float fz1 = (float) (z0 + size - anchor.z);

            buffer.addVertex(fx0, y, fz0).setColor(r, g, b, 1.0f);
            buffer.addVertex(fx0, y, fz1).setColor(r, g, b, 1.0f);
            buffer.addVertex(fx1, y, fz1).setColor(r, g, b, 1.0f);
            buffer.addVertex(fx1, y, fz0).setColor(r, g, b, 1.0f);
            anyQuad = true;
        }

        vboAnchor = anchor;
        uploadedCommitVersion = commitVer;
        uploadedBodyId = bodyId;
        uploadedRenderDistance = renderDistChunks;

        if (!anyQuad) {
            vboHasGeometry = false;
            return;
        }
        MeshData mesh = buffer.build();
        if (mesh == null) {
            vboHasGeometry = false;
            return;
        }
        if (gpuVbo == null) {
            gpuVbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        }
        gpuVbo.bind();
        gpuVbo.upload(mesh);
        VertexBuffer.unbind();
        vboHasGeometry = true;
    }

    /** Reflection guard for Iris/Oculus shadow-map passes (zero hard Iris dependency). */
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
}
