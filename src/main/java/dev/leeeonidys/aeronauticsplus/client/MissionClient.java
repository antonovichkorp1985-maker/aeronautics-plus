package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.core.BurnAim;
import dev.leeeonidys.aeronauticsplus.space.core.MissionEvent;
import dev.leeeonidys.aeronauticsplus.space.core.MissionPlan;
import dev.leeeonidys.aeronauticsplus.space.core.MissionTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Crew key {@code open_mission} (default J) opens/closes {@link MissionScreen}.
 * Remappable in Controls → Aeronautics Plus; no raw GLFW codes are read in tick.
 */
public final class MissionClient {
    private MissionClient() {
    }

    /** Open with no vessel selected: the screen shows the empty state and disables Run. */
    public static void open() {
        open(MissionTarget.empty(), defaultPlan());
    }

    /**
     * Open bound to a concrete selected vessel and its stable id. Run previews the plan
     * on an immutable copy — it never mutates the live entity, orbit map or world.
     */
    public static void open(MissionTarget target, MissionPlan plan) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof MissionScreen) {
            return;
        }
        minecraft.setScreen(new MissionScreen(target, plan));
    }

    private static MissionPlan defaultPlan() {
        return new MissionPlan("default", java.util.List.of(
                MissionEvent.burn("circularise", 6.0, BurnAim.PROGRADE),
                MissionEvent.coast("coast", 20.0),
                MissionEvent.burn("raise-apoapsis", 4.0, BurnAim.PROGRADE)));
    }

    /** Close the mission screen if open. */
    public static void close() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof MissionScreen) {
            minecraft.setScreen(null);
        }
    }

    public static boolean isOpen(Minecraft minecraft) {
        return minecraft.screen instanceof MissionScreen;
    }

    /** Called every client tick. Toggles the mission screen on {@link CrewKeys#OPEN_MISSION}. */
    public static void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        if (minecraft.screen != null && !(minecraft.screen instanceof MissionScreen)) {
            return;
        }
        if (!CrewKeys.OPEN_MISSION.consumeClick()) {
            return;
        }
        if (isOpen(minecraft)) {
            close();
            return;
        }
        open();
    }

    public static Component title() {
        return Component.translatable("screen.aeronauticsplus.mission.title");
    }
}
