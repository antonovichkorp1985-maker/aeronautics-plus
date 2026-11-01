package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.compile.BlockFace;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockGrid;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselBlockOccupant;
import dev.leeeonidys.aeronauticsplus.space.compile.GridPos;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartCatalog;
import dev.leeeonidys.aeronauticsplus.space.compile.VesselPartSpec;
import dev.leeeonidys.aeronauticsplus.space.core.VesselComponent.ComponentKind;
import java.util.Optional;

/** Active or passive docking port with axis from block direction and 1x1m diameter. */
public final class DockingPort {
    private DockingPort() {
    }

    public enum Status { ACTIVE, PASSIVE, DOCKED, UNDOCKED }

    public record Spec(
            String id,
            double massKg,
            BlockFace axis,
            BlockFace facing,
            Status status,
            Optional<String> captureState,
            double captureForceN,
            double captureTorqueNm) {

        public static Spec active(BlockFace axis, BlockFace facing) {
            return new Spec(
                    "docking_port_active", 8.0, axis, facing, Status.ACTIVE,
                    Optional.empty(), 0.0, 0.0);
        }

        public static Spec passive(BlockFace axis, BlockFace facing) {
            return new Spec(
                    "docking_port_passive", 5.0, axis, facing, Status.PASSIVE,
                    Optional.empty(), 0.0, 0.0);
        }

        public Spec withStatus(Status s) {
            return new Spec(id, massKg, axis, facing, s, captureState, captureForceN, captureTorqueNm);
        }
    }

    public record CaptureResult(
            boolean captured,
            Status newStatus,
            double relativeVelocityMs,
            double impulseNm,
            String rejectionReason) {

        public static CaptureResult success(double relativeVelocityMs, double impulseNm) {
            return new CaptureResult(true, Status.DOCKED, relativeVelocityMs, impulseNm, null);
        }

        public static CaptureResult rejected(String reason) {
            return new CaptureResult(false, Status.UNDOCKED, 0.0, 0.0, reason);
        }
    }

    /** Convert flight direction to a blocking axis: the axis with the largest component. */
    public static BlockFace axisFromDirection(double dirX, double dirY, double dirZ) {
        double absX = Math.abs(dirX);
        double absY = Math.abs(dirY);
        double absZ = Math.abs(dirZ);
        if (absX >= absY && absX >= absZ) return dirX > 0 ? BlockFace.EAST : BlockFace.WEST;
        if (absY >= absX && absY >= absZ) return dirY > 0 ? BlockFace.UP : BlockFace.DOWN;
        return dirZ > 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    /** Angular error between two facing directions. 0 = aligned, PI = opposite, PI/2 = perpendicular. */
    public static double angularError(BlockFace aFacing, BlockFace bFacing) {
        if (aFacing == bFacing) return 0.0;
        if (aFacing == bFacing.opposite()) return Math.PI;
        if (aFacing.horizontal() != bFacing.horizontal()) return Math.PI / 2.0;
        return Math.PI / 4.0;
    }

    /** Linear error between two port positions in metres. */
    public static double linearError(GridPos aPos, BlockFace aFace, GridPos bPos, BlockFace bFace) {
        BlockFace aOpp = aFace.opposite();
        if (bFace == aOpp) {
            double dx = bPos.x() - aPos.x();
            double dy = bPos.y() - aPos.y();
            double dz = bPos.z() - aPos.z();
            return Math.sqrt(dx*dx + dy*dy + dz*dz);
        }
        return 10.0;
    }
}