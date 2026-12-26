package dev.leeeonidys.aeronauticsplus.mixin;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.lod.VelocityChunkTrackingPlanner;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Surgical velocity/altitude chunk tracking mixin for {@link ChunkMap}.
 *
 * <p>Preserves 100% vanilla behaviour near the surface. In the transition zone
 * ({@code 300..450 m} or {@code 35..150 m/s}), shrinks vanilla tracking to a {@code 5×5}
 * velocity-shifted window. Above {@code 450 m} or {@code 150 m/s}, returns {@code true} from
 * {@code skipPlayer} (preventing {@code DistanceManager.addPlayer} so 0 new vanilla chunks
 * are generated) and sets {@code ChunkTrackingView.EMPTY}, while leaving
 * {@code ForcedChunks}, Create train tickets, and Aeronautics contraption tickets intact.</p>
 */
@Mixin(ChunkMap.class)
public abstract class VelocityAheadChunkMapMixin {
    @Unique
    private static boolean aeronauticsplus$loggedActivation = false;
    @Unique
    private static boolean aeronauticsplus$loggedZeroVanilla = false;
    @Shadow
    @Final
    ServerLevel level;

    @Shadow
    abstract int getPlayerViewDistance(ServerPlayer player);

    @Shadow
    protected abstract void applyChunkTrackingView(ServerPlayer player, ChunkTrackingView view);

    @Unique
    private VelocityChunkTrackingPlanner.TrackingPlan aeronauticsplus$computePlan(ServerPlayer player) {
        if (player == null || player.level() != this.level) {
            return null;
        }
        Entity craft = player.getVehicle() != null ? player.getVehicle() : player;
        Vec3 vTick = craft.getDeltaMovement();
        double vx = vTick.x * 20.0;
        double vz = vTick.z * 20.0;
        double altitudeM = Math.max(0.0, craft.getY() - this.level.getSeaLevel());
        ChunkPos playerChunk = player.chunkPosition();
        int serverDist = this.getPlayerViewDistance(player);
        return VelocityChunkTrackingPlanner.plan(playerChunk.x, playerChunk.z, vx, vz, altitudeM, serverDist);
    }

    @Inject(method = "skipPlayer", at = @At("HEAD"), cancellable = true, require = 0)
    private void aeronauticsplus$skipVanillaGenerationAtAltitudeOrSpeed(
            ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        VelocityChunkTrackingPlanner.TrackingPlan plan = this.aeronauticsplus$computePlan(player);
        if (plan != null && plan.skipVanillaChunkGeneration()) {
            if (!aeronauticsplus$loggedZeroVanilla) {
                aeronauticsplus$loggedZeroVanilla = true;
                Entity craft = player.getVehicle() != null ? player.getVehicle() : player;
                Vec3 vTick = craft.getDeltaMovement();
                AeronauticsPlus.LOGGER.info(
                        "AP VelocityAheadChunkMapMixin zero-vanilla mode active (skipPlayer=true) at alt={}m speed={}m/s",
                        Math.round(Math.max(0.0, craft.getY() - this.level.getSeaLevel())),
                        Math.round(Math.hypot(vTick.x * 20.0, vTick.z * 20.0)));
            }
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "updateChunkTracking", at = @At("HEAD"), cancellable = true, require = 0)
    private void aeronauticsplus$velocityAheadTracking(ServerPlayer player, CallbackInfo ci) {
        VelocityChunkTrackingPlanner.TrackingPlan plan = this.aeronauticsplus$computePlan(player);
        if (plan == null || !plan.active()) {
            return; // Low speed & low altitude: 100% vanilla tracking untouched
        }

        if (plan.skipVanillaChunkGeneration()) {
            if (player.getChunkTrackingView() != ChunkTrackingView.EMPTY) {
                this.applyChunkTrackingView(player, ChunkTrackingView.EMPTY);
            }
            ci.cancel();
            return;
        }

        ChunkPos targetCenter = new ChunkPos(plan.centerChunkX(), plan.centerChunkZ());
        int targetRadius = plan.viewDistanceChunks();
        if (player.getChunkTrackingView() instanceof ChunkTrackingView.Positioned existing
                && existing.center().equals(targetCenter)
                && existing.viewDistance() == targetRadius) {
            ci.cancel();
            return;
        }

        if (!aeronauticsplus$loggedActivation) {
            aeronauticsplus$loggedActivation = true;
            Entity craft = player.getVehicle() != null ? player.getVehicle() : player;
            Vec3 vTick = craft.getDeltaMovement();
            AeronauticsPlus.LOGGER.info(
                    "AP VelocityAheadChunkMapMixin active: shrinking vanilla view radius {} -> {} chunks at alt={}m speed={}m/s",
                    this.getPlayerViewDistance(player),
                    targetRadius,
                    Math.round(Math.max(0.0, craft.getY() - this.level.getSeaLevel())),
                    Math.round(Math.hypot(vTick.x * 20.0, vTick.z * 20.0)));
        }
        this.applyChunkTrackingView(player, ChunkTrackingView.of(targetCenter, targetRadius));
        ci.cancel();
    }
}
