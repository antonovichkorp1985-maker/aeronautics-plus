package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.lang.reflect.Field;

/**
 * Zero-dependency client integration for Xaero's Minimap / World Map waypoints in 1:1
 * Floating-Origin deep-crust zones.
 *
 * <p>When the player opens Xaero's "Add Waypoint" screen while inside a shifted deep-crust zone
 * ({@code activeStratumOffsetY != 0}), replaces the local {@code Y} prefill (e.g. {@code -200})
 * with the true planetary {@code trueY} (e.g. {@code -9000}). Teleporting to that waypoint later
 * triggers Aeronautics Plus's 1-tick Floating-Origin rescue and returns the player to the exact
 * saved planetary depth.</p>
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class XaeroDepthWaypointCompat {
    private static final String XAERO_ADD_WAYPOINT_CLASS = "xaero.common.gui.GuiAddWaypoint";
    private static volatile Field cachedYField;
    private static volatile boolean yFieldChecked = false;

    private XaeroDepthWaypointCompat() {
    }

    @SubscribeEvent
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        int offsetY = LodHorizonRenderer.getActiveStratumOffsetY();
        if (offsetY == 0) {
            return;
        }
        Screen screen = event.getScreen();
        if (screen == null || !XAERO_ADD_WAYPOINT_CLASS.equals(screen.getClass().getName())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        EditBox yBox = resolveYTextField(screen);
        if (yBox == null) {
            return;
        }
        String raw = yBox.getValue();
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            int shownY = Integer.parseInt(raw.trim());
            int playerLocalY = mc.player.getBlockY();
            // Only shift when Xaero prefilled the player's current localY (never double-shift edited waypoints)
            if (Math.abs(shownY - playerLocalY) <= 3) {
                yBox.setValue(Integer.toString(shownY + offsetY));
            }
        } catch (NumberFormatException ignored) {
            // Non-numeric placeholder (e.g. "~"): leave untouched
        }
    }

    private static EditBox resolveYTextField(Screen screen) {
        if (!yFieldChecked) {
            yFieldChecked = true;
            try {
                Field f = screen.getClass().getDeclaredField("yTextField");
                f.setAccessible(true);
                cachedYField = f;
            } catch (Throwable ignored) {
                cachedYField = null;
            }
        }
        Field f = cachedYField;
        if (f == null) {
            return null;
        }
        try {
            Object val = f.get(screen);
            return (val instanceof EditBox eb) ? eb : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
