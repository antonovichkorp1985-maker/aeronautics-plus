package dev.leeeonidys.aeronauticsplus.space.world.earth;

/**
 * Pure-function 1:1 tectonic relief amplifier for TerraFirmaCraft (and vanilla) heightmaps.
 *
 * <p>Preserves TFC's authentic rivers, beaches, and shorelines near sea level ({@code |delta| <= 4 m})
 * so TFC flora, soils, and river networks stay intact, while smoothly amplifying inland mountains
 * and deepening ocean basins using {@link Earth1to1ReliefModel} (backed by Fundamental Science's
 * {@code TectonicPlateEngine}) across the expanded Overworld vertical window ({@code -512 .. +1536}).</p>
 */
public final class Tfc1to1ReliefAmplifier {
    public static final int OVERWORLD_1TO1_MIN_Y = -256;
    public static final int OVERWORLD_1TO1_HEIGHT = 1_536;
    public static final int OVERWORLD_1TO1_MAX_Y = OVERWORLD_1TO1_MIN_Y + OVERWORLD_1TO1_HEIGHT; // +1280

    private static final double MIN_SAFE_FLOOR = OVERWORLD_1TO1_MIN_Y + 24.0; // -232
    private static final double MAX_SAFE_PEAK = OVERWORLD_1TO1_MAX_Y - 64.0;  // +1216

    private Tfc1to1ReliefAmplifier() {
    }

    /**
     * Amplify a base TFC/vanilla terrain height {@code baseHeight} at world {@code (wx, wz)}
     * into kilometer-scale relief while keeping shorelines & rivers continuous.
     */
    public static double amplifyHeight(double baseHeight, double seaLevel, long worldSeed, int wx, int wz) {
        double delta = baseHeight - seaLevel;
        // Preserve beaches, coastal plains, and TFC rivers near sea level smoothly
        if (Math.abs(delta) <= 4.0) {
            return baseHeight;
        }

        Earth1to1ReliefModel.EarthSample tectonic = Earth1to1ReliefModel.sample(worldSeed, wx, wz);
        if (delta > 0.0) {
            // Natural slope-preserving amplification (1.0x lowlands -> 2.8x alpine peaks, NO needle spires!)
            double hillMask = smoothstep(8.0, 50.0, delta);
            double alpineMask = smoothstep(45.0, 140.0, delta);
            double mountainStretch = 1.0 + 0.45 * hillMask + 1.45 * alpineMask;
            double tectonicLift = (tectonic.elevationMeters() > 1_200.0)
                    ? alpineMask * Math.min(280.0, (tectonic.elevationMeters() - 1_200.0) * 0.06)
                    : 0.0;
            double amplified = seaLevel + delta * mountainStretch + tectonicLift;
            return Math.min(MAX_SAFE_PEAK, amplified);
        } else {
            // Continental shelf stays gentle; deep ocean basins drop smoothly down to -232 m
            double depth = -delta;
            double shelfMask = smoothstep(6.0, 28.0, depth);
            double abyssalStretch = 1.0 + shelfMask * (1.2 + 2.2 * Math.min(1.0, depth / 55.0));
            double trenchDrop = (tectonic.elevationMeters() < -4_500.0)
                    ? shelfMask * Math.min(80.0, (-4_500.0 - tectonic.elevationMeters()) * 0.02)
                    : 0.0;
            double amplified = seaLevel - depth * abyssalStretch - trenchDrop;
            return Math.max(MIN_SAFE_FLOOR, amplified);
        }
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }
}
