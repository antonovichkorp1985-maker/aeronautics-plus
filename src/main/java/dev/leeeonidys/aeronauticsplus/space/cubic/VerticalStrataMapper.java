package dev.leeeonidys.aeronauticsplus.space.cubic;

/**
 * Maps unlimited 32-bit true planetary altitude {@code trueY} (from {@code -11 034 m} Mariana
 * Trench through {@code +8 849 m} Mount Everest to {@code +100 000+ m} Kármán line) into
 * Sodium/Create/BlockPos-safe local vertical strata inside {@code [-1024 .. +1023]}.
 *
 * <p>Because vanilla {@code BlockPos.asLong()} only has 12 signed bits for Y ({@code -2048..+2047}),
 * keeping every live block coordinate inside {@code [-1024..+1023]} guarantees zero bit-packing
 * overflow in Minecraft, Sodium 0.8, Iris 1.8, Create, and Create Aeronautics, while hysteresis
 * prevents rapid stratum oscillation when flying near a stratum boundary.</p>
 */
public final class VerticalStrataMapper {
    /** Height of one vertical stratum in blocks (exact power of two = 64 cubic sections). */
    public static final int STRATUM_HEIGHT = 1_024;
    /** Half-height of one stratum (local Y stays centred around 0 in [-512 .. +511]). */
    public static final int HALF_STRATUM = STRATUM_HEIGHT / 2; // 512
    /** Hysteresis margin (blocks) before switching stratum so hovering near a boundary never flickers. */
    public static final int SWITCH_HYSTERESIS = 64;

    private VerticalStrataMapper() {
    }

    /** Compute the canonical stratum index for an arbitrary 32-bit {@code trueY}. */
    public static int stratumForTrueY(int trueY) {
        return Math.floorDiv(trueY + HALF_STRATUM, STRATUM_HEIGHT);
    }

    /** World-space Y offset (metres) of a given stratum: {@code trueY = localY + stratumOffsetY}. */
    public static int stratumOffsetY(int stratumIndex) {
        return stratumIndex * STRATUM_HEIGHT;
    }

    /** Convert a 32-bit {@code trueY} into local Y relative to {@code activeStratum}. */
    public static int toLocalY(int trueY, int activeStratum) {
        return trueY - stratumOffsetY(activeStratum);
    }

    /** Convert a local Y inside {@code activeStratum} back into true 32-bit planetary altitude. */
    public static int toTrueY(int localY, int activeStratum) {
        return localY + stratumOffsetY(activeStratum);
    }

    /**
     * Evaluate whether a player at {@code localY} inside {@code currentStratum} should transition
     * to an adjacent stratum (with {@link #SWITCH_HYSTERESIS} to prevent boundary oscillation).
     */
    public static StratumTransition checkTransition(int currentStratum, double localY) {
        int upperThreshold = HALF_STRATUM + SWITCH_HYSTERESIS; // +1152
        int lowerThreshold = -HALF_STRATUM - SWITCH_HYSTERESIS; // -1152
        if (localY > upperThreshold) {
            int newStratum = currentStratum + 1;
            return new StratumTransition(true, newStratum, localY - STRATUM_HEIGHT);
        }
        if (localY < lowerThreshold) {
            int newStratum = currentStratum - 1;
            return new StratumTransition(true, newStratum, localY + STRATUM_HEIGHT);
        }
        return new StratumTransition(false, currentStratum, localY);
    }

    /** Convert local block coordinates inside {@code activeStratum} to their true 32-bit {@link CubePos}. */
    public static CubePos toTrueCubePos(int wx, int localY, int wz, int activeStratum) {
        return CubePos.fromBlock(wx, toTrueY(localY, activeStratum), wz);
    }

    public record StratumTransition(boolean switched, int newStratum, double newLocalY) {
    }
}
