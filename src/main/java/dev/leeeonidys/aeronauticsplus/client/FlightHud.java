package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.core.CrewStageSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import java.util.ArrayList;
import java.util.List;

/**
 * Stage 4A.3: flight HUD. Crew status and O2 reserve drawn from
 * {@link CrewStageSlice} only — no new sources of truth. Provides both static
 * text lines (for parity testing) and a static {@link #render(GuiGraphics, float)}
 * used as a GUI layer registered above all during flight.
 */
public final class FlightHud {
    private FlightHud() {
    }

    /** Crew status line: ALIVE / UNCONSCIOUS / DEAD. */
    public static String crewLine() {
        if (CrewStageSlice.isAlive()) {
            return "Crew: ALIVE";
        }
        if (CrewStageSlice.isUnconscious()) {
            return "Crew: UNCONSCIOUS";
        }
        return "Crew: DEAD";
    }

    /** Crew death count line. */
    public static String deathsLine() {
        return "Deaths: " + CrewStageSlice.deathCount();
    }

    /** O2 partial pressure line in kPa at {@code altitudeMeters} on {@code bodyId}. */
    public static String o2Line(String bodyId, double altitudeMeters) {
        double kPa = CrewStageSlice.o2PartialPressurePascals(bodyId, altitudeMeters) / 1000.0;
        return String.format("O2 pp: %.1f kPa", kPa);
    }

    /** O2 consumption per person per hour line. */
    public static String o2ConsumptionLine() {
        return String.format("O2 cons: %.3f kg/person/h", CrewStageSlice.O2_CONSUMPTION_KG_PER_PERSON_HOUR);
    }

    /** All HUD lines in display order. */
    public static List<String> hudLines(String bodyId, double altitudeMeters) {
        List<String> lines = new ArrayList<>();
        lines.add(crewLine());
        lines.add(deathsLine());
        lines.add(o2Line(bodyId, altitudeMeters));
        lines.add(o2ConsumptionLine());
        return lines;
    }

    /** GUI layer render: draws HUD lines top-left during flight. */
    public static void render(GuiGraphics graphics, float partialTick) {
        List<String> lines = hudLines("earth", 0.0);
        int y = 10;
        for (String line : lines) {
            graphics.drawString(Minecraft.getInstance().font, line, 10, y, 0xFFFFFFFF, false);
            y += 14;
        }
    }
}
