package dev.leeeonidys.aeronauticsplus.mixin;

import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Removes vanilla Minecraft's artificial 29,999,984-block horizontal world border clamp
 * so 1:1 planetary coordinates (Earth equatorial circumference 40,075 km and beyond)
 * are never artificially truncated by the world border.
 */
@Mixin(WorldBorder.class)
public abstract class WorldBorderLimitsMixin {
    /** Expanded horizontal radius limit (200,000 km) covering 1:1 Earth and gas/ice worlds. */
    private static final int EXPANDED_MAX_SIZE = 200_000_000;

    @Inject(method = "getAbsoluteMaxSize", at = @At("HEAD"), cancellable = true, require = 0)
    private void ap$expandAbsoluteMaxSize(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(EXPANDED_MAX_SIZE);
    }
}
