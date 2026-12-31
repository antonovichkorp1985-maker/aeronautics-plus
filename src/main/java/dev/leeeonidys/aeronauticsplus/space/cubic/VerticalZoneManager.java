package dev.leeeonidys.aeronauticsplus.space.cubic;

/**
 * Floating-Origin Vertical Zone ("long 1 / long 2 / ...") coordinate engine for 1:1 planetary
 * worlds in Minecraft 1.21.1.
 *
 * <p>Vanilla {@code BlockPos.asLong()} packs signed Y into 12 bits ({@code [-2048 .. +2047]}),
 * which caps a single flat coordinate space at 4,096 blocks. Instead of breaking binary
 * compatibility with Sodium 0.8, TFC, Create, and other mods, this engine partitions the
 * 32-bit vertical axis into contiguous 4,096 m zones:</p>
 * <ul>
 *   <li>Zone {@code 0}: {@code [-2048 .. +2047]} (surface Overworld / TFC, zero offset)</li>
 *   <li>Zone {@code +1}: {@code [+2048 .. +6143]} (high alpine / clouds)</li>
 *   <li>Zone {@code +2}: {@code [+6144 .. +10239]} (Mount Everest {@code +8,849 m})</li>
 *   <li>Zone {@code -1}: {@code [-6144 .. -2049]} (deep crust / abyssal plains)</li>
 *   <li>Zone {@code -2}: {@code [-10240 .. -6145]} (oceanic trenches)</li>
 *   <li>Zone {@code -3}: {@code [-14336 .. -10241]} (Mariana Trench {@code -11,034 m}, Kola SG-3 {@code -12,262 m})</li>
 * </ul>
 *
 * <p>Every local Y coordinate inside any zone is strictly within {@code [-2048 .. +2047]} so
 * {@code BlockPos.asLong()} never wraps or collides, while {@link CubePos} and
 * {@link CubicWorldStorage} persist the true 32-bit planetary coordinates seamlessly.</p>
 */
public final class VerticalZoneManager {
    /** Exact vertical height of one 12-bit BlockPos.asLong() zone (2^12 = 4,096 blocks). */
    public static final int ZONE_HEIGHT = 4_096;
    /** Half-height of one zone: local Y always stays inside [-2048 .. +2047]. */
    public static final int HALF_ZONE = ZONE_HEIGHT / 2; // 2,048
    /** Safe margin inside [-2048 .. +2047] before triggering a Floating Origin zone shift. */
    public static final int SAFE_SHIFT_MARGIN = 128;

    /** Continuous deep-crust Floating-Origin step inside Overworld's [-1024..-64] rock column (50 sections). */
    public static final int DEEP_STEP_METERS = 800;
    /** Local Y threshold triggering a downward shift into deeper crust (64 m above -1024 bedrock). */
    public static final double DEEP_LOWER_TRIGGER_Y = -960.0;
    /** Local Y threshold triggering an upward return toward shallower crust (56 m below -64). */
    public static final double DEEP_UPPER_RETURN_Y = -120.0;
    /** Deepest automatic crust offset (-12,800 m -> reaches -13,760 m, past Kola SG-3 & Mariana Trench). */
    public static final int MIN_DEEP_OFFSET_Y = -12_800;

    private VerticalZoneManager() {
    }

    /** Compute the canonical vertical zone index for any 32-bit {@code trueY}. */
    public static int zoneForTrueY(int trueY) {
        return Math.floorDiv(trueY + HALF_ZONE, ZONE_HEIGHT);
    }

    /** World-space Y offset (metres) of a zone: {@code trueY = localY + zoneOffsetY}. */
    public static int zoneOffsetY(int zoneIndex) {
        return zoneIndex * ZONE_HEIGHT;
    }

    /** Convert a 32-bit {@code trueY} into 12-bit-safe local Y inside {@code zoneIndex}. */
    public static int toLocalY(int trueY, int zoneIndex) {
        return trueY - zoneOffsetY(zoneIndex);
    }

    /** Convert a 12-bit-safe local Y inside {@code zoneIndex} back into 32-bit {@code trueY}. */
    public static int toTrueY(int localY, int zoneIndex) {
        return localY + zoneOffsetY(zoneIndex);
    }

    /** Whether {@code localY} fits without wrap-around in vanilla 12-bit {@code BlockPos.asLong()}. */
    public static boolean isBlockPosLongSafe(int localY) {
        return localY >= -HALF_ZONE && localY < HALF_ZONE;
    }

    /**
     * Resolve full vertical zone coordinates (zone index, offset, 12-bit-safe local Y, and 32-bit
     * {@link CubePos}) for any planetary position.
     */
    public static ZoneAddress resolve(int worldX, int trueY, int worldZ) {
        int zone = zoneForTrueY(trueY);
        int offset = zoneOffsetY(zone);
        int localY = trueY - offset;
        CubePos cubePos = CubePos.fromBlock(worldX, trueY, worldZ);
        return new ZoneAddress(zone, offset, localY, trueY, cubePos);
    }

    /**
     * Check whether a player at {@code localY} inside {@code currentZone} has crossed the safe
     * Floating Origin margin and should shift into the adjacent vertical zone.
     */
    public static ZoneShift checkShift(int currentZone, double localY) {
        double upper = HALF_ZONE - SAFE_SHIFT_MARGIN;
        double lower = -HALF_ZONE + SAFE_SHIFT_MARGIN;
        if (localY > upper) {
            return new ZoneShift(true, currentZone + 1, localY - ZONE_HEIGHT);
        }
        if (localY < lower) {
            return new ZoneShift(true, currentZone - 1, localY + ZONE_HEIGHT);
        }
        return new ZoneShift(false, currentZone, localY);
    }

    /**
     * Evaluate continuous zero-jump Floating-Origin stepping inside Overworld's {@code [-1024..-64]}
     * deep crust column. Preserves exact {@code trueY = localY + offsetY} to the millimetre while
     * allowing seamless descent all the way to Mariana Trench ({@code -11,034 m}) and Kola
     * Superdeep Borehole ({@code -12,262 m}) and smooth ascent back to the surface.
     */
    public static DeepShift checkContinuousDeepStep(int currentOffsetY, double localY) {
        if (localY < DEEP_LOWER_TRIGGER_Y && currentOffsetY > MIN_DEEP_OFFSET_Y) {
            // Support multi-step rescue in a single tick when a player runs /tp @s ~ -9000 ~ so
            // localY lands immediately inside [-960 .. -160] above Minecraft's -1088 void kill plane!
            int steps = Math.max(1, (int) Math.ceil((DEEP_LOWER_TRIGGER_Y - localY) / DEEP_STEP_METERS));
            int newOffset = Math.max(MIN_DEEP_OFFSET_Y, currentOffsetY - steps * DEEP_STEP_METERS);
            int delta = currentOffsetY - newOffset;
            return new DeepShift(true, newOffset, localY + delta);
        }
        if (currentOffsetY < 0 && localY > DEEP_UPPER_RETURN_Y) {
            int newOffset = Math.min(0, currentOffsetY + DEEP_STEP_METERS);
            int delta = newOffset - currentOffsetY;
            return new DeepShift(true, newOffset, localY - delta);
        }
        return new DeepShift(false, currentOffsetY, localY);
    }

    public record ZoneAddress(int zoneIndex, int zoneOffsetY, int localY, int trueY, CubePos cubePos) {
    }

    public record ZoneShift(boolean shifted, int newZoneIndex, double newLocalY) {
    }

    public record DeepShift(boolean shifted, int newOffsetY, double newLocalY) {
    }
}
