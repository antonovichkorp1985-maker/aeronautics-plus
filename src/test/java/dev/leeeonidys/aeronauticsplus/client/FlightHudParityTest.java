package dev.leeeonidys.aeronauticsplus.client;

import dev.leeeonidys.aeronauticsplus.space.core.CrewStageSlice;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 4A.3: Flight HUD parity test. Every HUD line must match what
 * {@link CrewStageSlice} (the model) returns — no independent data sources.
 */
class FlightHudParityTest {

    @Test
    void hudLinesMatchModelAlive() {
        CrewStageSlice.giveOxygen(); // ensure crew is alive (clears initial WARNING)
        List<String> lines = FlightHud.hudLines("earth", 0.0);

        // Crew line reflects model state
        String crewLine = lines.stream().filter(l -> l.startsWith("Crew: ")).findFirst().orElse("");
        assertEquals("Crew: ALIVE", crewLine, "crew must be ALIVE after giveOxygen: " + crewLine);

        // Deaths line reflects model state
        String deathsLine = lines.stream().filter(l -> l.startsWith("Deaths: ")).findFirst().orElse("");
        assertEquals("Deaths: " + CrewStageSlice.deathCount(), deathsLine,
                "deaths must match model: " + deathsLine);

        // O2 partial pressure line matches model
        double expectedKPa = CrewStageSlice.o2PartialPressurePascals("earth", 0.0) / 1000.0;
        String o2Line = lines.stream().filter(l -> l.contains("O2 pp: ")).findFirst().orElse("");
        assertTrue(o2Line.contains(String.format("%.1f", expectedKPa)),
                "O2 pp line must match model: " + o2Line + " vs " + expectedKPa);

        // O2 consumption line matches model
        String consLine = lines.stream().filter(l -> l.contains("O2 cons: ")).findFirst().orElse("");
        assertTrue(consLine.contains(String.format("%.3f", CrewStageSlice.O2_CONSUMPTION_KG_PER_PERSON_HOUR)),
                "O2 cons line must match model: " + consLine);
    }

    @Test
    void hudLinesMatchModelDead() {
        CrewStageSlice.killCrewMember();
        List<String> lines = FlightHud.hudLines("earth", 0.0);

        String crewLine = lines.stream().filter(l -> l.startsWith("Crew: ")).findFirst().orElse("");
        assertEquals("Crew: DEAD", crewLine, "crew must be DEAD after killCrewMember: " + crewLine);

        String deathsLine = lines.stream().filter(l -> l.startsWith("Deaths: ")).findFirst().orElse("");
        assertEquals("Deaths: " + CrewStageSlice.deathCount(), deathsLine,
                "deaths must match model after kill: " + deathsLine);
    }

    @Test
    void lineCountIsFour() {
        List<String> lines = FlightHud.hudLines("earth", 0.0);
        assertEquals(4, lines.size(), "HUD must produce exactly 4 lines: crew, deaths, O2 pp, O2 cons");
    }
}
