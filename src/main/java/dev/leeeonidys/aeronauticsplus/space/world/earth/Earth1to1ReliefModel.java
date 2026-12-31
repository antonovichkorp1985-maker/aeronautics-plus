package dev.leeeonidys.aeronauticsplus.space.world.earth;

import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;

/**
 * First-principles 1:1 planetary relief and bathymetry model parameterized by any planet's
 * physical properties (radius, surface gravity, crustal/mantle densities, ocean presence,
 * and atmospheric lapse rate) — zero hardcoded planet maps or biome tables.
 *
 * <p>When Fundamental Science (ChemMod) is installed, tectonic plates, crust type, and
 * convergent/divergent boundaries are queried directly from ChemMod's
 * {@code TectonicPlateEngine.sampleTectonics} so 1:1 mountains, subduction trenches, and
 * rift valleys align directly with ChemMod's live earthquakes, volcanoes, and ore provinces.
 * When standalone, a matching deterministic Voronoi plate model is used as fallback.</p>
 */
public final class Earth1to1ReliefModel {
    /** Physical parameter spec for generating any rocky/oceanic planet at 1:1 scale. */
    public record PlanetaryReliefSpec(
            double equatorialRadiusMeters,
            double surfaceGravityMPerS2,
            double mantleDensityKgPerM3,
            double continentalCrustDensityKgPerM3,
            double oceanicCrustDensityKgPerM3,
            double oceanDensityKgPerM3,
            boolean hasOcean,
            double seaLevelMeters,
            double equatorialSeaTempK,
            double poleTempDropK,
            double lapseRateKPerM) {
        public static final PlanetaryReliefSpec EARTH = new PlanetaryReliefSpec(
                6_378_137.0, 9.80665, 3_300.0, 2_720.0, 2_980.0, 1_025.0,
                true, 0.0, 301.0, 48.0, 0.0065);

        public double equatorialCircumferenceMeters() {
            return 2.0 * Math.PI * equatorialRadiusMeters;
        }

        public double halfCircumferenceMeters() {
            return equatorialCircumferenceMeters() * 0.5;
        }

        public double quarterCircumferenceMeters() {
            return equatorialCircumferenceMeters() * 0.25;
        }

        /** Gravity scaling of maximum topographic relief: lower g supports taller mountains (h_max ∝ 1/g). */
        public double gravityReliefScale() {
            return 9.80665 / Math.max(0.5, surfaceGravityMPerS2);
        }
    }
    /** WGS84 equatorial radius of Earth (m). */
    public static final double EARTH_RADIUS_M = 6_378_137.0;
    /** Equatorial circumference 2 * pi * R_eq (m) ≈ 40 075 017 m. */
    public static final double EQUATORIAL_CIRCUMFERENCE_M = 2.0 * Math.PI * EARTH_RADIUS_M;
    /** Half-circumference (meridian wrap X in [-HALF_CIRC, +HALF_CIRC]). */
    public static final double HALF_CIRCUMFERENCE_M = EQUATORIAL_CIRCUMFERENCE_M * 0.5;
    /** Pole-to-equator distance pi * R_earth / 2 (m). */
    public static final double QUARTER_CIRCUMFERENCE_M = EQUATORIAL_CIRCUMFERENCE_M * 0.25;

    /** Physical sea level in true 1:1 metres. */
    public static final double SEA_LEVEL_M = 0.0;
    /** Deepest subduction trench bound (Challenger Deep / Mariana Trench, m). */
    public static final double MIN_TRENCH_ELEVATION_M = -11_034.0;
    /** Highest continental orogenic peak bound (Mount Everest, m). */
    public static final double MAX_PEAK_ELEVATION_M = 8_849.0;

    // Crust & mantle densities for Airy isostasy (kg/m³)
    private static final double RHO_MANTLE = 3_300.0;
    private static final double RHO_CONTINENTAL_CRUST = 2_720.0;
    private static final double RHO_OCEANIC_CRUST = 2_980.0;
    private static final double RHO_SEAWATER = 1_025.0;

    /** Characteristic tectonic plate cell scale (m): ~3 200 km average plate diameter. */
    private static final double PLATE_CELL_M = 3_200_000.0;

    /** Environmental temperature lapse rate in troposphere (K/m). */
    private static final double LAPSE_RATE_K_PER_M = 0.0065;

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;
    private static final double INV_2_53 = 0x1.0p-53;

    private Earth1to1ReliefModel() {
    }

