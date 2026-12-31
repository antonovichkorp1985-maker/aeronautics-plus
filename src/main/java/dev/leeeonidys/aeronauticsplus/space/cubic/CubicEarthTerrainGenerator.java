package dev.leeeonidys.aeronauticsplus.space.cubic;

import dev.leeeonidys.aeronauticsplus.space.world.earth.Earth1to1ReliefModel;

/**
 * Pure-function 3D cubic chunk generator for the 1:1 Earth model.
 *
 * <p>Generates any {@link CubePos} at any altitude ({@code -11 034 m} Mariana Trench to
 * {@code +8 849 m} Mount Everest to {@code +100 000+ m} space). Cubes completely above the
 * highest surface in their 16×16 footprint return {@code UNIFORM AIR} in O(1) with zero
 * voxel array allocation; cubes deep underground return {@code UNIFORM DEEPSLATE}; cubes
 * deep inside the ocean column return {@code UNIFORM WATER}.</p>
 */
public final class CubicEarthTerrainGenerator {
    private CubicEarthTerrainGenerator() {
    }

    public static CubicSection generateCube(long seed, CubePos pos) {
        return generateCube(Earth1to1ReliefModel.PlanetaryReliefSpec.EARTH, seed, pos);
    }

    public static CubicSection generateCube(
            Earth1to1ReliefModel.PlanetaryReliefSpec spec, long seed, CubePos pos) {
        int baseX = pos.minBlockX();
        int baseY = pos.minBlockY();
        int baseZ = pos.minBlockZ();
        int maxY = pos.maxBlockY();

        double gScale = spec.gravityReliefScale();
        int maxPossibleY = (int) Math.ceil(spec.seaLevelMeters() + Earth1to1ReliefModel.MAX_PEAK_ELEVATION_M * gScale) + 1;
        int minPossibleY = (int) Math.floor(spec.seaLevelMeters() + Earth1to1ReliefModel.MIN_TRENCH_ELEVATION_M * gScale) - 16;

        // Fast-path: above highest possible planetary peak -> instant uniform air without sampling noise
        if (baseY > maxPossibleY) {
            return CubicSection.uniform(pos, CubicSection.MAT_AIR);
        }
        // Fast-path: below deepest possible subduction trench -> instant uniform deepslate
        if (maxY < minPossibleY) {
            return CubicSection.uniform(pos, CubicSection.MAT_DEEPSLATE);
        }

        // Sample the 16x16 surface column heights & materials once per cube
        int[] surfaceY = new int[256];
        Earth1to1ReliefModel.SurfaceMaterial[] mats = new Earth1to1ReliefModel.SurfaceMaterial[256];
        int minSurf = Integer.MAX_VALUE;
        int maxSurf = Integer.MIN_VALUE;

        for (int lz = 0; lz < CubePos.CUBE_SIZE; lz++) {
            for (int lx = 0; lx < CubePos.CUBE_SIZE; lx++) {
                Earth1to1ReliefModel.EarthSample s = Earth1to1ReliefModel.sample(spec, seed, baseX + lx, baseZ + lz);
                int sy = (int) Math.floor(s.elevationMeters());
                int idx = (lz << 4) | lx;
                surfaceY[idx] = sy;
                mats[idx] = s.material();
                if (sy < minSurf) minSurf = sy;
                if (sy > maxSurf) maxSurf = sy;
            }
        }

        int seaY = (int) Math.floor(spec.seaLevelMeters());
        int topLiquidOrSurf = spec.hasOcean() ? Math.max(maxSurf, seaY) : maxSurf;

        // Entire cube above both surface and sea level -> uniform air
        if (baseY > topLiquidOrSurf) {
            return CubicSection.uniform(pos, CubicSection.MAT_AIR);
        }
        // Entire cube strictly between seafloor and sea surface -> uniform water
        if (spec.hasOcean() && baseY > maxSurf && maxY < seaY) {
            return CubicSection.uniform(pos, CubicSection.MAT_WATER);
        }
        // Entire cube well below surface -> uniform stone or deepslate
        if (maxY < minSurf - 6) {
            byte rock = (maxY < seaY - 1_000) ? CubicSection.MAT_DEEPSLATE : CubicSection.MAT_STONE;
            return CubicSection.uniform(pos, rock);
        }

        // Boundary cube: populate exact 16x16x16 voxels
        byte[] voxels = new byte[CubePos.VOLUME];
        for (int lz = 0; lz < CubePos.CUBE_SIZE; lz++) {
            for (int lx = 0; lx < CubePos.CUBE_SIZE; lx++) {
                int colIdx = (lz << 4) | lx;
                int sy = surfaceY[colIdx];
                Earth1to1ReliefModel.SurfaceMaterial mat = mats[colIdx];

                for (int ly = 0; ly < CubePos.CUBE_SIZE; ly++) {
                    int wy = baseY + ly;
                    byte v;
                    if (wy > sy) {
                        if (spec.hasOcean() && wy <= seaY) {
                            v = (wy == seaY && mat == Earth1to1ReliefModel.SurfaceMaterial.ICE)
                                    ? CubicSection.MAT_ICE
                                    : CubicSection.MAT_WATER;
                        } else {
                            v = CubicSection.MAT_AIR;
                        }
                    } else if (wy == sy) {
                        v = switch (mat) {
                            case SNOW_ICE -> CubicSection.MAT_SNOW;
                            case ICE -> CubicSection.MAT_ICE;
                            case ALPINE_ROCK -> CubicSection.MAT_STONE;
                            case SAND_DESERT, COASTAL_SAND -> CubicSection.MAT_SAND;
                            case GRASS_SOIL -> CubicSection.MAT_GRASS;
                            case OCEAN_WATER -> CubicSection.MAT_SAND;
                        };
                    } else if (wy >= sy - 4) {
                        v = switch (mat) {
                            case SAND_DESERT, COASTAL_SAND, OCEAN_WATER -> CubicSection.MAT_SAND;
                            case GRASS_SOIL -> CubicSection.MAT_DIRT;
                            case SNOW_ICE, ICE, ALPINE_ROCK -> CubicSection.MAT_STONE;
                        };
                    } else {
                        v = (wy < seaY - 1_000) ? CubicSection.MAT_DEEPSLATE : CubicSection.MAT_STONE;
                    }
                    voxels[CubePos.localIndex(lx, ly, lz)] = v;
                }
            }
        }
        return CubicSection.fromArray(pos, voxels);
    }
}
