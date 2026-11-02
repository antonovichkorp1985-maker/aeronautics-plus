package dev.leeeonidys.aeronauticsplus.space.compile;

import dev.leeeonidys.aeronauticsplus.space.core.VesselCompilation;
import dev.leeeonidys.aeronauticsplus.space.core.VesselDiagnostic;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression test for the zero-thrust stripping crash:
 * an engine in a stage without a complete turbopump + combustion chamber +
 * nozzle bundle had its thrust stripped to 0.0 via
 * {@code engine.withThrustNewtons(0.0)}, but {@link EngineState} required
 * thrust > 0 and threw {@code IllegalArgumentException} instead of letting
 * compilation emit diagnostics.
 *
 * <p>After the fix, thrust may be zero (finite, non-negative) and compilation
 * must produce {@code NO_TANK} / {@code ZERO_NET_THRUST} diagnostics instead
 * of crashing.
 */
class EngineZeroThrustRegressionTest {

    @Test
    void engineWithoutTankDoesNotCrashAndReportsDiagnostics() {
        VesselBlockGrid grid = VesselBlockGrid.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), VesselPartCatalog.ENGINE, BlockFace.DOWN));

        // Must not throw IllegalArgumentException("Thrust must be finite and positive")
        VesselCompilation compilation = VesselBlockCompiler.analyze(grid);

        assertFalse(compilation.isLaunchable(), "engine without tank must not be launchable");
        assertTrue(compilation.diagnostics().stream()
                        .anyMatch(d -> d.code().equals("ZERO_NET_THRUST")),
                "stripped engine must report ZERO_NET_THRUST instead of crashing: "
                        + compilation.diagnosticText());
    }

    @Test
    void cancelledThrustWithStrippedEnginesReportsZeroNetThrust() {
        // Two opposing engines + a tank: both engines stripped (no bundle),
        // net thrust is zero → ZERO_NET_THRUST, no crash.
        VesselBlockGrid grid = VesselBlockGrid.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), VesselPartCatalog.ENGINE, BlockFace.DOWN),
                new VesselBlockOccupant(new GridPos(0, 1, 0), VesselPartCatalog.TANK, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 2, 0), VesselPartCatalog.ENGINE, BlockFace.UP));

        VesselCompilation compilation = VesselBlockCompiler.analyze(grid);

        assertFalse(compilation.isLaunchable(), "cancelled-thrust stack must not be launchable");
        assertTrue(compilation.diagnostics().stream()
                        .anyMatch(d -> d.code().equals("ZERO_NET_THRUST")),
                "cancelled thrust must report ZERO_NET_THRUST: " + compilation.diagnosticText());
    }

}
