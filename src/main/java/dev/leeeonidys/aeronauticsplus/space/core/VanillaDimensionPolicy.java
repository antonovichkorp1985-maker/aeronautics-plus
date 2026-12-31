package dev.leeeonidys.aeronauticsplus.space.core;

/**
 * Pure policy defining which fantasy vanilla dimensions are disabled in Aeronautics Plus
 * (The Nether and The End). Minecraft-free so unit tests can verify it directly.
 */
public final class VanillaDimensionPolicy {
    public static final String NETHER_ID = "minecraft:the_nether";
    public static final String END_ID = "minecraft:the_end";

    private VanillaDimensionPolicy() {
    }

    /** Returns {@code true} if {@code dimensionId} is a blocked fantasy dimension (Nether or End). */
    public static boolean isBlockedDimensionId(String dimensionId) {
        return NETHER_ID.equals(dimensionId) || END_ID.equals(dimensionId);
    }
}
