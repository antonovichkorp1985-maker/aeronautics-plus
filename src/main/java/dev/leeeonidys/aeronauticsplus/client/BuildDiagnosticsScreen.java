package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockCompiler;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockGrid;
import dev.leeeonidys.aeronauticsplus.space.core.VesselCompilation;
import dev.leeeonidys.aeronauticsplus.space.core.VesselDiagnostic;
import dev.leeeonidys.aeronauticsplus.space.world.WorldVesselScanner;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.Level;
import java.util.List;

public class BuildDiagnosticsScreen extends Screen {
    private static final int BUTTON_WIDTH = 120;
    private static final int BUTTON_HEIGHT = 20;
    private static final int ROW_HEIGHT = 14;

    private final BlockPos pos;
    private final Level level;
    private List<VesselDiagnostic> diagnostics = List.of();
    private int scroll;

    public BuildDiagnosticsScreen(BlockPos pos, Level level) {
        super(Component.translatable("screen.aeronauticsplus.build_diagnostics.title"));
        this.pos = pos;
        this.level = level;
        refresh();
    }

    private void refresh() {
        VesselBlockGrid grid = WorldVesselScanner.scan(level, pos);
        VesselCompilation compilation = VesselBlockCompiler.analyze(grid);
        this.diagnostics = compilation.diagnostics();
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                Component.translatable("screen.aeronauticsplus.build_diagnostics.rebuild"), button -> refresh())
                .bounds(width / 2 - BUTTON_WIDTH / 2, height - 30, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 15, 0xFFEAECEE);
        int y = 40;
        for (VesselDiagnostic d : diagnostics) {
            if (y > height - 50) break;
            MutableComponent line = Component.literal(d.severity() + " ")
                    .append(Component.literal(d.code() + ": "))
                    .append(Component.literal(d.message()));
            graphics.drawString(font, line, 20, y, severityColor(d.severity()), false);
            y += ROW_HEIGHT;
        }
        if (diagnostics.isEmpty()) {
            graphics.drawCenteredString(font,
                    Component.translatable("screen.aeronauticsplus.build_diagnostics.clean"),
                    width / 2, 40, 0xFF58C4DD);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static int severityColor(VesselDiagnostic.Severity severity) {
        return switch (severity) {
            case ERROR -> 0xFFFF5555;
            case WARNING -> 0xFFFFC107;
            default -> 0xFF5DADE2;
        };
    }
}
