package dev.leeeonidys.aeronauticsplus.mixin;

import dev.leeeonidys.aeronauticsplus.space.cubic.DeepCrustFiller;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * Hooks {@link ChunkStatusTasks#generateNoise} right after noise terrain generation (before
 * surface & feature/ore decoration) so any empty deep-crust gap left below TFC's {@code Y = -64}
 * floor is filled with authentic host rock and Fundamental Science deep ore lenses.
 */
@Mixin(ChunkStatusTasks.class)
public final class DeepCrustChunkFillMixin {
    @Inject(method = "generateNoise", at = @At("RETURN"), cancellable = true, require = 0)
    private static void ap$fillDeepCrustBelowTfc(
            WorldGenContext worldGenContext,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache,
            ChunkAccess chunk,
            CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        CompletableFuture<ChunkAccess> orig = cir.getReturnValue();
        if (orig != null) {
            cir.setReturnValue(orig.thenApply(c -> DeepCrustFiller.fillBelowTfcFloor(worldGenContext.level(), c)));
        }
    }

    @Inject(method = "generateCarvers", at = @At("RETURN"), cancellable = true, require = 0)
    private static void ap$stripShallowLavaAfterCarvers(
            WorldGenContext worldGenContext,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache,
            ChunkAccess chunk,
            CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        CompletableFuture<ChunkAccess> orig = cir.getReturnValue();
        if (orig != null) {
            cir.setReturnValue(orig.thenApply(c -> DeepCrustFiller.stripUnrealisticShallowLava(worldGenContext.level(), c)));
        }
    }

    @Inject(method = "generateFeatures", at = @At("RETURN"), cancellable = true, require = 0)
    private static void ap$stripShallowLavaSpringsAfterFeatures(
            WorldGenContext worldGenContext,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache,
            ChunkAccess chunk,
            CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        CompletableFuture<ChunkAccess> orig = cir.getReturnValue();
        if (orig != null) {
            cir.setReturnValue(orig.thenApply(c -> DeepCrustFiller.stripUnrealisticShallowLava(worldGenContext.level(), c)));
        }
    }
}
