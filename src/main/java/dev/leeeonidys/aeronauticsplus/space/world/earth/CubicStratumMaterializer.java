package dev.leeeonidys.aeronauticsplus.space.world.earth;

import dev.leeeonidys.aeronauticsplus.space.cubic.CubePos;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicEarthTerrainGenerator;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicRegionDiskCache;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicSection;
import dev.leeeonidys.aeronauticsplus.space.cubic.CubicWorldStorage;
import dev.leeeonidys.aeronauticsplus.space.cubic.VerticalStrataMapper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/**
 * Materializes a bounded vertical window of 16×16×16 {@link CubicSection}s into live Minecraft
 * blocks when the player is in a non-zero vertical stratum (e.g., Mount Everest {@code +8 849 m}
 * in stratum +9 or Mariana Trench {@code -11 034 m} in stratum -11).
 *
 * <p>Stratum 0 leaves the normal TFC / Overworld terrain completely untouched. In non-zero
 * strata, only cubes within {@code ±HORIZONTAL_CHUNK_RADIUS} and {@code ±VERTICAL_CUBE_RADIUS}
 * around the player's local Y are materialized so live blocks exist at any 32-bit altitude
 * without 12-bit {@code BlockPos.asLong()} overflow or column RAM explosion.</p>
 */
public final class CubicStratumMaterializer {
    public static final int HORIZONTAL_CHUNK_RADIUS = 2; // 5x5 chunks = 80x80 m walkable pad around player
    public static final int VERTICAL_CUBE_RADIUS = 3;    // ±48 m vertical band (7 cubes tall)

    private CubicStratumMaterializer() {
    }

    /**
     * Materialize 3D cubes for {@code targetStratum} around {@code (centerX, targetLocalY, centerZ)}
     * into live {@link ServerLevel} blocks. Returns the number of modified blocks.
     */
    public static int materializeAround(
            ServerLevel level,
            int centerX,
            int targetLocalY,
            int centerZ,
            int targetStratum,
            CubicWorldStorage storage,
            CubicRegionDiskCache diskCache) {
        if (targetStratum == 0) {
            // Stratum 0 is native Overworld / TFC terrain — do not overwrite it!
            return 0;
        }
        int minBuild = level.getMinBuildHeight() + 1;
        int maxBuild = level.getMaxBuildHeight() - 2;
        int centerCx = centerX >> 4;
        int centerCz = centerZ >> 4;
        int centerLocalCy = targetLocalY >> 4;
        int stratumOffsetY = VerticalStrataMapper.stratumOffsetY(targetStratum);
        long seed = level.getSeed();
        String dimId = level.dimension().location().toString();

        BlockPos.MutableBlockPos mPos = new BlockPos.MutableBlockPos();
        int changed = 0;

        for (int dz = -HORIZONTAL_CHUNK_RADIUS; dz <= HORIZONTAL_CHUNK_RADIUS; dz++) {
            int cx = 0;
            int cz = centerCz + dz;
            for (int dx = -HORIZONTAL_CHUNK_RADIUS; dx <= HORIZONTAL_CHUNK_RADIUS; dx++) {
                cx = centerCx + dx;
                int baseX = cx << 4;
                int baseZ = cz << 4;

                for (int dy = -VERTICAL_CUBE_RADIUS; dy <= VERTICAL_CUBE_RADIUS; dy++) {
                    int localCy = centerLocalCy + dy;
                    int localBaseY = localCy << 4;
                    if (localBaseY + 15 < minBuild || localBaseY > maxBuild) {
                        continue;
                    }
                    int trueCy = (localBaseY + stratumOffsetY) >> 4;
                    CubePos trueCubePos = new CubePos(cx, trueCy, cz);

                    CubicSection sec = storage.getOrGenerate(trueCubePos, p -> {
                        if (diskCache != null) {
                            Optional<CubicSection> hit = diskCache.get(dimId, p);
                            if (hit.isPresent()) {
                                return hit.get();
                            }
                        }
                        return CubicEarthTerrainGenerator.generateCube(seed, p);
                    });

                    // Fast-path: if cube is uniform air and chunk section is already air, skip quickly
                    for (int ly = 0; ly < CubePos.CUBE_SIZE; ly++) {
                        int wy = localBaseY + ly;
                        if (wy < minBuild || wy > maxBuild) {
                            continue;
                        }
                        for (int lz = 0; lz < CubePos.CUBE_SIZE; lz++) {
                            int wz = baseZ + lz;
                            for (int lx = 0; lx < CubePos.CUBE_SIZE; lx++) {
                                BlockState desired = blockStateOf(sec.get(lx, ly, lz));
                                mPos.set(baseX + lx, wy, wz);
                                if (!level.getBlockState(mPos).equals(desired)) {
                                    level.setBlock(mPos, desired, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                                    changed++;
                                }
                            }
                        }
                    }
                }
            }
        }
        return changed;
    }

    public static BlockState blockStateOf(byte material) {
        return switch (material) {
            case CubicSection.MAT_AIR -> Blocks.AIR.defaultBlockState();
            case CubicSection.MAT_WATER -> Blocks.WATER.defaultBlockState();
            case CubicSection.MAT_DEEPSLATE -> Blocks.DEEPSLATE.defaultBlockState();
            case CubicSection.MAT_DIRT -> Blocks.DIRT.defaultBlockState();
            case CubicSection.MAT_GRASS -> Blocks.GRASS_BLOCK.defaultBlockState();
            case CubicSection.MAT_SAND -> Blocks.SAND.defaultBlockState();
            case CubicSection.MAT_SNOW -> Blocks.SNOW_BLOCK.defaultBlockState();
            case CubicSection.MAT_ICE -> Blocks.ICE.defaultBlockState();
            default -> Blocks.STONE.defaultBlockState();
        };
    }
}
