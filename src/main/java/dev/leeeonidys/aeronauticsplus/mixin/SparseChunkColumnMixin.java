package dev.leeeonidys.aeronauticsplus.mixin;

import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sparse section optimization for tall 4,064 m worlds ({@code 254} sections per chunk):
 * caches the highest non-empty {@link LevelChunkSection} index in {@link ChunkAccess} so
 * lighting, spawning, and height queries do not repeatedly scan 150–230 empty air sections
 * above terrain on every tick.
 */
@Mixin(ChunkAccess.class)
public abstract class SparseChunkColumnMixin {
    @Shadow
    @Final
    protected LevelChunkSection[] sections;

    @Unique
    private int ap$cachedHighestSectionIdx = Integer.MIN_VALUE;

    @Unique
    private int ap$cacheValidTicks = 0;

    @Inject(method = "getHighestFilledSectionIndex", at = @At("HEAD"), cancellable = true, require = 0)
    private void ap$fastHighestFilledSection(CallbackInfoReturnable<Integer> cir) {
        if (this.sections == null || this.sections.length <= 48) {
            return; // Normal vanilla height — no caching needed
        }
        if (this.ap$cachedHighestSectionIdx != Integer.MIN_VALUE && this.ap$cacheValidTicks > 0) {
            this.ap$cacheValidTicks--;
            cir.setReturnValue(this.ap$cachedHighestSectionIdx);
            return;
        }
        for (int i = this.sections.length - 1; i >= 0; i--) {
            LevelChunkSection sec = this.sections[i];
            if (sec != null && !sec.hasOnlyAir()) {
                this.ap$cachedHighestSectionIdx = i;
                this.ap$cacheValidTicks = 20;
                cir.setReturnValue(i);
                return;
            }
        }
        this.ap$cachedHighestSectionIdx = -1;
        this.ap$cacheValidTicks = 20;
        cir.setReturnValue(-1);
    }
}
