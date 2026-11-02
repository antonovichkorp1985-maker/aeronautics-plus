package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.core.MissionEvent;
import dev.leeeonidys.aeronauticsplus.space.core.MissionExecutor;
import dev.leeeonidys.aeronauticsplus.space.core.MissionPlan;
import dev.leeeonidys.aeronauticsplus.space.core.VesselCompilation;
import dev.leeeonidys.aeronauticsplus.space.core.VesselState;
import dev.leeeonidys.aeronauticsplus.space.compile.SpaceBodies;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockCompiler;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselCompileSlice;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Stage 4A.2: mission screen. Renders a {@link MissionPlan} as an ordered list of events,
 * shows the compiled reference vessel's diagnostics, and can execute the plan through
 * {@link MissionExecutor} to display the flown result. The reference vessel is the
 * deterministic two-stage stack from {@link VesselCompileSlice#twoStageStack()}.
 */
public class MissionScreen extends Screen {
    private static final int BUTTON_WIDTH = 120;
    private static final int BUTTON_HEIGHT = 20;
    private static final int ROW_HEIGHT = 14;

    private final MissionPlan plan;
    private final VesselCompilation compilation;
    private final VesselState initial;
    private String result;
    private boolean ran;

    public MissionScreen(MissionPlan plan) {
        super(Component.translatable("screen.aeronauticsplus.mission.title"));
        this.plan = plan;
        VesselCompilation compiled;
        try {
            compiled = VesselBlockCompiler.compile(VesselCompileSlice.twoStageStack()).analyze();
        } catch (RuntimeException e) {
            compiled = null;
        }
        this.compilation = compiled;
        VesselState initialState = null;
        if (compiled != null && compiled.isLaunchable()) {
            try {
                initialState = compiled.toVesselState("mission-screen", SpaceBodies.parkingOrbit());
            } catch (IllegalStateException ignored) {
                initialState = null;
            }
        }
        this.initial = initialState;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                Component.translatable("screen.aeronauticsplus.mission.run"), button -> run())
                .bounds(width / 2 - BUTTON_WIDTH / 2, height - 30, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build());
    }

    private void run() {
        if (initial == null) {
            return;
        }
        VesselState flown = MissionExecutor.execute(initial, plan);
        this.result = String.format(
                "stages=%d speed=%.1f m/s energy=%.1f MJ mass=%.1f kg",
                flown.stages().size(),
                flown.orbit().velocityMetersPerSecond().magnitude(),
                flown.orbit().specificOrbitalEnergy() / 1.0e6,
                flown.totalMassKg());
        this.ran = true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 15, 0xFFEAECEE);
        int y = 40;
        graphics.drawString(font, Component.literal("Plan: " + plan.id()), 20, y, 0xFFFFFFFF, false);
        y += ROW_HEIGHT;
        for (MissionEvent event : plan.events()) {
            if (y > height - 70) break;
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
        if (compilation == null) {
            graphics.drawString(font,
                    Component.literal("Reference stack not compilable without controller block"),
                    20, y, 0xFFFF5555, false);
        } else if (!compilation.isLaunchable()) {
            graphics.drawString(font, Component.literal("Not launchable: " + compilation.diagnosticText()),
                    20, y, 0xFFFF5555, false);
        } else {
            graphics.drawString(font,
                    Component.literal("Stages: " + compilation.stages().size() + " — launchable"),
                    20, y, 0xFF58C4DD, false);
        }
        y += ROW_HEIGHT;
        y += 6;
        if (ran) {
            graphics.drawString(font, Component.literal("Flown: " + result), 20, y, 0xFF5DADE2, false);
        } else {
            graphics.drawString(font, Component.literal("Press Run to execute the mission map"),
                    20, y, 0xFFDDEEFF, false);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
