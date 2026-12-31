package dev.leeeonidys.aeronauticsplus.space.cubic;

import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;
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
 *   <li>Places geologically authentic Fundamental Science deposits driven by real tectonic plate
 *       boundaries ({@link ChemModIntegration#sampleTectonicPlate}) and geothermal temperature /
 *       lithostatic pressure ({@link ChemModIntegration#samplePlanetaryInterior}):
 *       <ul>
 *         <li>Hydrothermal/porphyry mineral veins along convergent subduction &amp; rift belts</li>
 *         <li>Hydrocarbon oil-window seams ({@code 60..120 °C} / continental basins)</li>
 *         <li>Deep pressurized natural gas pockets ({@code 120..200 °C} thermal cracking window)</li>
 *       </ul>
 *   </li>
 * </ul></p>
 */
public final class DeepCrustFiller {
    private static final int TFC_FLOOR_Y = -64;
    private static final int BEDROCK_THICKNESS = 4;

    private static volatile boolean oreBlocksResolved = false;
    private static volatile BlockState mineralEvaporiteState;
    private static volatile BlockState nativeCopperState;
    private static volatile BlockState oilShaleState;
    private static volatile BlockState naturalGasState;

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
            // Immediately compacts uniform rock sections into CopyOnWriteSectionStatesMixin (~0 bytes RAM!)
            section.recalcBlockCounts();
        }

        // Embed tectonically & thermally accurate Fundamental Science ore/hydrocarbon seams (-96 .. -960)
        placeGeologicalDeposits(level, chunk, minY, midX, midZ);
        return chunk;
    }

    /**
     * Removes unrealistic shallow vanilla/TFC lava lakes ({@code Y = -64 .. +16}) inside stable
     * intraplate crust where real geothermal temperature is only ~20–30 °C. Preserves magma/lava
     * only in active volcanic/subduction zones ({@code tectonicHazardIndex >= 0.70}).
     */
    public static ChunkAccess stripUnrealisticShallowLava(ServerLevel level, ChunkAccess chunk) {
        if (level == null || chunk == null || !level.dimension().equals(Level.OVERWORLD)) {
            return chunk;
        }
        if (chunk.getMinBuildHeight() >= TFC_FLOOR_Y) {
            return chunk;
        }
        ChunkPos cp = chunk.getPos();
        int midX = cp.getMinBlockX() + 8;
        int midZ = cp.getMinBlockZ() + 8;
        ChemModIntegration.TectonicPlateSnapshot plate =
                ChemModIntegration.sampleTectonicPlate(level.getSeed(), midX, midZ);
        if (plate != null && plate.tectonicHazardIndex() >= 0.70) {
            return chunk; // Active volcanic/subduction conduit: real shallow magma allowed
        }

        BlockState floorRock = chunk.getBlockState(new BlockPos(midX, TFC_FLOOR_Y, midZ));
        BlockState fallbackRock = isValidHostRock(floorRock) ? floorRock : Blocks.DEEPSLATE.defaultBlockState();
        BlockState caveAir = Blocks.CAVE_AIR.defaultBlockState();

        int minSec = Math.max(chunk.getMinSection(), TFC_FLOOR_Y >> 4); // -4
        int maxSec = Math.min(chunk.getMaxSection() - 1, 1);           // up to Y = +31
        for (int secY = minSec; secY <= maxSec; secY++) {
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(secY));
            if (section.hasOnlyAir() || !section.maybeHas(s -> s.is(Blocks.LAVA))) {
                continue;
            }
            int baseY = secY << 4;
            boolean changed = false;
            for (int ly = 0; ly < 16; ly++) {
                int wy = baseY + ly;
                BlockState replacement = (wy <= TFC_FLOOR_Y + 2) ? fallbackRock : caveAir;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (section.getBlockState(lx, ly, lz).is(Blocks.LAVA)) {
                            section.setBlockState(lx, ly, lz, replacement, false);
                            changed = true;
                        }
                    }
                }
            }
            if (changed) {
                section.recalcBlockCounts();
            }
        }
        return chunk;
    }

    /** Deterministic scan for the nearest tectonically placed deep crust deposits around {@code (startX, startZ)}. */
    public static java.util.List<String> findNearestDeepDeposits(
            ServerLevel level, int startX, int startZ, int radiusChunks, int maxResults) {
        resolveDeepOreStates();
        java.util.List<String> results = new java.util.ArrayList<>();
        int minY = level.getMinBuildHeight();
        if (minY >= TFC_FLOOR_Y) {
            return results;
        }
        int baseCx = startX >> 4;
        int baseCz = startZ >> 4;
        long seed = level.getSeed();

        for (int r = 0; r <= radiusChunks && results.size() < maxResults; r++) {
            for (int dx = -r; dx <= r && results.size() < maxResults; dx++) {
                for (int dz = -r; dz <= r && results.size() < maxResults; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int cx = baseCx + dx;
                    int cz = baseCz + dz;
                    int midX = (cx << 4) + 8;
                    int midZ = (cz << 4) + 8;
                    long h = mix64(seed ^ (cx * 0x9E3779B97F4A7C15L) ^ (cz * 0xBF58476D1CE4E5B9L));
                    ChemModIntegration.TectonicPlateSnapshot plate =
                            ChemModIntegration.sampleTectonicPlate(seed, midX, midZ);
                    boolean activeBelt = plate != null && (plate.tectonicHazardIndex() >= 0.30
                            || plate.boundaryType().contains("CONVERGENT")
                            || plate.boundaryType().contains("DIVERGENT"));
                    boolean continentalBasin = plate == null || plate.continentalCrust();
                    int rarityMask = activeBelt ? 7 : 23;
                    if ((Math.abs(h) % (rarityMask + 1L)) != 0L) {
                        continue;
                    }
                    int depthRange = Math.max(64, (TFC_FLOOR_Y - 32) - (minY + 32));
                    int centerY = (TFC_FLOOR_Y - 40) - (int) (Math.abs(h >>> 16) % depthRange);
                    if (centerY <= minY + 16 || centerY >= TFC_FLOOR_Y - 24) {
                        continue;
                    }
                    double depthM = Math.max(0.0, level.getSeaLevel() - centerY);
                    ChemModIntegration.PlanetaryInteriorSnapshot interior =
                            ChemModIntegration.samplePlanetaryInterior(depthM);
                    double localTempC = interior.temperatureCelsius() + (activeBelt ? 35.0 : 0.0);
                    BlockState deposit = selectGeologicalDeposit(activeBelt, continentalBasin, depthM, localTempC);
                    if (deposit == null) {
                        continue;
                    }
                    String blockName = BuiltInRegistries.BLOCK.getKey(deposit.getBlock()).getPath();
                    String setting = activeBelt ? "TECTONIC_BELT" : (continentalBasin ? "CONTINENTAL_BASIN" : "OCEANIC");
                    results.add(String.format(java.util.Locale.ROOT,
                            "%s @ (%d, %d, %d) [%s, T=%.1fC, P=%.1fMPa] | /tp @s %d %d %d",
                            blockName, midX, centerY, midZ, setting, localTempC, interior.pressureMPa(),
                            midX, centerY, midZ));
                }
            }
        }
        return results;
    }

    private static boolean isValidHostRock(BlockState state) {
        return !state.isAir()
                && !state.is(Blocks.BEDROCK)
                && !state.is(Blocks.LAVA)
                && !state.is(Blocks.WATER)
                && state.getFluidState().isEmpty();
    }

    private static void placeGeologicalDeposits(
            ServerLevel level, ChunkAccess chunk, int minY, int midX, int midZ) {
        resolveDeepOreStates();
        if (mineralEvaporiteState == null && nativeCopperState == null
                && oilShaleState == null && naturalGasState == null) {
            return;
        }
        ChunkPos cp = chunk.getPos();
        long seed = level.getSeed();
        long h = mix64(seed ^ (cp.x * 0x9E3779B97F4A7C15L) ^ (cp.z * 0xBF58476D1CE4E5B9L));

        ChemModIntegration.TectonicPlateSnapshot plate =
                ChemModIntegration.sampleTectonicPlate(seed, midX, midZ);
        boolean activeBelt = plate != null && (plate.tectonicHazardIndex() >= 0.30
                || plate.boundaryType().contains("CONVERGENT")
                || plate.boundaryType().contains("DIVERGENT"));
        boolean continentalBasin = plate == null || plate.continentalCrust();

        // Active tectonic belts host concentrated hydrothermal veins more frequently (~1/8 chunks);
        // stable cratons/basins are sparse (~1/24 chunks) so deep crust stays mostly COW-compacted.
        int rarityMask = activeBelt ? 7 : 23;
        if ((Math.abs(h) % (rarityMask + 1L)) != 0L) {
            return;
        }

        int depthRange = Math.max(64, (TFC_FLOOR_Y - 32) - (minY + 32));
        int centerY = (TFC_FLOOR_Y - 40) - (int) (Math.abs(h >>> 16) % depthRange);
        if (centerY <= minY + 16 || centerY >= TFC_FLOOR_Y - 24) {
            return;
        }

        double depthM = Math.max(0.0, level.getSeaLevel() - centerY);
        ChemModIntegration.PlanetaryInteriorSnapshot interior =
                ChemModIntegration.samplePlanetaryInterior(depthM);
        // Add realistic local geothermal anomaly near subduction/rift fault zones
        double localTempC = interior.temperatureCelsius() + (activeBelt ? 35.0 : 0.0);

        BlockState deposit = selectGeologicalDeposit(activeBelt, continentalBasin, depthM, localTempC);
        if (deposit == null) {
            return;
        }

        int secY = centerY >> 4;
        if (secY <= chunk.getMinSection() || secY >= (TFC_FLOOR_Y >> 4)) {
            return;
        }
        int cx = 4 + (int) ((h >>> 40) & 7L);
        int cz = 4 + (int) ((h >>> 44) & 7L);
        int rx = 3 + (int) ((h >>> 48) & 3L);
        int ry = 2 + (int) ((h >>> 50) & 1L);
        int rz = 3 + (int) ((h >>> 52) & 3L);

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
                        section.setBlockState(lx, ly, lz, deposit, false);
                    }
                }
            }
        }
        section.recalcBlockCounts();
    }

    /**
     * Select deposit type strictly from tectonic setting, depth, and geothermal temperature window:
     * <ul>
     *   <li>Active subduction/rift belts: hydrothermal porphyry copper (upper) or paragenetic mineral
     *       vein ({@code mineral_evaporite_deposit}, deeper hot crust).</li>
     *   <li>Stable continental sedimentary basins: oil window (upper/moderate) or pressurized natural
     *       gas cracking window (deeper/hotter).</li>
     * </ul>
     */
    private static BlockState selectGeologicalDeposit(
            boolean activeBelt, boolean continentalBasin, double depthMeters, double localTempC) {
        if (activeBelt) {
            if (depthMeters < 380.0 && nativeCopperState != null) {
                return nativeCopperState;
            }
            return mineralEvaporiteState != null ? mineralEvaporiteState : nativeCopperState;
        }
        if (continentalBasin) {
            // Deep thermal gas window vs shallower hydrocarbon/oil-shale basin
            if ((localTempC >= 40.0 || depthMeters >= 550.0) && naturalGasState != null) {
                return naturalGasState;
            }
            if (depthMeters < 550.0 && oilShaleState != null) {
                return oilShaleState;
            }
        }
        return mineralEvaporiteState;
    }

    private static void resolveDeepOreStates() {
        if (oreBlocksResolved) {
            return;
        }
        oreBlocksResolved = true;
        mineralEvaporiteState = lookupBlock("chemmod:mineral_evaporite_deposit");
        nativeCopperState = lookupBlock("chemmod:native_copper_ore");
        oilShaleState = lookupBlock("chemmod:oil_shale_deposit");
        naturalGasState = lookupBlock("chemmod:natural_gas_pocket");
    }

    private static BlockState lookupBlock(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return null;
        }
        return BuiltInRegistries.BLOCK.getOptional(rl)
                .filter(b -> b != Blocks.AIR)
                .map(Block::defaultBlockState)
                .orElse(null);
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
