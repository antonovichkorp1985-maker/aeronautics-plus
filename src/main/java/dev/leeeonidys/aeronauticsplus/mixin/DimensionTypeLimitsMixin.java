package dev.leeeonidys.aeronauticsplus.mixin;

import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Relaxes vanilla Minecraft's {@link DimensionType} vertical codec validation bounds
 * ({@code -2032 .. +2032}, {@code maxHeight = 4064}) to allow 1:1 planetary height ranges
 * (Mariana Trench {@code -11 034 m} through Mount Everest {@code +8 849 m} and Kármán line
 * {@code +100 000 m}) as Cubic Chunks vertical strata are phased in.
 */
@Mixin(DimensionType.class)
public abstract class DimensionTypeLimitsMixin {
    private static final int CUBIC_MIN_Y = -16_384;
    private static final int CUBIC_MAX_Y = 131_072;
    private static final int CUBIC_MAX_HEIGHT = CUBIC_MAX_Y - CUBIC_MIN_Y;

    @ModifyConstant(method = "checkY", constant = @Constant(intValue = -2032), require = 0)
    private static int ap$relaxMinY(int original) {
        return CUBIC_MIN_Y;
    }

    @ModifyConstant(method = "checkY", constant = @Constant(intValue = 2032), require = 0)
    private static int ap$relaxMaxY(int original) {
        return CUBIC_MAX_Y;
    }

    @ModifyConstant(method = "checkY", constant = @Constant(intValue = 4064), require = 0)
    private static int ap$relaxMaxHeight(int original) {
        return CUBIC_MAX_HEIGHT;
    }
}
