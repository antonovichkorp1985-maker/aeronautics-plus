package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import dev.leeeonidys.aeronauticsplus.space.world.earth.PlanetaryScaleSettings;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Adds a standalone "1:1 Scale: ON / OFF" toggle button to the Create World screen so players
 * can keep TerraFirmaCraft (or any other World Type) while enabling Aeronautics Plus 1:1
 * planetary scale and cubic chunks on top of it.
 */
@EventBusSubscriber(modid = AeronauticsPlus.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class CreateWorldScaleToggleClient {
    private CreateWorldScaleToggleClient() {
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof CreateWorldScreen screen)) {
            return;
        }
        int btnWidth = 170;
        int btnHeight = 20;
        int x = 10;
        int y = screen.height - 28;

        Button toggle = Button.builder(labelFor(PlanetaryScaleSettings.isPendingCreateWorldEnabled()), btn -> {
            boolean nowEnabled = PlanetaryScaleSettings.togglePendingCreateWorld();
            btn.setMessage(labelFor(nowEnabled));
        }).bounds(x, y, btnWidth, btnHeight).build();

        event.addListener(toggle);
    }

    private static Component labelFor(boolean enabled) {
        String key = enabled
                ? "gui.aeronauticsplus.scale_1to1.on"
                : "gui.aeronauticsplus.scale_1to1.off";
        return Component.translatable(key);
    }
}
