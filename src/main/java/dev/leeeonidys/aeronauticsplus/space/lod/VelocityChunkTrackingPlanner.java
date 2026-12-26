package dev.leeeonidys.aeronauticsplus.space.lod;

/**
 * First-principles high-altitude & high-speed live chunk tracking planner.
 *
 * <p>Separates mandatory Minecraft player/entity/server-tick chunks from vanilla far-terrain
 * view distance:
 * <ul>
 *   <li><b>At surface ({@code alt <= 300 m} and {@code speed <= 35 m/s}):</b> 100% untouched
 *       vanilla view distance and behaviour.</li>
 *   <li><b>Transition zone ({@code 300..450 m} or {@code 35..150 m/s}):</b> eliminates
 *       vanilla far-terrain view loading, shrinking {@code ChunkTrackingView} to a
 *       {@code radius = 2} chunks ({@code 5×5 = 25} chunks) transition window shifted forward
 *       by 1 chunk along velocity so the player's own chunk stays strictly inside.</li>
 *   <li><b>High altitude ({@code >= 450 m}) or supersonic/high speed ({@code >= 150 m/s}):</b>
 *       sets {@code skipVanillaChunkGeneration = true} and {@code viewDistanceChunks = 0}
 *       ({@code ChunkTrackingView.EMPTY}), completely halting vanilla chunk generation and
 *       chunk-packet streaming for the player while the voxel LOD system renders the terrain
 *       below.</li>
 * </ul></p>
 */
public final class VelocityChunkTrackingPlanner {
    /** Speed threshold (m/s) above which vanilla far-terrain replacement activates. */
    public static final double ACTIVATION_SPEED_M_PER_S = 35.0;
    /** Altitude above sea level (m) above which vanilla far-terrain replacement activates. */
    public static final double ACTIVATION_ALTITUDE_M = 300.0;
    /** Altitude (m) above which vanilla chunk generation is completely skipped (0 vanilla chunks). */
    public static final double ZERO_VANILLA_ALTITUDE_M = 450.0;
    /** Speed (m/s) above which vanilla chunk generation is completely skipped (0 vanilla chunks). */
    public static final double ZERO_VANILLA_SPEED_M_PER_S = 150.0;
    /** Transition bubble radius (2 chunks = 5×5 = 25 chunks). */
    public static final int TRANSITION_RADIUS_CHUNKS = 2;

    private VelocityChunkTrackingPlanner() {
    }

    /**
     * Compute the optimal live {@code ChunkTrackingView} centre and radius for a player at
     * chunk {@code (playerChunkX, playerChunkZ)} moving at {@code (vx, vz)} m/s at {@code altitudeMeters}.
     */
    public static TrackingPlan plan(
            int playerChunkX,
            int playerChunkZ,
            double vxMetersPerSec,
            double vzMetersPerSec,
            double altitudeMeters,
            int serverViewDistanceChunks) {
        double horizSpeed = Math.hypot(vxMetersPerSec, vzMetersPerSec);
        boolean highSpeed = horizSpeed > ACTIVATION_SPEED_M_PER_S;
        boolean highAltitude = altitudeMeters > ACTIVATION_ALTITUDE_M;
        if (!highSpeed && !highAltitude) {
            return new TrackingPlan(playerChunkX, playerChunkZ, serverViewDistanceChunks, false, false);
        }

        boolean skipVanilla = altitudeMeters >= ZERO_VANILLA_ALTITUDE_M
                || horizSpeed >= ZERO_VANILLA_SPEED_M_PER_S;
        if (skipVanilla) {
            return new TrackingPlan(playerChunkX, playerChunkZ, 0, true, true);
        }

        int liveRadius = Math.min(serverViewDistanceChunks, TRANSITION_RADIUS_CHUNKS);

        // Shift forward by at most (liveRadius - 1) chunks when moving fast so player chunk is ALWAYS inside
        int shiftX = 0;
        int shiftZ = 0;
        int maxShift = Math.max(0, liveRadius - 1);
        if (highSpeed && maxShift > 0 && horizSpeed > 1.0) {
            shiftX = (int) Math.round((vxMetersPerSec / horizSpeed) * maxShift);
            shiftZ = (int) Math.round((vzMetersPerSec / horizSpeed) * maxShift);
            shiftX = Math.max(-maxShift, Math.min(maxShift, shiftX));
            shiftZ = Math.max(-maxShift, Math.min(maxShift, shiftZ));
        }

        int centerX = playerChunkX + shiftX;
        int centerZ = playerChunkZ + shiftZ;
        boolean modified = (centerX != playerChunkX) || (centerZ != playerChunkZ) || (liveRadius != serverViewDistanceChunks);
        return new TrackingPlan(centerX, centerZ, liveRadius, modified, false);
    }

    /** Immutable server chunk-tracking window result. */
    public record TrackingPlan(
            int centerChunkX,
            int centerChunkZ,
            int viewDistanceChunks,
            boolean active,
            boolean skipVanillaChunkGeneration) {
        /** Total number of square-grid chunks tracked by this window: {@code 0} when skipped, else {@code (2r + 1)²}. */
        public int totalTrackedChunks() {
            if (skipVanillaChunkGeneration) {
                return 0;
            }
            int side = 2 * viewDistanceChunks + 1;
            return side * side;
        }
    }
}