    /**
     * Sample physical 1:1 Earth relief using {@link PlanetaryReliefSpec#EARTH}.
     */
    public static EarthSample sample(long seed, double x, double z) {
        return sample(PlanetaryReliefSpec.EARTH, seed, x, z);
    }

    /**
     * Sample physical 1:1 planetary relief, crust type, temperature, and optical RGB reflectance
     * for any {@link PlanetaryReliefSpec} at horizontal coordinates {@code (x, z)} in metres.
     */
    public static EarthSample sample(PlanetaryReliefSpec spec, long seed, double x, double z) {
        // Wrap east-west longitude seamlessly at the planet's 1:1 equatorial circumference
        double halfCirc = spec.halfCircumferenceMeters();
        double fullCirc = spec.equatorialCircumferenceMeters();
        double quarterCirc = spec.quarterCircumferenceMeters();
        double shifted = x + halfCirc;
        double wx = (shifted - Math.floor(shifted / fullCirc) * fullCirc) - halfCirc;
        double wz = Math.max(-quarterCirc, Math.min(quarterCirc, z));
        double latRad = (wz / quarterCirc) * (Math.PI * 0.5);
        double absLat = Math.abs(latRad);

        // Prefer ChemMod's TectonicPlateEngine when installed so relief aligns with ChemMod plates/faults
        ChemModIntegration.TectonicPlateSnapshot chemPlate = ChemModIntegration.sampleTectonicPlate(seed, wx, wz);
        PlateQuery plate;
        double orogenScaleM;
        double trenchScaleM;
        if (chemPlate != null) {
            double crustThick = chemPlate.continentalCrust() ? 35_000.0 : 7_000.0;
            // Normalize ChemMod's cm/year relative convergence (~-10..+10 cm/yr) into [-1, +1]
            double normConv = Math.max(-1.0, Math.min(1.0, chemPlate.relativeConvergenceCmPerYear() / 8.0));
            boolean neighborCont = chemPlate.continentalCrust() && "CONVERGENT_SUBDUCTION".equals(chemPlate.boundaryType());
            plate = new PlateQuery(chemPlate.continentalCrust(), neighborCont, crustThick,
                    chemPlate.distanceToBoundaryBlocks(), normConv);
            // ChemMod plate cell is ~32.8 km -> scale boundary envelope proportionally
            orogenScaleM = 5_500.0;
            trenchScaleM = 2_400.0;
        } else {
            // Standalone fallback Voronoi tectonic plates
            double warpX = wx + 280_000.0 * fbm(seed ^ 0x1111L, wx * 7.5e-7, wz * 7.5e-7, 3);
            double warpZ = wz + 280_000.0 * fbm(seed ^ 0x2222L, wx * 7.5e-7 + 19.3, wz * 7.5e-7 - 7.1, 3);
            plate = queryTectonicPlates(seed, warpX, warpZ);
            orogenScaleM = 420_000.0;
            trenchScaleM = 55_000.0;
        }

        double gScale = spec.gravityReliefScale();
        // 1. Airy isostatic baseline elevation from the planet's own crust & mantle densities
        double baselineElev = airyIsostaticElevation(spec, plate.isContinental, plate.crustThicknessM) * gScale;

        // 2. Boundary interaction: convergent (orogeny / subduction trench) vs divergent (mid-ocean ridge)
        double boundaryDistanceM = plate.boundaryDistanceM;
        double convergence = plate.convergenceRate; // >0 colliding, <0 diverging

        double tectonicDeltaM = 0.0;
        if (convergence > 0.05) {
            if (plate.isContinental && plate.neighborIsContinental) {
                double orogenEnvelope = Math.exp(-Math.pow(boundaryDistanceM / orogenScaleM, 1.6));
                double ridged = ridgedFbm(seed ^ 0x3333L, wx * 1.4e-5, wz * 1.4e-5, 5);
                double fineRidge = ridgedFbm(seed ^ 0x4444L, wx * 1.1e-4, wz * 1.1e-4, 4);
                double peakFactor = Math.pow(ridged, 1.45) * (0.72 + 0.28 * fineRidge);
                tectonicDeltaM += convergence * orogenEnvelope * peakFactor * 8_600.0 * gScale;
            } else if (!plate.isContinental) {
                double trenchEnvelope = Math.exp(-Math.pow(boundaryDistanceM / trenchScaleM, 2.0));
                double trenchVariation = 0.65 + 0.35 * clamp01(0.5 + 0.5 * fbm(seed ^ 0x5555L, wx * 4.0e-6, wz * 4.0e-6, 3));
                tectonicDeltaM -= convergence * trenchEnvelope * trenchVariation * 6_800.0 * gScale;
            } else {
                double arcEnvelope = Math.exp(-Math.pow(boundaryDistanceM / (orogenScaleM * 0.65), 2.0));
                double ridged = ridgedFbm(seed ^ 0x6666L, wx * 1.8e-5, wz * 1.8e-5, 5);
                tectonicDeltaM += convergence * arcEnvelope * Math.pow(ridged, 1.3) * 6_200.0 * gScale;
            }
        } else if (convergence < -0.05) {
            double divergence = -convergence;
            if (!plate.isContinental) {
                double ridgeEnvelope = Math.exp(-boundaryDistanceM / (orogenScaleM * 0.85));
                double axialRift = -450.0 * Math.exp(-Math.pow(boundaryDistanceM / (trenchScaleM * 0.4), 2.0));
                tectonicDeltaM += divergence * (2_400.0 * ridgeEnvelope + axialRift) * gScale;
            } else {
                double riftProfile = Math.exp(-Math.pow(boundaryDistanceM / (trenchScaleM * 2.0), 2.0));
                tectonicDeltaM -= divergence * riftProfile * 1_600.0 * gScale;
            }
        }

        // 3. Multi-scale fractal continental & seafloor micro-relief
        double macroNoise = fbm(seed ^ 0x7777L, wx * 3.5e-6, wz * 3.5e-6, 4);
        double mesoNoise = fbm(seed ^ 0x8888L, wx * 4.5e-5, wz * 4.5e-5, 4);
        double microNoise = fbm(seed ^ 0x9999L, wx * 5.0e-4, wz * 5.0e-4, 3);
        double detailM = (plate.isContinental
                ? 480.0 * macroNoise + 140.0 * mesoNoise + 24.0 * microNoise
                : 420.0 * macroNoise + 110.0 * mesoNoise + 18.0 * microNoise) * gScale;

        double minBound = MIN_TRENCH_ELEVATION_M * gScale;
        double maxBound = MAX_PEAK_ELEVATION_M * gScale;
        double rawElevation = spec.seaLevelMeters() + baselineElev + tectonicDeltaM + detailM;
        double elevationM = Math.max(minBound, Math.min(maxBound, rawElevation));

        // 4. Physical surface temperature (K) from latitude solar insolation + altitude lapse rate
        double seaLevelTempK = spec.equatorialSeaTempK() - spec.poleTempDropK() * Math.pow(Math.sin(absLat), 1.65);
        double altitudeAboveSea = Math.max(0.0, elevationM - spec.seaLevelMeters());
        double surfaceTempK = seaLevelTempK - spec.lapseRateKPerM() * altitudeAboveSea;

        // 5. Optical surface reflectance RGB & material classification (purely from temperature, moisture & ocean physics)
        boolean submerged = spec.hasOcean() && elevationM < spec.seaLevelMeters();
        double hadleyDry = Math.exp(-Math.pow((Math.toDegrees(absLat) - 27.0) / 10.0, 2.0));
        double moisture = spec.hasOcean()
                ? clamp01(0.55 + 0.45 * fbm(seed ^ 0xAAAAL, wx * 2.2e-6, wz * 2.2e-6, 4) - 0.50 * hadleyDry)
                : 0.05;
        float r, g, b;
        SurfaceMaterial material;
        if (submerged) {
            double depthM = spec.seaLevelMeters() - elevationM;
            double depthFrac = clamp01(depthM / (5_500.0 * gScale));
            if (surfaceTempK < 271.5) {
                // Polar sea ice (saline freezing point ~271.5 K)
                r = 0.84f;
                g = 0.90f;
                b = 0.96f;
                material = SurfaceMaterial.ICE;
            } else {
                // Beer-Lambert ocean bathymetry colour (shallow shelf -> deep abyssal blue)
                r = (float) lerp(0.11, 0.02, depthFrac);
                g = (float) lerp(0.42, 0.09, depthFrac);
                b = (float) lerp(0.62, 0.24, depthFrac);
                material = SurfaceMaterial.OCEAN_WATER;
            }
        } else if (surfaceTempK < 273.15 && moisture > 0.12) {
            // Glacial snow / ice cap strictly from freezing temperature & atmospheric moisture
            r = 0.91f;
            g = 0.93f;
            b = 0.97f;
            material = SurfaceMaterial.SNOW_ICE;
        } else if (surfaceTempK < 279.0 || !spec.hasOcean()) {
            // Exposed high-alpine / cold barren rock above thermal timberline (or dry rocky planet)
            double t = clamp01((279.0 - surfaceTempK) / 10.0);
            r = (float) lerp(0.42, 0.64, t);
            g = (float) lerp(0.40, 0.62, t);
            b = (float) lerp(0.39, 0.64, t);
            material = SurfaceMaterial.ALPINE_ROCK;
        } else {
            if (moisture < 0.28) {
                // Desert / arid steppe
                r = 0.74f;
                g = 0.64f;
                b = 0.43f;
                material = SurfaceMaterial.SAND_DESERT;
            } else if (altitudeAboveSea < 12.0 && Math.abs(microNoise) < 0.35) {
                // Coastal beach / sediment
                r = 0.76f;
                g = 0.71f;
                b = 0.52f;
                material = SurfaceMaterial.COASTAL_SAND;
            } else {
                // Vegetated lowland / forest / tundra gradient
                double tempNorm = clamp01((surfaceTempK - 273.15) / 28.0);
                r = (float) lerp(0.34, 0.20, moisture * tempNorm);
                g = (float) lerp(0.42, 0.52, moisture);
                b = (float) lerp(0.24, 0.19, tempNorm);
                material = SurfaceMaterial.GRASS_SOIL;
            }
        }

        return new EarthSample(elevationM, surfaceTempK, r, g, b, submerged, plate.isContinental, material);
    }

