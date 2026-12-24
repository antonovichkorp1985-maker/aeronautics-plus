package dev.leeeonidys.aeronauticsplus.space.lod;

import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * First-principles 3D velocity- and distance-adaptive LOD policy for high-speed flight and
 * 1:1 vertical worlds (Mariana Trench −11 km ↔ Everest +8.8 km ↔ stratosphere ↔ orbit).
 *
 * <p>Computes required voxel resolution strictly from angular screen-space resolution,
 * 3D Euclidean distance (applying identically to horizontal AND vertical separation), and
 * observer speed (motion-blur / dwell-time limit: at Mach 3 = 1020 m/s, 1 m blocks pass in
 * ~1 ms and are physically unresolvable, so detail automatically shifts to coarse LOD cubes
 * while preserving a continuous distant horizon).</p>
 */
public final class VelocityAdaptiveLodPolicy {
    /** Angular resolution criterion (radians per voxel, ~0.004 rad ≈ 0.23°). */
    private final double angularResolutionRadians;
    /** Minimum dwell time a voxel must stay in view to justify generating it (seconds). */
    private final double minVoxelDwellSeconds;
    /** Look-ahead corridor duration along velocity vector (seconds). */
    private final double lookAheadSeconds;
    /** Maximum LOD level allowed. */
    private final int maxLodLevel;

    public VelocityAdaptiveLodPolicy(
            double angularResolutionRadians,
            double minVoxelDwellSeconds,
            double lookAheadSeconds,
            int maxLodLevel) {
        if (!(angularResolutionRadians > 0.0) || !Double.isFinite(angularResolutionRadians)) {
            throw new IllegalArgumentException("angularResolutionRadians must be positive");
        }
        if (minVoxelDwellSeconds < 0.0 || !Double.isFinite(minVoxelDwellSeconds)) {
            throw new IllegalArgumentException("minVoxelDwellSeconds must be non-negative");
        }
        if (lookAheadSeconds < 0.0 || !Double.isFinite(lookAheadSeconds)) {
            throw new IllegalArgumentException("lookAheadSeconds must be non-negative");
        }
        if (maxLodLevel < 0 || maxLodLevel > CubicSectionKey.MAX_LOD_LEVEL) {
            throw new IllegalArgumentException("maxLodLevel out of range");
        }
        this.angularResolutionRadians = angularResolutionRadians;
        this.minVoxelDwellSeconds = minVoxelDwellSeconds;
        this.lookAheadSeconds = lookAheadSeconds;
        this.maxLodLevel = maxLodLevel;
    }

    /** Default engineering policy tuned for subsonic → Mach 3+ flight and 1:1 planetary relief. */
    public static VelocityAdaptiveLodPolicy defaultPolicy() {
        return new VelocityAdaptiveLodPolicy(0.004, 0.025, 4.0, 8);
    }

    /**
     * Compute the finest justified LOD level for a target point at 3D distance {@code distanceMeters}
     * while moving at speed {@code speedMetersPerSecond}.
     *
     * <p>Two physical lower bounds on voxel size:
     * <ul>
     *   <li>Angular bound: {@code voxelSize >= distance * angularResolutionRadians}</li>
     *   <li>Velocity dwell bound: {@code voxelSize >= speed * minVoxelDwellSeconds}</li>
     * </ul>
     * Applies identically in horizontal and vertical directions.</p>
     */
    public int selectLodLevel(double distanceMeters, double speedMetersPerSecond) {
        double d = Math.max(0.0, distanceMeters);
        double v = Math.max(0.0, speedMetersPerSecond);
        double minVoxelByAngle = d * angularResolutionRadians;
        double minVoxelBySpeed = v * minVoxelDwellSeconds;
        double requiredVoxel = Math.max(1.0, Math.max(minVoxelByAngle, minVoxelBySpeed));
        int level = (int) Math.ceil(Math.log(requiredVoxel) / Math.log(2.0));
        return Math.max(0, Math.min(maxLodLevel, level));
    }

    /**
     * Minimum LOD level anywhere around an observer moving at {@code speedMetersPerSecond}.
     * At Mach 3 (~1020 m/s) with 25 ms dwell time, {@code minLod >= 5} (32 m voxels),
     * avoiding wasted 1 m block generation while flying supersonically.
     */
    public int minimumLodForSpeed(double speedMetersPerSecond) {
        return selectLodLevel(0.0, speedMetersPerSecond);
    }

    /**
     * Streaming priority score (lower = higher priority). Biases toward cubes ahead of the
     * observer's velocity vector and closer to the predicted trajectory.
     */
    public double streamingPriority(CubicSectionKey key, Vector3d viewerPos, Vector3d viewerVel) {
        Vector3d center = key.centerMeters();
        Vector3d toCube = center.subtract(viewerPos);
        double dist = toCube.magnitude();
        double speed = viewerVel.magnitude();
        double forwardBonus = 1.0;
        if (speed > 1.0 && dist > 1.0) {
            double cosAngle = toCube.dot(viewerVel) / (dist * speed);
            // Ahead (cos = +1) -> 0.5x cost; behind (cos = -1) -> 1.5x cost
            forwardBonus = 1.0 - 0.5 * cosAngle;
        }
        return dist * forwardBonus;
    }

