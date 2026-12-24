package dev.leeeonidys.aeronauticsplus.space.astrophysics;

import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * First-principles symplectic N-body gravitational propagator with optional J₂ oblateness
 * and 1PN (first post-Newtonian) relativistic perturbation.
 *
 * <p>Operates on any arbitrary list of {@link GravitatingBody} states — zero hardcoded solar
 * system. Uses 4th-order Yoshida symplectic splitting for long-term energy and angular
 * momentum conservation across orbital and interstellar timescales.</p>
 */
public final class NBodyPropagator {
    // 4th-order Yoshida symplectic coefficients
    private static final double CBRT_2 = Math.cbrt(2.0);
    private static final double W1 = 1.0 / (2.0 - CBRT_2);
    private static final double W0 = -CBRT_2 * W1;
    private static final double[] C_COEFFS = {
            0.5 * W1,
            0.5 * (W0 + W1),
            0.5 * (W0 + W1),
            0.5 * W1
    };
    private static final double[] D_COEFFS = {
            W1,
            W0,
            W1,
            0.0
    };

    private NBodyPropagator() {
    }

    /**
     * Propagate an arbitrary N-body system forward by {@code durationSeconds} using fixed-step
     * 4th-order Yoshida symplectic integration.
     */
    public static List<GravitatingBody> propagate(
            List<GravitatingBody> initialBodies,
            double durationSeconds,
            double stepSeconds,
            boolean includeRelativistic1PN) {
        if (initialBodies == null || initialBodies.isEmpty()) {
            throw new IllegalArgumentException("At least one body is required");
        }
        if (durationSeconds < 0.0 || !Double.isFinite(durationSeconds)) {
            throw new IllegalArgumentException("Duration must be finite and non-negative");
        }
        if (!(stepSeconds > 0.0) || !Double.isFinite(stepSeconds)) {
            throw new IllegalArgumentException("Step must be finite and positive");
        }
        int n = initialBodies.size();
        Vector3d[] pos = new Vector3d[n];
        Vector3d[] vel = new Vector3d[n];
        for (int i = 0; i < n; i++) {
            pos[i] = initialBodies.get(i).positionMeters();
            vel[i] = initialBodies.get(i).velocityMetersPerSecond();
        }

        double remaining = durationSeconds;
        while (remaining > 0.0) {
            double dt = Math.min(stepSeconds, remaining);
            yoshida4Step(initialBodies, pos, vel, dt, includeRelativistic1PN);
            remaining -= dt;
        }

        List<GravitatingBody> result = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            GravitatingBody b = initialBodies.get(i);
            result.add(new GravitatingBody(
                    b.id(), b.massKg(), b.equatorialRadiusMeters(), b.j2Oblateness(),
                    pos[i], vel[i]));
        }
        return List.copyOf(result);
    }

    /**
     * Total Newtonian mechanical energy E = Σ (½ m_i v_i²) − Σ_{i<j} (G m_i m_j / r_ij) in joules.
     */
    public static double totalMechanicalEnergyJoules(List<GravitatingBody> bodies) {
        double kinetic = 0.0;
        double potential = 0.0;
        int n = bodies.size();
        for (int i = 0; i < n; i++) {
            GravitatingBody bi = bodies.get(i);
            kinetic += 0.5 * bi.massKg() * bi.velocityMetersPerSecond().magnitudeSquared();
            for (int j = i + 1; j < n; j++) {
                GravitatingBody bj = bodies.get(j);
                double r = bi.positionMeters().subtract(bj.positionMeters()).magnitude();
                if (r > 0.0) {
                    potential -= PhysicalConstants.G_M3_PER_KG_S2 * bi.massKg() * bj.massKg() / r;
                }
            }
        }
        return kinetic + potential;
    }

    /** Total orbital angular momentum L = Σ (r_i × m_i v_i) in kg·m²/s. */
    public static Vector3d totalAngularMomentum(List<GravitatingBody> bodies) {
        Vector3d total = Vector3d.ZERO;
        for (GravitatingBody b : bodies) {
            total = total.add(b.positionMeters().cross(b.velocityMetersPerSecond()).multiply(b.massKg()));
        }
        return total;
    }

    private static void yoshida4Step(
            List<GravitatingBody> meta,
            Vector3d[] pos,
            Vector3d[] vel,
            double dt,
            boolean includeRelativistic1PN) {
        int n = meta.size();
        for (int stage = 0; stage < 4; stage++) {
            double cDt = C_COEFFS[stage] * dt;
            for (int i = 0; i < n; i++) {
                pos[i] = pos[i].add(vel[i].multiply(cDt));
            }
            double dDt = D_COEFFS[stage] * dt;
            if (dDt != 0.0) {
                Vector3d[] acc = computeAccelerations(meta, pos, vel, includeRelativistic1PN);
                for (int i = 0; i < n; i++) {
                    vel[i] = vel[i].add(acc[i].multiply(dDt));
                }
            }
        }
    }

    private static Vector3d[] computeAccelerations(
            List<GravitatingBody> meta,
            Vector3d[] pos,
            Vector3d[] vel,
            boolean includeRelativistic1PN) {
        int n = meta.size();
        Vector3d[] acc = new Vector3d[n];
        for (int i = 0; i < n; i++) {
            acc[i] = Vector3d.ZERO;
        }
        for (int i = 0; i < n; i++) {
            GravitatingBody bi = meta.get(i);
            for (int j = 0; j < n; j++) {
                if (i == j) {
                    continue;
                }
                GravitatingBody bj = meta.get(j);
                double muJ = PhysicalConstants.G_M3_PER_KG_S2 * bj.massKg();
                if (muJ == 0.0) {
                    continue;
                }
                // Vector from attractor j to body i
                Vector3d rVec = pos[i].subtract(pos[j]);
                double r2 = rVec.magnitudeSquared();
                if (!(r2 > 0.0)) {
                    continue;
                }
                double r = Math.sqrt(r2);
                double invR3 = 1.0 / (r2 * r);

                // Newtonian gravity
                Vector3d a = rVec.multiply(-muJ * invR3);

                // J2 zonal harmonic oblateness (polar axis = +Y)
                double j2 = bj.j2Oblateness();
                double req = bj.equatorialRadiusMeters();
                if (j2 != 0.0 && req > 0.0) {
                    double zOverR = rVec.y() / r;
                    double z2 = zOverR * zOverR;
                    double factor = -1.5 * j2 * muJ * (req * req) / (r2 * r2 * r);
                    double ax = factor * rVec.x() * (1.0 - 5.0 * z2);
                    double ay = factor * rVec.y() * (3.0 - 5.0 * z2);
                    double az = factor * rVec.z() * (1.0 - 5.0 * z2);
                    a = a.add(new Vector3d(ax, ay, az));
                }

                // 1PN Schwarzschild relativistic correction (produces exact GR perihelion precession)
                if (includeRelativistic1PN) {
                    Vector3d vRel = vel[i].subtract(vel[j]);
                    double v2 = vRel.magnitudeSquared();
                    double rDotV = rVec.dot(vRel);
                    double scale = muJ / (PhysicalConstants.C2 * r2 * r);
                    Vector3d term1 = rVec.multiply((4.0 * muJ / r) - v2);
                    Vector3d term2 = vRel.multiply(4.0 * rDotV);
                    a = a.add(term1.add(term2).multiply(scale));
                }

                acc[i] = acc[i].add(a);
            }
        }
        return acc;
    }

    /** Physical state of a gravitating body in an N-body system. */
    public record GravitatingBody(
            String id,
            double massKg,
            double equatorialRadiusMeters,
            double j2Oblateness,
            Vector3d positionMeters,
            Vector3d velocityMetersPerSecond) {
        public GravitatingBody {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Body id must not be blank");
            }
            if (massKg < 0.0 || !Double.isFinite(massKg)) {
                throw new IllegalArgumentException("Mass must be finite and non-negative");
            }
            if (equatorialRadiusMeters < 0.0 || !Double.isFinite(equatorialRadiusMeters)) {
                throw new IllegalArgumentException("Equatorial radius must be finite and non-negative");
            }
            if (!Double.isFinite(j2Oblateness)) {
                throw new IllegalArgumentException("J2 must be finite");
            }
            if (positionMeters == null || velocityMetersPerSecond == null) {
                throw new IllegalArgumentException("Position and velocity are required");
            }
        }
    }
}
