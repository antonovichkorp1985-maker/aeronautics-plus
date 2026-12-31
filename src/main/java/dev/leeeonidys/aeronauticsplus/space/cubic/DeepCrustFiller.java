package dev.leeeonidys.aeronauticsplus.space.cubic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Fills the empty deep-crust void left below TerraFirmaCraft's hardcoded {@code Y = -64} floor
 * inside Aeronautics Plus's expanded {@code [-1024 .. +1536]} Overworld.
 *
 * <p>Runs right after {@code ChunkStatusTasks.generateNoise} (before feature/ore decoration):
 * <ul>
 *   <li>Preserves TFC's own deepest metamorphic/igneous rock type at {@code Y = -64} (e.g. gneiss,
 *       basalt, granite, gabbro) down to {@code -512}, transitioning to deepslate crust below.</li>
 *   <li>Calls {@link LevelChunkSection#recalcBlockCounts()} on each filled section so uniform
 *       deep rock sections immediately compact into {@code CopyOnWriteSectionStatesMixin}'s
 *       zero-allocation shared pool.</li>
 *   <li>Embeds rare, regionally coherent Fundamental Science ore lenses
 *       ({@code chemmod:mineral_evaporite_deposit}, {@code chemmod:native_copper_ore},
 *       {@code chemmod:oil_shale_deposit}) when Fundamental Science is installed, so deep drilling
 *       to {@code -1000 m} yields authentic mineral deposits instead of barren stone.</li>
 * </ul></p>
 */
public final class DeepCrustFiller {
    private static final int TFC_FLOOR_Y = -64;
    private static final int BEDROCK_THICKNESS = 4;

    private static volatile boolean oreBlocksResolved = false;
    private static volatile BlockState[] deepOreStates = new BlockState[0];

    private DeepCrustFiller() {
    }

    public static ChunkAccess fillBelowTfcFloor(ServerLevel level, ChunkAccess chunk) {
        if (level == null || chunk == null || !level.dimension().equals(Level.OVERWORLD)) {
            return chunk;
        }
        int minY = chunk.getMinBuildHeight();
        if (minY >= TFC_FLOOR_Y) {
            return chunk;
        }

        // Only activate when Y = -64 is solid rock and Y = -65 is empty air (TFC's -64 cutoff)
        ChunkPos cp = chunk.getPos();
        int midX = cp.getMinBlockX() + 8;
        int midZ = cp.getMinBlockZ() + 8;
        BlockState floorState = chunk.getBlockState(new BlockPos(midX, TFC_FLOOR_Y, midZ));
        BlockState belowState = chunk.getBlockState(new BlockPos(midX, TFC_FLOOR_Y - 1, midZ));
        if (floorState.isAir() || !belowState.isAir()) {
            return chunk;
        }

        BlockState upperDeepRock = isValidHostRock(floorState)
                ? floorState
                : Blocks.DEEPSLATE.defaultBlockState();
        BlockState lowerDeepRock = Blocks.DEEPSLATE.defaultBlockState();
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();

        int minSecY = chunk.getMinSection();
        int tfcFloorSecY = TFC_FLOOR_Y >> 4; // -4

        // Fill every empty section strictly below TFC's -64 floor (section Y = minSecY .. -5)
        for (int secY = minSecY; secY < tfcFloorSecY; secY++) {
            int idx = chunk.getSectionIndexFromSectionY(secY);
            LevelChunkSection section = chunk.getSection(idx);
            if (!section.hasOnlyAir()) {
                continue;
            }
            int baseBlockY = secY << 4;
            BlockState rock = (baseBlockY < -512) ? lowerDeepRock : upperDeepRock;

            if (secY == minSecY) {
                // Bottom section: keep 4-block bedrock floor at minY .. minY+3, rock above
                for (int ly = 0; ly < 16; ly++) {
                    BlockState fill = (ly < BEDROCK_THICKNESS) ? bedrock : rock;
                    for (int lz = 0; lz < 16; lz++) {
                        for (int lx = 0; lx < 16; lx++) {
                            section.setBlockState(lx, ly, lz, fill, false);
                        }
                    }
                }
            } else {
                for (int ly = 0; ly < 16; ly++) {
                    for (int lz = 0; lz < 16; lz++) {
                        for (int lx = 0; lx < 16; lx++) {
                            section.setBlockState(lx, ly, lz, rock, false);
                        }
                    }
                }
            }
            // Immediately triggers CopyOnWriteSectionStatesMixin uniform solid compaction (~0 bytes RAM!)
            section.recalcBlockCounts();
        }

        // Embed rare, concentrated Fundamental Science ore lenses in deep crust (-96 .. -960)
        placeDeepOreLenses(level.getSeed(), chunk, minY);
        return chunk;
    }

    private static boolean isValidHostRock(BlockState state) {
        return !state.isAir()
                && !state.is(Blocks.BEDROCK)
                && !state.is(Blocks.LAVA)
                && !state.is(Blocks.WATER)
                && state.getFluidState().isEmpty();
    }

    private static void placeDeepOreLenses(long seed, ChunkAccess chunk, int minY) {
        BlockState[] ores = resolveDeepOreStates();
        if (ores.length == 0) {
            return;
        }
        ChunkPos cp = chunk.getPos();
        // ~1 in 12 chunks hosts a concentrated deep hydrothermal ore seam (preserves COW compaction on the other 11!)
        long h = mix64(seed ^ (cp.x * 0x9E3779B97F4A7C15L) ^ (cp.z * 0xBF58476D1CE4E5B9L));
        if ((h & 15L) != 0L) {
            return;
        }
        int depthBands = Math.max(1, (TFC_FLOOR_Y - 48 - (minY + 32)) / 128);
        int band = (int) (Math.abs(h >>> 16) % depthBands);
        int centerY = (TFC_FLOOR_Y - 64) - band * 128 - (int) ((h >>> 24) & 63L);
        if (centerY <= minY + 16 || centerY >= TFC_FLOOR_Y - 24) {
            return;
        }

        BlockState oreState = ores[(int) (Math.abs(h >>> 32) % ores.length)];
        int cx = 4 + (int) ((h >>> 40) & 7L);
        int cz = 4 + (int) ((h >>> 44) & 7L);
        int rx = 3 + (int) ((h >>> 48) & 3L);
        int ry = 2 + (int) ((h >>> 50) & 1L);
        int rz = 3 + (int) ((h >>> 52) & 3L);

        int secY = centerY >> 4;
        if (secY <= chunk.getMinSection() || secY >= (TFC_FLOOR_Y >> 4)) {
            return;
        }
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(secY));
        int localCy = centerY & 15;
        for (int dx = -rx; dx <= rx; dx++) {
            int lx = cx + dx;
            if (lx < 0 || lx > 15) continue;
            double nx = (double) dx / rx;
            for (int dz = -rz; dz <= rz; dz++) {
                int lz = cz + dz;
                if (lz < 0 || lz > 15) continue;
                double nz = (double) dz / rz;
                for (int dy = -ry; dy <= ry; dy++) {
                    int ly = localCy + dy;
                    if (ly < 0 || ly > 15) continue;
                    double ny = (double) dy / ry;
                    if (nx * nx + ny * ny + nz * nz <= 1.0) {
                        section.setBlockState(lx, ly, lz, oreState, false);
                    }
                }
            }
        }
        section.recalcBlockCounts();
    }

    private static BlockState[] resolveDeepOreStates() {
        if (oreBlocksResolved) {
            return deepOreStates;
        }
        oreBlocksResolved = true;
        String[] ids = {
                "chemmod:mineral_evaporite_deposit",
                "chemmod:native_copper_ore",
                "chemmod:oil_shale_deposit"
        };
        java.util.List<BlockState> found = new java.util.ArrayList<>(ids.length);
        for (String id : ids) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl != null) {
                BuiltInRegistries.BLOCK.getOptional(rl)
                        .filter(b -> b != Blocks.AIR)
                        .map(Block::defaultBlockState)
                        .ifPresent(found::add);
            }
        }
        deepOreStates = found.toArray(new BlockState[0]);
        return deepOreStates;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
