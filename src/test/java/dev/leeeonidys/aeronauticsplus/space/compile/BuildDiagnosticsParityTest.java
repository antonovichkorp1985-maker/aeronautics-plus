package dev.leeeonidys.aeronauticsplus.space.compile;

import dev.leeeonidys.aeronauticsplus.space.core.PropellantState;
import dev.leeeonidys.aeronauticsplus.space.core.VesselCompilation;
import dev.leeeonidys.aeronauticsplus.space.core.VesselDiagnostic;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 4A.1: the diagnostics screen must show the same error the chat printed before.
 * Chat printed {@link VesselCompilation#diagnosticText()}; the screen renders
 * {@link VesselCompilation#diagnostics()} rows as "SEVERITY CODE: MESSAGE".
 */
class BuildDiagnosticsParityTest {

    @Test
    void bentConfigurationGivesSameErrorAsChat() {
        VesselPartSpec tankA = VesselPartSpec.tank(
                "tank-a", 80.0, 1_000.0, new PropellantState("rp1", "lox", 200.0, 460.0));
        VesselPartSpec tankB = VesselPartSpec.tank(
                "tank-b", 80.0, 1_000.0, new PropellantState("rp1", "lox", 200.0, 460.0));
        VesselBlockGrid bent = VesselBlockGrid.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), tankA, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 0, 0), tankB, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 1, 0), VesselPartCatalog.TANK, BlockFace.UP));
        VesselCompilation compilation = VesselBlockCompiler.analyze(bent);

        assertFalse(compilation.isLaunchable(), "bent configuration must not launch");
        assertTrue(compilation.diagnostics().stream().anyMatch(d -> d.code().equals("OVERLAP")),
                "bent configuration must report OVERLAP");

        String chatText = compilation.diagnosticText();
        for (VesselDiagnostic d : compilation.diagnostics()) {
            String row = d.severity() + " " + d.code() + ": " + d.message();
            assertTrue(chatText.contains(row),
                    "screen row must match the chat line: " + row + " not in " + chatText);
        }
    }
}