    /**
     * Wrap horizontal east-west coordinate into {@code [-HALF_CIRCUMFERENCE_M, +HALF_CIRCUMFERENCE_M)}.
     */
    public static double wrapLongitude(double x) {
        double shifted = x + HALF_CIRCUMFERENCE_M;
        double mod = shifted - Math.floor(shifted / EQUATORIAL_CIRCUMFERENCE_M) * EQUATORIAL_CIRCUMFERENCE_M;
        return mod - HALF_CIRCUMFERENCE_M;
    }

    /**
     * Airy isostatic equilibrium elevation (m) relative to sea level using Earth reference densities.
     */
    public static double airyIsostaticElevation(boolean isContinental, double crustThicknessM) {
        return airyIsostaticElevation(PlanetaryReliefSpec.EARTH, isContinental, crustThicknessM);
    }

    /**
     * Airy isostatic equilibrium elevation (m) computed directly from {@code spec}'s mantle,
     * crustal, and ocean densities.
     */
    public static double airyIsostaticElevation(
            PlanetaryReliefSpec spec, boolean isContinental, double crustThicknessM) {
        double rhoM = Math.max(100.0, spec.mantleDensityKgPerM3());
        if (isContinental) {
            double buoyancy = (rhoM - spec.continentalCrustDensityKgPerM3()) / rhoM;
            return (crustThicknessM - 32_000.0) * buoyancy + 320.0;
        }
        double rhoOcean = spec.hasOcean() ? spec.oceanDensityKgPerM3() : 0.0;
        double denom = Math.max(100.0, rhoM - rhoOcean);
        double buoyancy = (rhoM - spec.oceanicCrustDensityKgPerM3()) / denom;
        return -4_300.0 + (crustThicknessM - 7_000.0) * buoyancy;
    }

