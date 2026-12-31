package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.core.CrewStageSlice;
import dev.leeeonidys.aeronauticsplus.space.cubic.DeepStrataGeochemistry;
import dev.leeeonidys.aeronauticsplus.space.cubic.VerticalZoneManager;
import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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

    /** GUI layer render: draws HUD lines top-left during flight (hidden on F1). */
    public static void render(GuiGraphics graphics, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null) {
            return;
        }
        String dimPath = mc.level.dimension().location().getPath();
        String bodyId = switch (dimPath) {
            case "moon" -> "moon";
            case "mars" -> "mars";
            default -> "earth";
        };
        double trueY = mc.player.getY() + LodHorizonRenderer.getActiveStratumOffsetY();
        double relSea = trueY - mc.level.getSeaLevel();
        double trueAltAboveSea = Math.max(0.0, relSea);
        int zone = VerticalZoneManager.zoneForTrueY((int) Math.floor(trueY));
        List<String> lines = new ArrayList<>(hudLines(bodyId, trueAltAboveSea));
        if (relSea >= 0.0) {
            lines.add(zone == 0
                    ? String.format(Locale.ROOT, "Alt: %.0f m", trueAltAboveSea)
                    : String.format(Locale.ROOT, "Alt: %.0f m (Z%+d)", trueAltAboveSea, zone));
        } else {
            double depthM = -relSea;
            lines.add(zone == 0
                    ? String.format(Locale.ROOT, "Depth: %.0f m", depthM)
                    : String.format(Locale.ROOT, "Depth: %.0f m (Z%+d)", depthM, zone));
            if (mc.player.isUnderWater()) {
                double hydroMPa = ChemModIntegration.hydrostaticPressureMPa(depthM, 1_030.0, 9.80665);
                lines.add(String.format(Locale.ROOT, "Hydro P: %.2f MPa", hydroMPa));
            } else if (depthM >= 16.0) {
                var interior = ChemModIntegration.samplePlanetaryInterior(depthM);
                lines.add(String.format(Locale.ROOT, "Crust: %.0f C | %.1f MPa",
                        interior.temperatureCelsius(), interior.pressureMPa()));
                if (depthM >= 1_000.0) {
                    var facies = DeepStrataGeochemistry.faciesAt(depthM, interior.temperatureCelsius());
                    lines.add("Facies: " + facies.shortLabel());
                }
            }
        }
        int y = 10;
        for (String line : lines) {
            graphics.drawString(mc.font, line, 10, y, 0xFFFFFFFF, false);
            y += 14;
        }
    }
}
