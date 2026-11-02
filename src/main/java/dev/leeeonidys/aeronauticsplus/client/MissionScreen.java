package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.core.MissionEvent;
import dev.leeeonidys.aeronauticsplus.space.core.MissionPlan;
import dev.leeeonidys.aeronauticsplus.space.core.MissionTarget;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Stage 4B: mission screen bound to a real selected vessel via {@link MissionTarget}.
 * Run is a preview only — it never writes back to the live entity, orbit map or world.
 */
public class MissionScreen extends Screen {
    private static final int BUTTON_WIDTH = 120;
    private static final int BUTTON_HEIGHT = 20;
    private static final int ROW_HEIGHT = 14;

    private final MissionTarget target;
    private final MissionPlan plan;
    private String result;

    public MissionScreen(MissionTarget target, MissionPlan plan) {
        super(Component.translatable("screen.aeronauticsplus.mission.title"));
        this.target = target == null ? MissionTarget.empty() : target;
        this.plan = plan;
        this.result = null;
    }

    @Override
    protected void init() {
        super.init();
        Button run = Button.builder(
                Component.translatable("screen.aeronauticsplus.mission.run"), button -> runPreview())
                .bounds(width / 2 - BUTTON_WIDTH / 2, height - 30, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build();
        run.active = target.previewable();
        addRenderableWidget(run);
    }

    private void runPreview() {
        if (!target.previewable()) {
            return;
        }
        var preview = target.preview(plan);
        result = String.format(Locale.ROOT, "speed=%.1f m/s  dV=%.1f m/s  mass=%.1f kg  stages=%d",
                preview.orbit().velocityMetersPerSecond().magnitude(),
                preview.remainingDeltaV(),
                preview.totalMassKg(),
                preview.stages().size());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 15, 0xFFEAECEE);
        int y = 40;
        graphics.drawString(font, Component.literal("Plan: " + plan.id()), 20, y, 0xFFFFFFFF, false);
        y += ROW_HEIGHT;
        for (MissionEvent event : plan.events()) {
            if (y > height - 70) {
                break;
            }
            String line = event.kind() + " " + event.id();
            if (event.kind() == MissionEvent.Kind.BURN) {
                line += " t=" + event.durationSeconds() + "s aim=" + event.aim();
            } else if (event.kind() == MissionEvent.Kind.COAST) {
                line += " t=" + event.durationSeconds() + "s";
            }
            graphics.drawString(font, Component.literal("  " + line), 20, y, 0xFFDDEEFF, false);
            y += ROW_HEIGHT;
        }
        y += 6;
        if (target.blocked()) {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.mission.not_launchable",
                            target.compilation().diagnosticText()),
                    20, y, 0xFFFF5555, false);
        } else if (target.previewable()) {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.mission.vessel",
                            target.vesselId(),
                            String.valueOf(target.initial().stages().size()),
                            String.format(Locale.ROOT, "%.1f", target.initial().totalMassKg())),
                    20, y, 0xFF58C4DD, false);
        } else {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.mission.no_vessel"),
                    20, y, 0xFFFFC857, false);
        }
        y += ROW_HEIGHT;
        y += 6;
        if (result != null) {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.orbit_map.plan_only"),
                    20, y, 0xFFFFC857, false);
            y += ROW_HEIGHT;
            graphics.drawString(font, Component.literal(result), 20, y, 0xFF5DADE2, false);
        } else if (target.previewable()) {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.mission.run_hint"),
                    20, y, 0xFFDDEEFF, false);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
