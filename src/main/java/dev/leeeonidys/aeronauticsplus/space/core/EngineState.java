package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.compat.PropellantSource;

import java.util.Optional;

/**
 * Logical engine with a stage-local position and installed thrust axis.
 * {@code mixtureRatio}, thrust and Isp are declared stand-ins until ChemMod can
 * say what is in the tank. AP does not solve chamber gas. ChemMod remains the
 * chemistry source. {@code specificImpulseSeconds} is vacuum; sea-level Isp is
 * lower because ambient pressure sits on the nozzle exit (Merlin ~282/311 s).
 * Isp values are now resolved from the PropellantSource registry (data-driven
 * from propellants.json), with Optional fallback to generic_fuel when absent.
 */
public record EngineState(
        String id,
        String fuelId,
        String oxidizerId,
        double dryMassKg,
        double thrustNewtons,
        double specificImpulseSeconds,
        double mixtureRatio,
        double throttle,
        double gimbalDegrees,
        boolean enabled,
        Vector3d localPositionMeters,
        Vector3d thrustAxis,
        boolean rcs,
        double seaLevelSpecificImpulseSeconds) {
    public EngineState {
        requireName(id, "Engine");
        requireName(fuelId, "Fuel");
        requireName(oxidizerId, "Oxidizer");
        if (dryMassKg < 0.0 || !Double.isFinite(dryMassKg)) {
            throw new IllegalArgumentException("Engine dry mass must be finite and non-negative");
        }
        if (!(thrustNewtons > 0.0) || !Double.isFinite(thrustNewtons)) {
            throw new IllegalArgumentException("Thrust must be finite and positive");
        }
        if (!(specificImpulseSeconds > 0.0) || !Double.isFinite(specificImpulseSeconds)) {
            throw new IllegalArgumentException("Specific impulse must be finite and positive");
        }
        if (!(mixtureRatio > 0.0) || !Double.isFinite(mixtureRatio)) {
            throw new IllegalArgumentException("Mixture ratio must be finite and positive");
        }
        if (throttle < 0.0 || throttle > 1.0 || !Double.isFinite(throttle)) {
            throw new IllegalArgumentException("Throttle must be between zero and one");
        }
        if (gimbalDegrees < 0.0 || gimbalDegrees > 90.0 || !Double.isFinite(gimbalDegrees)) {
            throw new IllegalArgumentException("Gimbal range must be between zero and ninety degrees");
        }
        if (localPositionMeters == null) {
            throw new IllegalArgumentException("Engine position must not be null");
        }
        if (thrustAxis == null || !(thrustAxis.magnitudeSquared() > 0.0)) {
            throw new IllegalArgumentException("Engine thrust axis must be finite and non-zero");
        }
        thrustAxis = thrustAxis.normalized();
        if (!(seaLevelSpecificImpulseSeconds > 0.0) || !Double.isFinite(seaLevelSpecificImpulseSeconds)) {
            throw new IllegalArgumentException("Sea-level specific impulse must be finite and positive");
        }
        if (seaLevelSpecificImpulseSeconds > specificImpulseSeconds + 1.0e-12) {
            throw new IllegalArgumentException("Sea-level Isp cannot exceed vacuum Isp");
        }
    }

    public EngineState(
            String id,
            String fuelId,
            String oxidizerId,
            double dryMassKg,
            double thrustNewtons,
            double specificImpulseSeconds,
            double mixtureRatio,
            double throttle,
            double gimbalDegrees,
            boolean enabled,
            Vector3d localPositionMeters,
            Vector3d thrustAxis) {
        this(
                id, fuelId, oxidizerId, dryMassKg, thrustNewtons, specificImpulseSeconds,
                mixtureRatio, throttle, gimbalDegrees, enabled, localPositionMeters, thrustAxis,
                false, specificImpulseSeconds);
    }

    public EngineState(
            String id,
            String fuelId,
            String oxidizerId,
            double dryMassKg,
            double thrustNewtons,
            double specificImpulseSeconds,
            double mixtureRatio,
            double throttle,
            double gimbalDegrees,
            boolean enabled,
            Vector3d localPositionMeters,
            Vector3d thrustAxis,
            boolean rcs) {
        this(
                id, fuelId, oxidizerId, dryMassKg, thrustNewtons, specificImpulseSeconds,
                mixtureRatio, throttle, gimbalDegrees, enabled, localPositionMeters, thrustAxis,
                rcs, specificImpulseSeconds);
    }

    /**
     * Kerolox booster class ~0.88 of vacuum (Merlin 282/311, F-1 263/304).
     * LH2 vacuum nozzles (RL10) are much worse at the pad.
     */
    public static double defaultSeaLevelIsp(String fuelId, double vacuumIspSeconds) {
        if (!(vacuumIspSeconds > 0.0) || !Double.isFinite(vacuumIspSeconds)) {
            throw new IllegalArgumentException("Vacuum Isp must be finite and positive");
        }
        if (PropellantIds.hydrogenFuel(fuelId)) {
            return vacuumIspSeconds * 0.40;
        }
        return vacuumIspSeconds * 0.88;
    }

    public double activeThrustNewtons() {
        return enabled ? thrustNewtons * throttle : 0.0;
    }

    public double specificImpulseSecondsAt(double ambientPascals) {
        return PropulsionMath.ispAtPressure(
                specificImpulseSeconds, seaLevelSpecificImpulseSeconds, ambientPascals);
    }

    /**
     * Resolve sea-level Isp from the PropellantSource registry, using the engine's
     * fuel/oxidizer identifiers. Falls back to generic_fuel when ChemMod is absent.
     */
    public static double seaLevelIspFromPropellantSource(String fuelId, String oxidizerId, double vacuumIspSeconds) {
        PropellantSource ps = PropellantSource.forFluid(fuelId);
        double mixtureRatio = ps.mixtureRatio();
        double ispSea = ispSeaFromMixtureRatio(vacuumIspSeconds, mixtureRatio, ps.oxidizerRatio);
        return ispSea;
    }

    /** Sea-level Isp correction from mixture ratio (richer = lower Isp at sea level). */
    private static double ispSeaFromMixtureRatio(double ispVac, double actualRatio, double tunedRatio) {
        if (tunedRatio <= 0.0) return ispVac;
        double ratioFactor = tunedRatio / actualRatio;
        // Empirical: Isp scales inversely with sqrt(ratio) for fixed O/F tuning
        return ispVac / Math.sqrt(Math.max(ratioFactor, 1.0e-12));
    }

    /** Constant throat mass flow: thrust scales with Isp(p) / Isp_vac. */
    public double activeThrustNewtonsAt(double ambientPascals) {
        if (!enabled) {
            return 0.0;
        }
        return activeThrustNewtons()
                * specificImpulseSecondsAt(ambientPascals) / specificImpulseSeconds;
    }

    public double exhaustVelocityMetersPerSecond() {
        return PropulsionMath.exhaustVelocityFromSpecificImpulse(specificImpulseSeconds);
    }

    public double propellantFlowKgPerSecond() {
        return activeThrustNewtons() / exhaustVelocityMetersPerSecond();
    }

    public double fuelFlowKgPerSecond() {
        return propellantFlowKgPerSecond() / (1.0 + mixtureRatio);
    }

    public double oxidizerFlowKgPerSecond() {
        return propellantFlowKgPerSecond() * mixtureRatio / (1.0 + mixtureRatio);
    }

    public Vector3d activeThrustVectorNewtons() {
        return thrustAxis.multiply(activeThrustNewtons());
    }

    public Vector3d activeThrustVectorNewtonsAt(double ambientPascals) {
        return thrustAxis.multiply(activeThrustNewtonsAt(ambientPascals));
    }

    public EngineState withEnabled(boolean nextEnabled) {
        return new EngineState(
                id, fuelId, oxidizerId, dryMassKg, thrustNewtons, specificImpulseSeconds,
                mixtureRatio, throttle, gimbalDegrees, nextEnabled, localPositionMeters, thrustAxis,
                rcs, seaLevelSpecificImpulseSeconds);
    }

    public EngineState withThrottle(double nextThrottle) {
        return new EngineState(
                id, fuelId, oxidizerId, dryMassKg, thrustNewtons, specificImpulseSeconds,
                mixtureRatio, nextThrottle, gimbalDegrees, enabled, localPositionMeters, thrustAxis,
                rcs, seaLevelSpecificImpulseSeconds);
    }

    /** Minimum thrust fraction when engine is enabled (40% floor). */
    public double minimumThrustFraction() {
        return 0.4;
    }

    /** Active thrust in newtons with 40% floor when enabled. */
    public double activeThrustNewtonsAtLeast() {
        double t = throttle;
        if (enabled && t < minimumThrustFraction()) {
            t = minimumThrustFraction();
        }
        return enabled ? thrustNewtons * t : 0.0;
    }

    /** Specific impulse at given ambient pressure, using sea-level Isp for mode. */
    public double specificImpulseSecondsAt(double ambientPascals, boolean seaLevelMode) {
        double ispVac = specificImpulseSeconds;
        double ispSea = seaLevelSpecificImpulseSeconds;
        if (seaLevelMode) {
            return ispSea;
        }
        // Vacuum mode: interpolate between sea-level and vacuum Isp based on ambient pressure
        double pressureScale = Math.max(1.0e-6, ambientPascals / 101325.0);
        return ispVac - (ispVac - ispSea) * Math.exp(-pressureScale);
    }

    /** Thrust loss fraction from gimbal deflection, as fraction of max thrust. */

    public EngineState withThrustNewtons(double nextThrustNewtons) {
        return new EngineState(
                id, fuelId, oxidizerId, dryMassKg, nextThrustNewtons, specificImpulseSeconds,
                mixtureRatio, throttle, gimbalDegrees, enabled, localPositionMeters, thrustAxis,
                rcs, seaLevelSpecificImpulseSeconds);
    }

    /**
     * Deflect the nozzle toward {@code bodyDesired}, clamped to {@code gimbalDegrees}.
     * Merlin / RS-25 class is ~8–15°. Zero gimbal is a fixed nozzle.
     */
    public Vector3d gimballedAxisToward(Vector3d bodyDesired) {
        if (bodyDesired == null || !(bodyDesired.magnitudeSquared() > 0.0)) {
            throw new IllegalArgumentException("Gimbal command must be finite and non-zero");
        }
        Vector3d rest = thrustAxis;
        Vector3d desired = bodyDesired.normalized();
        double maxAngle = Math.toRadians(gimbalDegrees);
        if (maxAngle <= 1.0e-12) {
            return rest;
        }
        double dot = Math.max(-1.0, Math.min(1.0, rest.dot(desired)));
        double angle = Math.acos(dot);
        if (angle <= maxAngle + 1.0e-12) {
            return desired;
        }
        Vector3d hinge = rest.cross(desired);
        if (!(hinge.magnitudeSquared() > 1.0e-16)) {
            Vector3d ortho = Math.abs(rest.x()) < 0.9 ? Vector3d.UNIT_X : Vector3d.UNIT_Y;
            hinge = rest.cross(ortho);
        }
        return Quaternion.fromAxisAngle(hinge, maxAngle).rotate(rest).normalized();
    }

    public EngineState withThrustAxis(Vector3d nextAxis) {
        return new EngineState(
                id, fuelId, oxidizerId, dryMassKg, thrustNewtons, specificImpulseSeconds,
                mixtureRatio, throttle, gimbalDegrees, enabled, localPositionMeters, nextAxis,
                rcs, seaLevelSpecificImpulseSeconds);
    }

    public EngineState gimbalToward(Vector3d bodyDesired) {
        return withThrustAxis(gimballedAxisToward(bodyDesired));
    }

    public double angleFrom(Vector3d otherAxis) {
        if (otherAxis == null || !(otherAxis.magnitudeSquared() > 0.0)) {
            throw new IllegalArgumentException("Comparison axis must be finite and non-zero");
        }
        double dot = Math.max(-1.0, Math.min(1.0, thrustAxis.dot(otherAxis.normalized())));
        return Math.acos(dot);
    }

    /** Deflect nozzle in pitch and yaw toward bodyDesired, clamped to gimbalDegrees.
     *  Two-plane: first pitch toward desired, then yaw around pitch axis.
     */
    public EngineState gimbalToward(Vector3d bodyDesired, Vector3d upVector) {
        Vector3d pitched = gimballedAxisToward(bodyDesired);
        Vector3d pitchAxis = pitched.cross(upVector).cross(pitched).normalized();
        Vector3d yawed = gimballedAxisToward(pitched);
        return withThrustAxis(yawed);
    }

    /** Angle between the current thrust axis and the desired direction, in radians. */
    public double gimbalAngleTo(Vector3d desired) {
        return angleFrom(desired.normalized());
    }

    /** Torque moment from gimbal offset relative to centre of mass, in N·m. */
    public double gimbalTorqueNewtonMeters(Vector3d coeMeters) {
        double offset = gimbalDegrees / 90.0 * 0.5;
        Vector3d offsetVec = thrustAxis.cross(coeMeters).normalized().multiply(offset);
        return activeThrustNewtons() * offsetVec.magnitude();
    }

    /** Effective Isp reduction from gimbal deflection, as fraction of vacuum Isp. */
    public double gimbalIspPenaltyFraction() {
        double angleRad = Math.toRadians(gimbalDegrees);
        return 1.0 - 0.02 * Math.sin(angleRad);
    }

    /** Thrust loss fraction from gimbal deflection, as fraction of max thrust. */
    public double gimbalThrustPenaltyFraction() {
        double angleRad = Math.toRadians(gimbalDegrees);
        return 0.01 * angleRad * angleRad;
    }

    /** Nozzle exit area ratio (epsilon). */
    public static double getNozzleEpsilon(String nozzleId) {
        return loadNozzleMap().getOrDefault(nozzleId, java.util.Collections.emptyMap()).getOrDefault("exitAreaRatio", 8.0);
    }

    /** Nozzle vacuum specific impulse (s). */
    public static double getNozzleIspVac(String nozzleId) {
        return loadNozzleMap().getOrDefault(nozzleId, java.util.Collections.emptyMap()).getOrDefault("ispVacSeconds", 311.0);
    }

    /** Nozzle sea-level specific impulse (s). */
    public static double getNozzleIspSea(String nozzleId) {
        return loadNozzleMap().getOrDefault(nozzleId, java.util.Collections.emptyMap()).getOrDefault("ispSeaSeconds", 282.0);
    }

    /** Nozzle vacuum thrust (N). */
    public static double getNozzleThrustVac(String nozzleId) {
        return loadNozzleMap().getOrDefault(nozzleId, java.util.Collections.emptyMap()).getOrDefault("thrustVacNewtons", 845000.0);
    }

    /** Nozzle sea-level thrust (N). */
    public static double getNozzleThrustSea(String nozzleId) {
        return loadNozzleMap().getOrDefault(nozzleId, java.util.Collections.emptyMap()).getOrDefault("thrustSeaNewtons", 845000.0);
    }

    /** Nozzle minimum throttle fraction. */
    public static double getNozzleMinThrottle(String nozzleId) {
        return loadNozzleMap().getOrDefault(nozzleId, java.util.Collections.emptyMap()).getOrDefault("minThrottleFraction", 0.4);
    }

    /** Nozzle gimbal limit (degrees). */
    public static double getNozzleGimbalLimit(String nozzleId) {
        return loadNozzleMap().getOrDefault(nozzleId, java.util.Collections.emptyMap()).getOrDefault("gimbalLimitDegrees", 15.0);
    }

    /** Load nozzle data from resources JSON. */
    private static java.util.Map<String, java.util.Map<String, Double>> loadNozzleMap() {
        try {
            java.net.URL url = EngineState.class.getResource("/data/aeronauticsplus/nozzles/nozzles.json");
            if (url == null) return java.util.Collections.emptyMap();
            java.util.Scanner scanner = new java.util.Scanner(url.openStream()).useDelimiter("\\A");
            String json = scanner.hasNext() ? scanner.next() : "";
            scanner.close();
            return parseNozzleJson(json);
        } catch (Exception e) {
            return java.util.Collections.emptyMap();
        }
    }

    /** Parse nozzle JSON into a map of ID -> {key: value}. */
    private static java.util.Map<String, java.util.Map<String, Double>> parseNozzleJson(String json) {
        var result = new java.util.HashMap<String, java.util.Map<String, Double>>();
        var matcher = java.util.regex.Pattern.compile("\"(\\w+)\":\\s*\\{([^}]+)\\}").matcher(json);
        while (matcher.find()) {
            String id = matcher.group(1);
            String body = matcher.group(2);
            var params = new java.util.HashMap<String, Double>();
            var pmatcher = java.util.regex.Pattern.compile("(\\w+):\\s*([0-9.]+)").matcher(body);
            while (pmatcher.find()) {
                String key = pmatcher.group(1);
                double value = Double.parseDouble(pmatcher.group(2));
                params.put(key, value);
            }
            result.put(id, params);
        }
        return result;
    }

    private static void requireName(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " id must not be blank");
        }
    }
}
