package dev.leeeonidys.aeronauticsplus.space.world.earth;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 1:1 scale Earth dimension ({@code aeronauticsplus:earth_1to1}) backed by
 * {@link Earth1to1ReliefModel} and the 16×16×16 {@code space.cubic} core.
 */
public final class Earth1to1World {
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(
            Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "earth_1to1"));
    public static final ResourceKey<DimensionType> TYPE = ResourceKey.create(
            Registries.DIMENSION_TYPE,
            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "earth_1to1"));

    private Earth1to1World() {
    }

    public static boolean isEarth1to1(Level level) {
        return level != null && level.dimension().equals(LEVEL);
    }

    public static ServerLevel get(MinecraftServer server) {
        return (server == null) ? null : server.getLevel(LEVEL);
    }
}
