package dev.leeeonidys.aeronauticsplus.space.world.earth;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.leeeonidys.aeronauticsplus.AeronauticsPlus;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/**
 * 1:1 scale planetary Earth chunk generator powered by {@link Earth1to1ReliefModel}.
 *
 * <p>Live Minecraft blocks span the maximum vanilla-safe 12-bit {@code BlockPos} vertical
 * window ({@code -2032 .. +2032}, 4 064 m — 10.5× vanilla Overworld height), while full
 * 1:1 relief ({@code -11 034 m} Mariana Trench to {@code +8 849 m} Mount Everest) is sampled
 * directly by our 16×16×16 cubic chunk core and Voxel LOD engine without column RAM bloat.</p>
 */
public final class Earth1to1ChunkGenerator extends ChunkGenerator {
    public static final MapCodec<Earth1to1ChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(Earth1to1ChunkGenerator::getBiomeSource)
            ).apply(instance, Earth1to1ChunkGenerator::new));

    private static final int MIN_Y = -2032;
    private static final int GEN_DEPTH = 4064;
    private static final int SEA_LEVEL = 0;

    private volatile long terrainSeed;

    public Earth1to1ChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    public long seedOf(RandomState random) {
        long active = PlanetaryScaleSettings.getActiveWorldSeed();
        if (active != 0L) {
            return active;
        }
        long cached = terrainSeed;
        if (cached == 0L) {
            cached = random.getOrCreateRandomFactory(
                            ResourceLocation.fromNamespaceAndPath(AeronauticsPlus.MODID, "earth_1to1_terrain"))
                    .at(0, 0, 0).nextLong();
            terrainSeed = cached;
        }
        return cached;
    }

    /** True 1:1 Earth relief sample (unclamped: -11 034 m .. +8 849 m) for Voxel LOD & cubic sections. */
    public Earth1to1ReliefModel.EarthSample sampleTrue1to1(RandomState random, double wx, double wz) {
        return Earth1to1ReliefModel.sample(seedOf(random), wx, wz);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public void applyCarvers(
            WorldGenRegion level,
            long seed,
            RandomState random,
            BiomeManager biomes,
            StructureManager structures,
            ChunkAccess chunk,
            GenerationStep.Carving step) {
        // Tectonic crust & strata generated directly in fillFromNoise.
    }

    @Override
    public void buildSurface(
            WorldGenRegion level,
            StructureManager structures,
            RandomState random,
            ChunkAccess chunk) {
        // Surface layers already placed during fillFromNoise.
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
    }

    @Override
    public int getGenDepth() {
        return GEN_DEPTH;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(
            Blender blender,
            RandomState random,
            StructureManager structures,
            ChunkAccess chunk) {
        long seed = seedOf(random);
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight() - 1;
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState ice = Blocks.ICE.defaultBlockState();
        BlockState snow = Blocks.SNOW_BLOCK.defaultBlockState();
        BlockState sand = Blocks.SAND.defaultBlockState();
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();

        for (int lz = 0; lz < 16; lz++) {
            int wz = baseZ + lz;
            for (int lx = 0; lx < 16; lx++) {
                int wx = baseX + lx;
                Earth1to1ReliefModel.EarthSample sample = Earth1to1ReliefModel.sample(seed, wx, wz);
                int trueY = (int) Math.floor(sample.elevationMeters());
                int clampedSurfY = Math.max(minY + 1, Math.min(maxY - 1, trueY));

                pos.set(lx, minY, lz);
                chunk.setBlockState(pos, bedrock, false);

                BlockState topState = switch (sample.material()) {
                    case SNOW_ICE -> snow;
                    case ICE -> ice;
                    case ALPINE_ROCK -> stone;
                    case SAND_DESERT, COASTAL_SAND, OCEAN_WATER -> sand;
                    case GRASS_SOIL -> grass;
                };
                BlockState subState = switch (sample.material()) {
                    case SAND_DESERT, COASTAL_SAND, OCEAN_WATER -> sand;
                    case GRASS_SOIL -> dirt;
                    case SNOW_ICE, ICE, ALPINE_ROCK -> stone;
                };

                // Only fill up to max(clampedSurfY, SEA_LEVEL) to avoid touching air sections!
                int fillTop = Math.max(clampedSurfY, SEA_LEVEL);
                for (int y = minY + 1; y <= fillTop; y++) {
                    BlockState state;
                    if (y > clampedSurfY) {
                        state = (y == SEA_LEVEL && sample.material() == Earth1to1ReliefModel.SurfaceMaterial.ICE)
                                ? ice : water;
                    } else if (y == clampedSurfY) {
                        state = topState;
                    } else if (y >= clampedSurfY - 4) {
                        state = subState;
                    } else {
                        state = (y < -512) ? deepslate : stone;
                    }
                    pos.set(lx, y, lz);
                    chunk.setBlockState(pos, state, false);
                }
            }
        }
        Heightmap.primeHeightmaps(chunk, EnumSet.of(
                Heightmap.Types.WORLD_SURFACE_WG,
                Heightmap.Types.OCEAN_FLOOR_WG,
                Heightmap.Types.MOTION_BLOCKING,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES));
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return MIN_Y;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        Earth1to1ReliefModel.EarthSample s = Earth1to1ReliefModel.sample(seedOf(random), x, z);
        int rawY = (int) Math.floor(s.elevationMeters());
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight() - 1;
        int clamped = Math.max(minY + 1, Math.min(maxY - 1, rawY));
        return (type == Heightmap.Types.OCEAN_FLOOR_WG || type == Heightmap.Types.OCEAN_FLOOR)
                ? clamped : Math.max(clamped, SEA_LEVEL);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        int minY = level.getMinBuildHeight();
        int height = level.getHeight();
        int topY = getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random);
        BlockState[] states = new BlockState[height];
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int i = 0; i < height; i++) {
            states[i] = (minY + i <= topY) ? stone : air;
        }
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        Earth1to1ReliefModel.EarthSample s = Earth1to1ReliefModel.sample(seedOf(random), pos.getX(), pos.getZ());
        info.add(String.format(java.util.Locale.ROOT,
                "AP Earth 1:1: elev=%.1fm T=%.1fK crust=%s mat=%s",
                s.elevationMeters(), s.surfaceTempKelvin(),
                s.continentalCrust() ? "continental" : "oceanic", s.material().name()));
    }
}
