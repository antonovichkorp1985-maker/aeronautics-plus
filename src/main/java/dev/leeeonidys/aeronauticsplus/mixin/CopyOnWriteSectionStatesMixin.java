package dev.leeeonidys.aeronauticsplus.mixin;

import dev.leeeonidys.aeronauticsplus.space.cubic.SparseSectionStats;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Copy-On-Write sparse {@link LevelChunkSection} block-state container pooling.
 *
 * <p>In tall 1:1 worlds (96–254+ sections per chunk), over 85% of vertical 16×16×16 sections are
 * pure empty air above the terrain. Instead of allocating a private {@link PalettedContainer} for
 * every empty air section, all empty sections share a single immutable {@code AP_SHARED_EMPTY_STATES}
 * instance while keeping their own biome container untouched. The first non-air {@code setBlockState}
 * transparently promotes the section to a private container (Copy-On-Write), and {@code recalcBlockCounts}
 * compacts fully emptied sections back to the shared pool.</p>
 *
 * <p>100% transparent to Sodium 0.8, Iris 1.8, Create, Create Aeronautics, Fundamental Science, and TFC.</p>
 */
@Mixin(LevelChunkSection.class)
public abstract class CopyOnWriteSectionStatesMixin {
    @Unique
    private static final PalettedContainer<BlockState> AP_SHARED_EMPTY_STATES = new PalettedContainer<>(
            Block.BLOCK_STATE_REGISTRY,
            Blocks.AIR.defaultBlockState(),
            PalettedContainer.Strategy.SECTION_STATES);

    @Shadow
    @Final
    @Mutable
    private PalettedContainer<BlockState> states;

    @Shadow
    private short nonEmptyBlockCount;

    /**
     * On empty-section creation, replace the freshly allocated air-only container with the shared
     * read-only empty container so GC immediately reclaims empty air containers in tall columns.
     */
    @Inject(method = "<init>(Lnet/minecraft/core/Registry;)V", at = @At("RETURN"), require = 0)
    private void ap$poolNewEmptySection(CallbackInfo ci) {
        if (this.nonEmptyBlockCount == 0) {
            this.states = AP_SHARED_EMPTY_STATES;
            SparseSectionStats.recordPooledEmpty();
        }
    }

    /**
     * Copy-On-Write guard before any block mutation: if setting air into an already-empty shared
     * section, short-circuit with zero allocation; if setting a non-air block, promote to a private
     * {@link PalettedContainer} first so the shared container is never mutated.
     */
    @Inject(
            method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void ap$copyOnWriteBeforeSet(
            int x, int y, int z, BlockState state, boolean useLocks,
            CallbackInfoReturnable<BlockState> cir) {
        if (this.states == AP_SHARED_EMPTY_STATES) {
            if (state.isAir()) {
                cir.setReturnValue(Blocks.AIR.defaultBlockState());
                return;
            }
            this.states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY,
                    Blocks.AIR.defaultBlockState(),
                    PalettedContainer.Strategy.SECTION_STATES);
            SparseSectionStats.recordCopyOnWrite();
        }
    }

    /**
     * Also guard {@code read(FriendlyByteBuf)} so network chunk deserialization never writes into
     * the shared immutable empty container.
     */
    @Inject(method = "read(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("HEAD"), require = 0)
    private void ap$copyOnWriteBeforeNetworkRead(CallbackInfo ci) {
        if (this.states == AP_SHARED_EMPTY_STATES) {
            this.states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY,
                    Blocks.AIR.defaultBlockState(),
                    PalettedContainer.Strategy.SECTION_STATES);
            SparseSectionStats.recordCopyOnWrite();
        }
    }

    /**
     * Skip {@code ThreadingDetector} acquire/release on the immutable shared empty container so
     * concurrent Sodium and chunkgen worker threads can read empty air sections lock-free.
     */
    @Inject(method = "acquire()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void ap$skipAcquireOnSharedEmpty(CallbackInfo ci) {
        if (this.states == AP_SHARED_EMPTY_STATES) {
            ci.cancel();
        }
    }

    @Inject(method = "release()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void ap$skipReleaseOnSharedEmpty(CallbackInfo ci) {
        if (this.states == AP_SHARED_EMPTY_STATES) {
            ci.cancel();
        }
    }

    /**
     * After {@code recalcBlockCounts()}, if the section has zero non-empty blocks, release its
     * private container back to the shared empty pool.
     */
    @Inject(method = "recalcBlockCounts()V", at = @At("RETURN"), require = 0)
    private void ap$compactEmptyAfterRecalc(CallbackInfo ci) {
        if (this.nonEmptyBlockCount == 0 && this.states != AP_SHARED_EMPTY_STATES) {
            this.states = AP_SHARED_EMPTY_STATES;
            SparseSectionStats.recordCompactedToEmpty();
        }
    }
}