    private static PlateQuery queryTectonicPlates(long seed, double x, double z) {
        double gx = x / PLATE_CELL_M;
        double gz = z / PLATE_CELL_M;
        int ix = (int) Math.floor(gx);
        int iz = (int) Math.floor(gz);

        double bestDist2 = Double.POSITIVE_INFINITY;
        double secondDist2 = Double.POSITIVE_INFINITY;
        int bestIx = ix, bestIz = iz;
        int secondIx = ix, secondIz = iz;
        double bestPx = x, bestPz = z;
        double secondPx = x, secondPz = z;

        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int cx = ix + dx;
                int cz = iz + dz;
                double jx = (cx + 0.15 + 0.70 * hash01(seed ^ 0x101L, cx, cz)) * PLATE_CELL_M;
                double jz = (cz + 0.15 + 0.70 * hash01(seed ^ 0x202L, cx, cz)) * PLATE_CELL_M;
                double ddx = x - jx;
                double ddz = z - jz;
                double d2 = ddx * ddx + ddz * ddz;
                if (d2 < bestDist2) {
                    secondDist2 = bestDist2;
                    secondIx = bestIx;
                    secondIz = bestIz;
                    secondPx = bestPx;
                    secondPz = bestPz;

                    bestDist2 = d2;
                    bestIx = cx;
                    bestIz = cz;
                    bestPx = jx;
                    bestPz = jz;
                } else if (d2 < secondDist2) {
                    secondDist2 = d2;
                    secondIx = cx;
                    secondIz = cz;
                    secondPx = jx;
                    secondPz = jz;
                }
            }
        }

        boolean p1Cont = hash01(seed ^ 0x303L, bestIx, bestIz) < 0.34; // ~34% continental surface area like Earth
        boolean p2Cont = hash01(seed ^ 0x303L, secondIx, secondIz) < 0.34;

        double p1Thick = p1Cont
                ? 31_000.0 + 11_000.0 * hash01(seed ^ 0x404L, bestIx, bestIz)
                : 5_500.0 + 3_000.0 * hash01(seed ^ 0x404L, bestIx, bestIz);

        // Plate drift velocity vectors (normalized [-1, 1])
        double a1 = hash01(seed ^ 0x505L, bestIx, bestIz) * Math.PI * 2.0;
        double a2 = hash01(seed ^ 0x505L, secondIx, secondIz) * Math.PI * 2.0;
        double v1x = Math.cos(a1), v1z = Math.sin(a1);
        double v2x = Math.cos(a2), v2z = Math.sin(a2);

        // Unit normal from plate 1 center toward plate 2 center
        double nx = secondPx - bestPx;
        double nz = secondPz - bestPz;
        double sep = Math.hypot(nx, nz);
        double boundaryDistM;
        double convergence;
        if (sep > 1.0) {
            nx /= sep;
            nz /= sep;
            // Perpendicular distance to Voronoi bisector
            double midX = 0.5 * (bestPx + secondPx);
            double midZ = 0.5 * (bestPz + secondPz);
            boundaryDistM = Math.abs((midX - x) * nx + (midZ - z) * nz);
            // Relative velocity along normal: >0 means plates move toward each other
            convergence = ((v1x - v2x) * nx + (v1z - v2z) * nz) * 0.5;
        } else {
            boundaryDistM = PLATE_CELL_M;
            convergence = 0.0;
        }

        return new PlateQuery(p1Cont, p2Cont, p1Thick, boundaryDistM, convergence);
    }

    private record PlateQuery(
            boolean isContinental,
            boolean neighborIsContinental,
            double crustThicknessM,
            double boundaryDistanceM,
            double convergenceRate) {
    }

    public enum SurfaceMaterial {
        OCEAN_WATER,
        ICE,
        SNOW_ICE,
        ALPINE_ROCK,
        SAND_DESERT,
        COASTAL_SAND,
        GRASS_SOIL
    }

    public record EarthSample(
            double elevationMeters,
            double surfaceTempKelvin,
            float red,
            float green,
            float blue,
            boolean submerged,
            boolean continentalCrust,
            SurfaceMaterial material) {
    }

    private static double ridgedFbm(long seed, double x, double z, int octaves) {
        double sum = 0.0;
        double amp = 0.55;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            double n = 1.0 - Math.abs(valueNoise(seed + i * 7919L, x * freq, z * freq));
            sum += amp * n * n;
            norm += amp;
            amp *= 0.5;
            freq *= 2.07;
        }
        return sum / Math.max(1e-9, norm);
    }

    private static double fbm(long seed, double x, double z, int octaves) {
        double sum = 0.0;
        double amp = 0.5;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * valueNoise(seed + i * 104729L, x * freq, z * freq);
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        return sum / Math.max(1e-9, norm);
    }

    private static double valueNoise(long seed, double x, double z) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = smoothstep(x - x0);
        double fz = smoothstep(z - z0);
        double v00 = hashSigned(seed, x0, z0);
        double v10 = hashSigned(seed, x0 + 1, z0);
        double v01 = hashSigned(seed, x0, z0 + 1);
        double v11 = hashSigned(seed, x0 + 1, z0 + 1);
        return lerp(lerp(v00, v10, fx), lerp(v01, v11, fx), fz);
    }

    private static double hash01(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xBF58476D1CE4E5B9L);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h = h ^ (h >>> 31);
        return ((h >>> 11) * INV_2_53);
    }

    private static double hashSigned(long seed, int x, int z) {
        return hash01(seed, x, z) * 2.0 - 1.0;
    }

    private static double smoothstep(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}
