package dev.leeeonidys.aeronauticsplus.space.lod;

import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * First-principles kinematic flight-path predictor and reachable turn-envelope cone for
 * high-speed LOD streaming.
 *
 * <p>Uses the physical turning-radius limit {@code a_lat_max} (e.g. airframe G-limit) and
 * instantaneous acceleration {@code a(t)} (bank/pitch turn) to predict both:
 * <ol>
 *   <li>The curved centreline {@code p(t) = p₀ + v₀ t + ½ a₀ t²} over look-ahead horizon {@code T}.</li>
 *   <li>The physically reachable angular cone {@code θ_reach(v, a_lat_max, T)} + camera FOV margin.</li>
 * </ol>
 * At low speed ({@code v → 0}), the cone smoothly expands to 360° (player can turn instantly).
 * At Mach 3 ({@code 1020 m/s}), the airframe cannot instantaneously reverse, so cubes behind the
 * aircraft are culled and CPU/GPU budget focuses strictly on the forward reachable corridor
 * biased into the current turn direction.</p>
 */
public final class PredictiveFlightCorridor {
    private final double maxLateralAccelMetersPerSec2;
    private final double cameraHalfFovRadians;
    private final double horizonSeconds;
    private final int trajectorySamples;
    /** Minimum speed (m/s) above which rear culling activates smoothly. */
    private final double cullingActivationSpeedMetersPerSec;

    public PredictiveFlightCorridor(
            double maxLateralAccelMetersPerSec2,
            double cameraHalfFovRadians,
            double horizonSeconds,
            int trajectorySamples,
            double cullingActivationSpeedMetersPerSec) {
        if (!(maxLateralAccelMetersPerSec2 > 0.0) || !Double.isFinite(maxLateralAccelMetersPerSec2)) {
            throw new IllegalArgumentException("maxLateralAccel must be positive");
        }
        if (cameraHalfFovRadians < 0.0 || cameraHalfFovRadians > Math.PI) {
            throw new IllegalArgumentException("cameraHalfFovRadians must be in [0, pi]");
        }
        if (!(horizonSeconds > 0.0) || !Double.isFinite(horizonSeconds)) {
            throw new IllegalArgumentException("horizonSeconds must be positive");
        }
        if (trajectorySamples < 1) {
            throw new IllegalArgumentException("trajectorySamples must be >= 1");
        }
        if (cullingActivationSpeedMetersPerSec < 0.0) {
            throw new IllegalArgumentException("cullingActivationSpeed must be >= 0");
        }
        this.maxLateralAccelMetersPerSec2 = maxLateralAccelMetersPerSec2;
        this.cameraHalfFovRadians = cameraHalfFovRadians;
        this.horizonSeconds = horizonSeconds;
        this.trajectorySamples = trajectorySamples;
        this.cullingActivationSpeedMetersPerSec = cullingActivationSpeedMetersPerSec;
    }

    /** Default predictor: 6g airframe lateral limit, 45° camera half-FOV, 6 s horizon, 4 samples. */
    public static PredictiveFlightCorridor defaultCorridor() {
        return new PredictiveFlightCorridor(6.0 * 9.80665, Math.toRadians(45.0), 6.0, 4, 25.0);
    }

    /**
     * Predict curved trajectory position at time {@code t} seconds using kinematics
     * {@code p(t) = p₀ + v₀ t + ½ a₀ t²}, with lateral acceleration clamped to physical G-limit.
     */
    public Vector3d predictPosition(Vector3d pos, Vector3d vel, Vector3d accel, double tSeconds) {
        Vector3d clampedAccel = clampMagnitude(accel, maxLateralAccelMetersPerSec2 * 2.0);
        return pos.add(vel.multiply(tSeconds)).add(clampedAccel.multiply(0.5 * tSeconds * tSeconds));
    }

    /** Sample waypoints along the predicted curved turn arc from {@code t = 0} to {@code horizonSeconds}. */
    public List<Vector3d> sampleTrajectory(Vector3d pos, Vector3d vel, Vector3d accel) {
        List<Vector3d> points = new ArrayList<>(trajectorySamples + 1);
        points.add(pos);
        for (int i = 1; i <= trajectorySamples; i++) {
            double t = horizonSeconds * ((double) i / trajectorySamples);
            points.add(predictPosition(pos, vel, accel, t));
        }
        return List.copyOf(points);
    }

    /**
     * Physically reachable forward cone half-angle (radians) at speed {@code v}.
     * At {@code v <= cullingActivationSpeed}, returns {@code π} (full 360° loading).
     * At supersonic speeds, narrows to {@code cameraHalfFov + asin(min(1, a_lat_max * T / (2 v)))}.
     */
    public double reachableConeHalfAngleRadians(double speedMetersPerSecond) {
        if (speedMetersPerSecond <= cullingActivationSpeedMetersPerSec) {
            return Math.PI;
        }
        double sinTurn = Math.min(1.0, (maxLateralAccelMetersPerSec2 * horizonSeconds)
                / (2.0 * speedMetersPerSecond));
        double turnMargin = Math.asin(sinTurn);
        return Math.min(Math.PI, cameraHalfFovRadians + turnMargin);
    }

    /**
     * Whether a 3D cube {@code key} lies inside the forward predictive cone (or immediate
     * near-field safety bubble around the craft so nearby wings/ground never vanish).
     */
    public boolean isInPredictiveCone(
            CubicSectionKey key,
            Vector3d viewerPos,
            Vector3d viewerVel,
            Vector3d viewerAccel) {
        double speed = viewerVel.magnitude();
        double halfAngle = reachableConeHalfAngleRadians(speed);
        if (halfAngle >= Math.PI - 1.0e-6) {
            return true;
        }
        Vector3d center = key.centerMeters();
        Vector3d toCube = center.subtract(viewerPos);
        double dist = toCube.magnitude();
        // Always keep cubes whose own radius overlaps the immediate craft vicinity
        double safetyRadius = Math.max(key.sizeMeters() * 1.25, 128.0);
        if (dist <= safetyRadius) {
            return true;
        }

        // Blend current velocity direction with predicted mid-horizon turn direction
        Vector3d midPredicted = predictPosition(viewerPos, viewerVel, viewerAccel, 0.5 * horizonSeconds);
        Vector3d forwardDir = midPredicted.subtract(viewerPos);
        double forwardMag = forwardDir.magnitude();
        if (forwardMag < 1.0e-6) {
            return true;
        }
        double cosAngle = toCube.dot(forwardDir) / (dist * forwardMag);
        // Add angular slack for the cube's own bounding sphere radius
        double cubeAngularRadius = Math.atan2(0.866 * key.sizeMeters(), dist);
        double effectiveHalfAngle = Math.min(Math.PI, halfAngle + cubeAngularRadius);
        return cosAngle >= Math.cos(effectiveHalfAngle);
    }

    private static Vector3d clampMagnitude(Vector3d v, double maxMag) {
        if (v == null) {
            return Vector3d.ZERO;
        }
        double m = v.magnitude();
        if (m <= maxMag || m == 0.0) {
            return v;
        }
        return v.multiply(maxMag / m);
    }
}
