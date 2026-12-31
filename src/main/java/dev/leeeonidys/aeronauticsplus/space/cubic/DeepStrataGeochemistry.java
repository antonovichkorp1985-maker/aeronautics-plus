package dev.leeeonidys.aeronauticsplus.space.cubic;

import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;

/**
 * First-principles crustal metamorphic facies & deep mineral seam model keyed by true 32-bit
 * planetary depth ({@code trueY = localY + offsetY}, from surface down to Kola SG-3 {@code -12,262 m}).
 *
 * <p>Pairs with Fundamental Science's {@code ProceduralMineralogyEngine.veinProvinceAt(x, trueY, z, seed)}
 * so descending through Floating-Origin zones genuinely transitions through upper crust,
 * hydrothermal basins, amphibolite pegmatites, and granulite/eclogite basement — yielding
 * depth-authentic mineral discoveries when mining or drilling at 1–12+ km depth.</p>
 */
public final class DeepStrataGeochemistry {
    private DeepStrataGeochemistry() {
    }

    public enum CrustalFacies {
        UPPER_CRUST("UPPER_CRUST", "Sedimentary / Upper Metamorphic"),
        HYDROTHERMAL_BASIN("HYDROTHERMAL_BASIN", "Deep Hydrothermal / Gas Basin"),
        AMPHIBOLITE_PEGMATITE("AMPHIBOLITE", "Amphibolite & Deep Pegmatite"),
        GRANULITE_BASEMENT("GRANULITE_KOLA", "Granulite / Eclogite Basement");

        private final String shortLabel;
        private final String description;

        CrustalFacies(String shortLabel, String description) {
            this.shortLabel = shortLabel;
            this.description = description;
        }

        public String shortLabel() {
            return shortLabel;
        }

        public String description() {
            return description;
        }
    }

    /** Determine real metamorphic crustal facies from depth below sea level (metres) and temperature (°C). */
    public static CrustalFacies faciesAt(double depthMeters, double temperatureCelsius) {
        double d = Math.max(0.0, depthMeters);
        if (d >= 8_000.0 || temperatureCelsius >= 220.0) {
            return CrustalFacies.GRANULITE_BASEMENT;
        }
        if (d >= 4_000.0 || temperatureCelsius >= 120.0) {
            return CrustalFacies.AMPHIBOLITE_PEGMATITE;
        }
        if (d >= 1_000.0 || temperatureCelsius >= 45.0) {
            return CrustalFacies.HYDROTHERMAL_BASIN;
        }
        return CrustalFacies.UPPER_CRUST;
    }

    /**
     * Evaluate deterministic deep-crust geochemistry and whether {@code (wx, trueY, wz)} intersects
     * an in-situ concentrated mineral seam at real depth {@code depthMeters}.
     */
    public static DeepRockSample sampleAt(
            long worldSeed, int wx, int trueY, int wz, double depthMeters) {
        ChemModIntegration.PlanetaryInteriorSnapshot interior =
                ChemModIntegration.samplePlanetaryInterior(depthMeters);
        CrustalFacies facies = faciesAt(depthMeters, interior.temperatureCelsius());
        ChemModIntegration.MineralProvinceSnapshot province =
                ChemModIntegration.sampleMineralProvince(wx, trueY, wz, worldSeed);

        // Deterministic 3D mineral pocket check (16x8x16 cells) scaled by depth & tectonic activity
        long cellHash = mix64(worldSeed
                ^ ((wx >> 4) * 0x9E3779B97F4A7C15L)
                ^ ((trueY >> 3) * 0xBF58476D1CE4E5B9L)
                ^ ((wz >> 4) * 0x94D049BB133111EBL));
        int veinMod = switch (facies) {
            case GRANULITE_BASEMENT -> 6;     // Rich deep metamorphic/pegmatite seams at 8-12 km
            case AMPHIBOLITE_PEGMATITE -> 8;  // Pegmatite & sulfide lenses at 4-8 km
            case HYDROTHERMAL_BASIN -> 10;    // Hydrothermal/gas seams at 1-4 km
            case UPPER_CRUST -> 16;
        };
        boolean inMineralSeam = depthMeters >= 1_000.0 && (Math.abs(cellHash) % veinMod == 0L);

        String recommendedDepositBlockId;
        if (facies == CrustalFacies.HYDROTHERMAL_BASIN && (cellHash & 3L) == 0L) {
            recommendedDepositBlockId = "chemmod:natural_gas_pocket";
        } else {
            recommendedDepositBlockId = "chemmod:mineral_evaporite_deposit";
        }

        return new DeepRockSample(
                depthMeters, facies, interior.temperatureCelsius(), interior.pressureMPa(),
                province, inMineralSeam, recommendedDepositBlockId);
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public record DeepRockSample(
            double depthMeters,
            CrustalFacies facies,
            double temperatureCelsius,
            double pressureMPa,
            ChemModIntegration.MineralProvinceSnapshot province,
            boolean inMineralSeam,
            String depositBlockId) {
    }
}
