package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.core.BurnAim;
import dev.leeeonidys.aeronauticsplus.space.core.MissionEvent;
import dev.leeeonidys.aeronauticsplus.space.core.MissionPlan;
import dev.leeeonidys.aeronauticsplus.space.core.MissionTarget;
import dev.leeeonidys.aeronauticsplus.space.world.MissionBurnPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * Stage 4C: mission screen bound to a real selected vessel via {@link MissionTarget}.
 * Preview recalculates on an immutable copy and never writes back. Confirm sends the
 * burn intent to the server; the server re-validates and applies it authoritatively.
 */
public class MissionScreen extends Screen {
    private static final int BUTTON_WIDTH = 120;
    private static final int BUTTON_HEIGHT = 20;
    private static final int SMALL_WIDTH = 50;
    private static final int ROW_HEIGHT = 14;

    private final MissionTarget target;
    private final MissionPlan plan;
    private BurnAim burnAim;
    private double burnDuration;
    private String previewResult;
    private String confirmResult;
    private String pendingBurnId;
    private boolean confirmSuccess;
    private Button confirmButton;

    public MissionScreen(MissionTarget target, MissionPlan plan) {
        super(Component.translatable("screen.aeronauticsplus.mission.title"));
        this.target = target == null ? MissionTarget.empty() : target;
        this.plan = plan;
        this.burnAim = BurnAim.PROGRADE;
        this.burnDuration = 5.0;
        this.previewResult = null;
        this.confirmResult = null;
        this.pendingBurnId = null;
        this.confirmSuccess = false;
    }

    @Override
    protected void init() {
        super.init();
        int cx = width / 2;

        Button aimLeft = Button.builder(
                Component.literal("< Aim"), button -> cycleAim(-1))
                .bounds(cx - 150, height - 78, SMALL_WIDTH, BUTTON_HEIGHT)
                .build();
        Button aimRight = Button.builder(
                Component.literal("Aim >"), button -> cycleAim(1))
                .bounds(cx + 100, height - 78, SMALL_WIDTH, BUTTON_HEIGHT)
                .build();
        addRenderableWidget(aimLeft);
        addRenderableWidget(aimRight);

        Button durDown = Button.builder(
                Component.literal("-t"), button -> adjustDuration(-1.0))
                .bounds(cx - 150, height - 52, SMALL_WIDTH, BUTTON_HEIGHT)
                .build();
        Button durUp = Button.builder(
                Component.literal("t+"), button -> adjustDuration(1.0))
                .bounds(cx + 100, height - 52, SMALL_WIDTH, BUTTON_HEIGHT)
                .build();
        addRenderableWidget(durDown);
        addRenderableWidget(durUp);

        Button preview = Button.builder(
                Component.translatable("screen.aeronauticsplus.mission.preview"), button -> runPreview())
                .bounds(cx - BUTTON_WIDTH / 2, height - 30, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build();
        preview.active = target.previewable();
        addRenderableWidget(preview);

        Button confirm = Button.builder(
                Component.translatable("screen.aeronauticsplus.mission.confirm"), button -> confirmBurn())
                .bounds(cx - BUTTON_WIDTH / 2, height - 3, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build();
        confirm.active = target.previewable() && previewResult != null && pendingBurnId == null;
        confirmButton = confirm;
        addRenderableWidget(confirm);
    }

    private void cycleAim(int direction) {
        BurnAim[] values = BurnAim.values();
        int index = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == burnAim) {
                index = i;
                break;
            }
        }
        int next = (index + direction + values.length) % values.length;
        burnAim = values[next];
        previewResult = null; // preview is stale when aim changes
        confirmResult = null;
        pendingBurnId = null; // user changed aim — cancel pending confirmation
        if (confirmButton != null) {
            confirmButton.active = target.previewable() && previewResult != null && pendingBurnId == null;
        }
    }

    private void adjustDuration(double delta) {
        burnDuration = Math.max(0.5, Math.min(300.0, burnDuration + delta));
        previewResult = null; // preview is stale when duration changes
        confirmResult = null;
        pendingBurnId = null; // user changed duration — cancel pending confirmation
        if (confirmButton != null) {
            confirmButton.active = target.previewable() && previewResult != null && pendingBurnId == null;
        }
    }

