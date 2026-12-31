package dev.leeeonidys.aeronauticsplus.space.world.earth;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Per-world toggle for 1:1 Planetary Scale & Cubic Chunks mode (designed to work on top of
 * TerraFirmaCraft or any Overworld world type without replacing TFC's biomes, flora, or geology).
 */
public final class PlanetaryScaleSettings extends SavedData {
    private static final String DATA_NAME = "aeronauticsplus_planetary_scale";
    private static volatile boolean pendingCreateWorldEnabled = true;
    private static volatile boolean activeServer1to1 = false;
    private static volatile long activeWorldSeed = 0L;

    private boolean enabled1to1;

    public PlanetaryScaleSettings(boolean enabled1to1) {
        this.enabled1to1 = enabled1to1;
    }

    public static boolean isActiveServer1to1() {
        return activeServer1to1;
    }

    public static long getActiveWorldSeed() {
        return activeWorldSeed;
    }

    public static void setActiveServerState(boolean enabled1to1, long worldSeed) {
        activeServer1to1 = enabled1to1;
        activeWorldSeed = worldSeed;
    }

    public static void clearActiveServerState() {
        activeServer1to1 = false;
        activeWorldSeed = 0L;
    }

    public static boolean isPendingCreateWorldEnabled() {
        return pendingCreateWorldEnabled;
    }

    public static void setPendingCreateWorldEnabled(boolean enabled) {
        pendingCreateWorldEnabled = enabled;
    }

    public static boolean togglePendingCreateWorld() {
        pendingCreateWorldEnabled = !pendingCreateWorldEnabled;
        return pendingCreateWorldEnabled;
    }

    public boolean isEnabled1to1() {
        return enabled1to1;
    }

    public void setEnabled1to1(boolean enabled) {
        if (this.enabled1to1 != enabled) {
            this.enabled1to1 = enabled;
            setDirty();
        }
    }

    public static PlanetaryScaleSettings get(ServerLevel level) {
        ServerLevel overworld = level.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
                new Factory<>(
                        () -> new PlanetaryScaleSettings(pendingCreateWorldEnabled),
                        PlanetaryScaleSettings::load),
                DATA_NAME);
    }

    public static boolean is1to1Enabled(ServerLevel level) {
        if (level == null || level.getServer() == null) {
            return false;
        }
        return get(level).isEnabled1to1();
    }

    public static PlanetaryScaleSettings load(CompoundTag tag, HolderLookup.Provider registries) {
        return new PlanetaryScaleSettings(tag.getBoolean("enabled_1to1"));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("enabled_1to1", enabled1to1);
        return tag;
    }
}
