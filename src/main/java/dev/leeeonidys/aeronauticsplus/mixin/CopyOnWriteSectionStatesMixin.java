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

import java.util.concurrent.ConcurrentHashMap;

/**
 * Copy-On-Write sparse {@link LevelChunkSection} block-state container pooling for BOTH empty sky
 * sections AND uniform underground rock / deep ocean water sections.
 *
 * <p>In tall and deep 1:1 worlds (Everest sky, Mariana ocean, Kola crust), the vast majority of
 * 16×16×16 sections are either pure air, pure water, or pure uniform rock (stone, deepslate, TFC
 * basalt/granite/gabbro/etc.). Instead of allocating a private {@link PalettedContainer} for each
 * uniform section, all sections with the same uniform {@link BlockState} share a single immutable
 * container while keeping their own biome container untouched. The first mutating {@code setBlockState}
 * transparently promotes the section to a private container (Copy-On-Write), and {@code recalcBlockCounts}
 * compacts uniform sections back to the shared pool.</p>
 *
 * <p>100% transparent to Sodium 0.8, Iris 1.8, Create, Create Aeronautics, Fundamental Science, and TFC.</p>
 */
@Mixin(LevelChunkSection.class)
public abstract class CopyOnWriteSectionStatesMixin {
    @Unique
    private static final int AP_MAX_SHARED_UNIFORM_TYPES = 256;

    @Unique
    private static final PalettedContainer<BlockState> AP_SHARED_EMPTY_STATES = new PalettedContainer<>(
            Block.BLOCK_STATE_REGISTRY,
            Blocks.AIR.defaultBlockState(),
            PalettedContainer.Strategy.SECTION_STATES);

    @Unique
    private static final ConcurrentHashMap<BlockState, PalettedContainer<BlockState>> AP_SHARED_UNIFORM_STATES =
            new ConcurrentHashMap<>();

    @Shadow
    @Final
    @Mutable
    private PalettedContainer<BlockState> states;

    @Shadow
    private short nonEmptyBlockCount;

    /** Non-null when {@link #states} currently points to a shared immutable uniform container. */
    @Unique
    private BlockState ap$sharedFillState;

    @Unique
    private static PalettedContainer<BlockState> ap$getOrCreateUniformPool(BlockState fillState) {
        if (fillState.isAir()) {
            return AP_SHARED_EMPTY_STATES;
        }
        PalettedContainer<BlockState> existing = AP_SHARED_UNIFORM_STATES.get(fillState);
        if (existing != null) {
            return existing;
        }
        if (AP_SHARED_UNIFORM_STATES.size() >= AP_MAX_SHARED_UNIFORM_TYPES) {
            return null;
        }
        return AP_SHARED_UNIFORM_STATES.computeIfAbsent(fillState, st -> new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY,
                st,
                PalettedContainer.Strategy.SECTION_STATES));
    }

    /**
     * On empty-section creation, replace the freshly allocated air-only container with the shared
     * read-only empty container so GC immediately reclaims empty air containers in tall columns.
     */
    @Inject(method = "<init>(Lnet/minecraft/core/Registry;)V", at = @At("RETURN"), require = 0)
    private void ap$poolNewEmptySection(CallbackInfo ci) {
        if (this.nonEmptyBlockCount == 0) {
            this.states = AP_SHARED_EMPTY_STATES;
            this.ap$sharedFillState = Blocks.AIR.defaultBlockState();
            SparseSectionStats.recordPooledEmpty();
        }
    }

    /**
     * Copy-On-Write guard before any block mutation: if writing the exact same uniform block state
     * into a shared uniform section, short-circuit with zero allocation; otherwise promote to a
     * private {@link PalettedContainer} initialized to {@link #ap$sharedFillState} first.
     */
    @Inject(
            method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void ap$copyOnWriteBeforeSet(
            int x, int y, int z, BlockState state, boolean useLocks,
            CallbackInfoReturnable<BlockState> cir) {
        BlockState shared = this.ap$sharedFillState;
        if (shared != null) {
            if (state == shared) {
                cir.setReturnValue(shared);
                return;
            }
            this.states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY,
                    shared,
                    PalettedContainer.Strategy.SECTION_STATES);
            this.ap$sharedFillState = null;
            SparseSectionStats.recordCopyOnWrite();
        }
    }

    /**
     * Guard {@code read(FriendlyByteBuf)} so network chunk deserialization never writes into a
     * shared immutable container.
     */
    @Inject(method = "read(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("HEAD"), require = 0)
    private void ap$copyOnWriteBeforeNetworkRead(CallbackInfo ci) {
        BlockState shared = this.ap$sharedFillState;
        if (shared != null) {
            this.states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY,
                    shared,
                    PalettedContainer.Strategy.SECTION_STATES);
            this.ap$sharedFillState = null;
            SparseSectionStats.recordCopyOnWrite();
        }
    }

    /**
     * Skip {@code ThreadingDetector} acquire/release on immutable shared containers so concurrent
     * Sodium and chunkgen worker threads can read uniform air/rock/water sections lock-free.
     */
    @Inject(method = "acquire()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void ap$skipAcquireOnSharedUniform(CallbackInfo ci) {
        if (this.ap$sharedFillState != null) {
            ci.cancel();
        }
    }

    @Inject(method = "release()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void ap$skipReleaseOnSharedUniform(CallbackInfo ci) {
        if (this.ap$sharedFillState != null) {
            ci.cancel();
        }
    }

    /**
     * After {@code recalcBlockCounts()}, compact empty air sections OR completely uniform solid /
     * water sections ({@code nonEmptyBlockCount == 4096}, single-entry palette) back to the shared
     * immutable COW pool.
     */
    @Inject(method = "recalcBlockCounts()V", at = @At("RETURN"), require = 0)
    private void ap$compactUniformAfterRecalc(CallbackInfo ci) {
        if (this.ap$sharedFillState != null || this.states == null) {
            return;
        }
        if (this.nonEmptyBlockCount == 0) {
            this.states = AP_SHARED_EMPTY_STATES;
            this.ap$sharedFillState = Blocks.AIR.defaultBlockState();
            SparseSectionStats.recordCompactedToEmpty();
            return;
        }
        if (this.nonEmptyBlockCount == 4096) {
            BlockState first = this.states.get(0, 0, 0);
            if (first != null && !first.isAir() && !this.states.maybeHas(s -> s != first)) {
                PalettedContainer<BlockState> shared = ap$getOrCreateUniformPool(first);
                if (shared != null) {
                    this.states = shared;
                    this.ap$sharedFillState = first;
                    SparseSectionStats.recordCompactedUniformSolid();
                }
            }
        }
    }
}