    private void runPreview() {
        if (!target.previewable()) {
            return;
        }
        // Preview uses the same aim and duration that will be sent to the server on confirm,
        // so the previewed state matches the commanded burn exactly.
        MissionPlan plan = new MissionPlan("preview", java.util.List.of(
                MissionEvent.burn("preview", burnDuration, burnAim)));
        var preview = target.preview(plan);
        previewResult = String.format(Locale.ROOT,
                "speed=%.1f m/s  dV=%.1f m/s  mass=%.1f kg",
                preview.orbit().velocityMetersPerSecond().magnitude(),
                preview.remainingDeltaV(),
                preview.totalMassKg());
        confirmResult = null;
    }

    private void confirmBurn() {
        if (!target.previewable() || previewResult == null || pendingBurnId != null) {
            return;
        }
        String trackId = target.trackId();
        long revision = target.revision();
        String burnId = "confirm-" + System.currentTimeMillis();
        PacketDistributor.sendToServer(new MissionBurnPayload(
                trackId, revision, burnId, burnDuration, burnAim.name()));
        pendingBurnId = burnId;
        confirmSuccess = false;
        confirmResult = Component.translatable("screen.aeronauticsplus.mission.confirm_sending").getString();
        if (confirmButton != null) {
            confirmButton.active = false;
        }
    }

    /** Доставляется из {@link MissionBurnResultPayload} сервера.
     *  Коррелирует по trackId + burnId; игнорирует опоздавшие или устаревшие ответы. */
    public void onBurnResult(String trackId, String burnId, boolean success, String message) {
        if (pendingBurnId == null || !pendingBurnId.equals(burnId)) {
            return; // опоздавший или устаревший ответ для другой/завершённой команды
        }
        if (!target.trackId().equals(trackId)) {
            return; // ответ для другого трека
        }
        pendingBurnId = null;
        confirmSuccess = success;
        if (success) {
            confirmResult = Component.translatable(
                    "screen.aeronauticsplus.mission.confirm_success", message).getString();
        } else {
            confirmResult = Component.translatable(
                    "screen.aeronauticsplus.mission.confirm_failure", message).getString();
        }
        if (confirmButton != null) {
            confirmButton.active = target.previewable() && previewResult != null && pendingBurnId == null;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 15, 0xFFEAECEE);
        int y = 40;
        graphics.drawString(font, Component.literal("Plan: " + plan.id()), 20, y, 0xFFFFFFFF, false);
        y += ROW_HEIGHT;
        for (MissionEvent event : plan.events()) {
            if (y > height - 110) {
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

        // Burn configuration row
        int cx = width / 2;
        graphics.drawString(font,
                Component.literal("Aim: " + burnAim), cx - 140, y, 0xFFBDEBFA, false);
        graphics.drawString(font,
                Component.literal("Duration: " + String.format(Locale.ROOT, "%.1f", burnDuration) + " s"), cx + 90, y, 0xFFBDEBFA, false);
        y += ROW_HEIGHT + 4;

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

        if (previewResult != null) {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.mission.preview_label"),
                    20, y, 0xFFFFC857, false);
            y += ROW_HEIGHT;
            graphics.drawString(font, Component.literal(previewResult), 20, y, 0xFF5DADE2, false);
            y += ROW_HEIGHT + 6;
        } else if (target.previewable()) {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.mission.run_hint"),
                    20, y, 0xFFDDEEFF, false);
            y += ROW_HEIGHT;
        }

        if (confirmResult != null) {
            graphics.drawString(font,
                    Component.translatable("screen.aeronauticsplus.mission.confirm_label"),
                    20, y, 0xFFFFC857, false);
            y += ROW_HEIGHT;
            graphics.drawString(font, Component.literal(confirmResult), 20, y,
                    confirmSuccess ? 0xFF5DADE2 : 0xFFFF5555, false);
        }

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