    /**
     * Build a prioritized 3D cubic streaming set covering concentric LOD shells around
     * {@code viewerPos} plus a forward velocity corridor, strictly bounded in vertical Y
     * to {@code [minWorldY, maxWorldY]} (e.g., Mariana Trench −11,000 m to Everest +8,848 m).
     *
     * <p>Only 3D cubes intersecting the shell radius for each LOD level are emitted — never
     * full-height vertical columns.</p>
     */
    public List<CubicSectionKey> buildStreamingSet(
            Vector3d viewerPos,
            Vector3d viewerVel,
            int shellRadiusInCubes,
            double minWorldY,
            double maxWorldY) {
        if (shellRadiusInCubes < 1) {
            throw new IllegalArgumentException("shellRadiusInCubes must be >= 1");
        }
        double speed = viewerVel.magnitude();
        int minLod = minimumLodForSpeed(speed);
        Vector3d lookAheadPos = viewerPos.add(viewerVel.multiply(lookAheadSeconds));
        Set<CubicSectionKey> selected = new LinkedHashSet<>();

        for (int lod = minLod; lod <= maxLodLevel; lod++) {
            int cubeSize = CubicSectionKey.BASE_SECTION_METERS << lod;
            int minCy = (int) Math.floor(minWorldY / cubeSize);
            int maxCy = (int) Math.floor(maxWorldY / cubeSize);

            addShellAround(selected, viewerPos, lod, shellRadiusInCubes, minCy, maxCy);
            if (speed > 10.0) {
                addShellAround(selected, lookAheadPos, lod, Math.max(1, shellRadiusInCubes / 2), minCy, maxCy);
            }
        }

        List<CubicSectionKey> ordered = new ArrayList<>(selected);
        ordered.sort(Comparator.comparingDouble(k -> streamingPriority(k, viewerPos, viewerVel)));
        return List.copyOf(ordered);
    }

    /**
     * Build a forward-only predictive 3D cubic streaming set along the curved turn trajectory
     * predicted by {@code corridor}, culling cubes behind the aircraft that are physically
     * unreachable at the current speed.
     */
    public List<CubicSectionKey> buildPredictiveStreamingSet(
            Vector3d viewerPos,
            Vector3d viewerVel,
            Vector3d viewerAccel,
            PredictiveFlightCorridor corridor,
            int shellRadiusInCubes,
            double minWorldY,
            double maxWorldY) {
        if (corridor == null) {
            throw new IllegalArgumentException("corridor is required");
        }
        if (shellRadiusInCubes < 1) {
            throw new IllegalArgumentException("shellRadiusInCubes must be >= 1");
        }
        double speed = viewerVel.magnitude();
        int minLod = minimumLodForSpeed(speed);
        List<Vector3d> waypoints = corridor.sampleTrajectory(viewerPos, viewerVel, viewerAccel);
        Set<CubicSectionKey> selected = new LinkedHashSet<>();

        for (int lod = minLod; lod <= maxLodLevel; lod++) {
            int cubeSize = CubicSectionKey.BASE_SECTION_METERS << lod;
            int minCy = (int) Math.floor(minWorldY / cubeSize);
            int maxCy = (int) Math.floor(maxWorldY / cubeSize);

            for (int w = 0; w < waypoints.size(); w++) {
                int r = (w == 0) ? shellRadiusInCubes : Math.max(1, shellRadiusInCubes - 1);
                addShellAround(selected, waypoints.get(w), lod, r, minCy, maxCy);
            }
        }

        List<CubicSectionKey> filtered = new ArrayList<>();
        for (CubicSectionKey key : selected) {
            if (corridor.isInPredictiveCone(key, viewerPos, viewerVel, viewerAccel)) {
                filtered.add(key);
            }
        }
        filtered.sort(Comparator.comparingDouble(k -> streamingPriority(k, viewerPos, viewerVel)));
        return List.copyOf(filtered);
    }

    private static void addShellAround(
            Set<CubicSectionKey> out,
            Vector3d anchor,
            int lod,
            int radiusCubes,
            int minCy,
            int maxCy) {
        CubicSectionKey center = CubicSectionKey.fromWorldMeters(anchor.x(), anchor.y(), anchor.z(), lod);
        int r2 = radiusCubes * radiusCubes;
        for (int dx = -radiusCubes; dx <= radiusCubes; dx++) {
            for (int dy = -radiusCubes; dy <= radiusCubes; dy++) {
                int cy = center.cy() + dy;
                if (cy < minCy || cy > maxCy) {
                    continue;
                }
                for (int dz = -radiusCubes; dz <= radiusCubes; dz++) {
                    if (dx * dx + dy * dy + dz * dz <= r2) {
                        out.add(new CubicSectionKey(center.cx() + dx, cy, center.cz() + dz, lod));
                    }
                }
            }
        }
    }
}
