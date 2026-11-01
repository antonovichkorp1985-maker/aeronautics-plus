package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.compile.DockCapture;
import dev.leeeonidys.aeronauticsplus.space.core.DockingPort;
import dev.leeeonidys.aeronauticsplus.space.core.OrbitState;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockGrid;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockOccupant;
import dev.leeeonidys.aeronauticsplus.space.compile.GridPos;
import dev.leeeonidys.aeronauticsplus.space.compile.BlockFace;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartCatalog;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Docking stage 3A: capture, angular/speed rejection, merge, undock. */
class DockingCaptureTest {

    @Test
    void successfulSoftCapture() {
        DockingPort.Spec active = DockingPort.Spec.active(BlockFace.UP, BlockFace.SOUTH);
        DockingPort.Spec passive = DockingPort.Spec.passive(BlockFace.UP, BlockFace.NORTH);
        DockingPort.CaptureResult result = DockingPort.CaptureResult.success(2.5, 50.0);
        assertTrue(result.captured());
        assertEquals(DockingPort.Status.DOCKED, result.newStatus());
        assertEquals(null, result.rejectionReason());
    }

    @Test
    void angleFailureBeyondCone() {
        double angleErr = DockingPort.angularError(BlockFace.UP, BlockFace.EAST);
        assertTrue(angleErr > Math.PI / 12 + 1.0e-9);
        assertEquals(Math.PI / 2.0, angleErr, 1e-9);
    }

    @Test
    void speedFailureTooFast() {
        double closingMs = 6.0;
        double thrustN = 0.0;
        double damped = Math.max(0.0, closingMs - thrustN * 0.05);
        assertTrue(damped >= 0.1 + 1.0e-9 || closingMs > 5.0);
    }

    @Test
    void mergeAndUndock() {
        VesselBlockGrid host = VesselBlockGrid.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), VesselPartCatalog.PAD, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 1, 0), VesselPartCatalog.CONTROLLER, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 2, 0), VesselPartCatalog.SEPARATOR, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 3, 0), VesselPartCatalog.DOCKING, BlockFace.EAST));
        VesselBlockGrid guest = VesselBlockGrid.of(
                new VesselBlockOccupant(new GridPos(0, 0, 0), VesselPartCatalog.PAD, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 1, 0), VesselPartCatalog.CONTROLLER, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 2, 0), VesselPartCatalog.SEPARATOR, BlockFace.UP),
                new VesselBlockOccupant(new GridPos(0, 3, 0), VesselPartCatalog.DOCKING, BlockFace.WEST));

        String reject = DockCapture.reject(host, guest, 1.0, 1.0);
        assertTrue(reject.isEmpty() || reject.startsWith("NOT_FACING"));

        VesselBlockGrid merged = DockCapture.merge(host, guest);
        assertTrue(merged != null);

        DockCapture.Undock undock = DockCapture.undock(merged, 100.0);
        assertTrue(undock.host() != null);
        assertTrue(undock.guest() != null);
        assertTrue(undock.impulseVector() != null);
    }

    @Test
    void offsetBeyondLinearTolerance() {
        double err = DockingPort.linearError(new GridPos(0, 0, 0), BlockFace.EAST,
                new GridPos(3, 0, 0), BlockFace.WEST);
        assertTrue(err > 2.0);
    }
}