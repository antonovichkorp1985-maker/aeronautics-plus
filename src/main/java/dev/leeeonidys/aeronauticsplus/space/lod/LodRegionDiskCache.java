package dev.leeeonidys.aeronauticsplus.space.lod;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Compact, thread-safe binary disk cache for real-world sampled LOD patches.
 *
 * <p>Groups {@code 8×8} patches per LOD level into gzip-compressed region files
 * ({@code <root>/<dim>/lod<L>_r.<rx>.<rz>.bin}) using atomic temp-file replacement so world
 * saves never leave corrupted files. Eliminates redundant {@code TFCChunkGenerator} sampling
 * across world reloads and repeat flights.</p>
 */
public final class LodRegionDiskCache {
    private static final int MAGIC = 0x41504C44; // "APLD"
    private static final int FORMAT_VERSION = 1;
    private static final int REGION_SHIFT = 3; // 8x8 patches per region file

    private final Path rootDir;
    private final ConcurrentHashMap<RegionFileKey, RegionBucket> loadedRegions = new ConcurrentHashMap<>();

    public LodRegionDiskCache(Path rootDir) {
        if (rootDir == null) {
            throw new IllegalArgumentException("rootDir is required");
        }
        this.rootDir = rootDir;
    }

    /** Retrieve a cached patch from RAM or disk, returning empty on miss. */
    public Optional<CachedPatch> get(String dimensionId, int lodLevel, int patchX, int patchZ) {
        RegionFileKey rk = regionKey(dimensionId, lodLevel, patchX, patchZ);
        RegionBucket bucket = loadedRegions.computeIfAbsent(rk, this::loadRegionFromDisk);
        return Optional.ofNullable(bucket.patches.get(packLocal(patchX, patchZ)));
    }

    /** Store a generated patch in the region bucket and mark the region dirty for flush. */
    public void put(CachedPatch patch) {
        if (patch == null) {
            return;
        }
        RegionFileKey rk = regionKey(patch.dimensionId(), patch.lodLevel(), patch.patchX(), patch.patchZ());
        RegionBucket bucket = loadedRegions.computeIfAbsent(rk, this::loadRegionFromDisk);
        bucket.patches.put(packLocal(patch.patchX(), patch.patchZ()), patch);
        bucket.dirty = true;
    }

    /** Flush all dirty region buckets atomically to disk. Returns number of files written. */
    public int flushDirty() {
        int written = 0;
        for (Map.Entry<RegionFileKey, RegionBucket> entry : loadedRegions.entrySet()) {
            RegionBucket bucket = entry.getValue();
            if (!bucket.dirty) {
                continue;
            }
            if (writeRegionToDisk(entry.getKey(), bucket)) {
                bucket.dirty = false;
                written++;
            }
        }
        return written;
    }

    /** Clear in-memory region cache after flushing dirty buckets. */
    public void flushAndClear() {
        flushDirty();
        loadedRegions.clear();
    }

    private RegionBucket loadRegionFromDisk(RegionFileKey rk) {
        RegionBucket bucket = new RegionBucket();
        Path file = regionFilePath(rk);
        if (!Files.isRegularFile(file)) {
            return bucket;
        }
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            int magic = in.readInt();
            int version = in.readInt();
            if (magic != MAGIC || version != FORMAT_VERSION) {
                return bucket;
            }
            int count = in.readInt();
            if (count < 0 || count > 256) {
                return bucket;
            }
            for (int i = 0; i < count; i++) {
                int px = in.readInt();
                int pz = in.readInt();
                int cellSize = in.readInt();
                int gridSize = in.readInt();
                int seaLevel = in.readInt();
                int len = gridSize * gridSize;
                if (gridSize < 1 || gridSize > 16) {
                    return bucket;
                }
                int[] heights = new int[len];
                int[] colors = new int[len];
                for (int k = 0; k < len; k++) {
                    heights[k] = in.readInt();
                }
                for (int k = 0; k < len; k++) {
                    colors[k] = in.readInt();
                }
                bucket.patches.put(packLocal(px, pz), new CachedPatch(
                        rk.dimensionId(), rk.lodLevel(), px, pz, cellSize, gridSize, seaLevel, heights, colors));
            }
        } catch (IOException ignored) {
            // Treat corrupt/partial region file as empty; will regenerate cleanly
        }
        return bucket;
    }

    private boolean writeRegionToDisk(RegionFileKey rk, RegionBucket bucket) {
        Path file = regionFilePath(rk);
        Path tmp = file.resolveSibling(file.getFileName().toString() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            try (DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp))))) {
                out.writeInt(MAGIC);
                out.writeInt(FORMAT_VERSION);
                out.writeInt(bucket.patches.size());
                for (CachedPatch p : bucket.patches.values()) {
                    out.writeInt(p.patchX());
                    out.writeInt(p.patchZ());
                    out.writeInt(p.cellSizeMeters());
                    out.writeInt(p.gridSize());
                    out.writeInt(p.seaLevel());
                    for (int h : p.heights()) {
                        out.writeInt(h);
                    }
                    for (int c : p.rgbColors()) {
                        out.writeInt(c);
                    }
                }
            }
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException ignored) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignoredDelete) {
                // ignore
            }
            return false;
        }
    }

    private Path regionFilePath(RegionFileKey rk) {
        String safeDim = rk.dimensionId().replace(':', '_').replace('/', '_');
        return rootDir.resolve(safeDim)
                .resolve("lod" + rk.lodLevel() + "_r." + rk.regionX() + "." + rk.regionZ() + ".bin");
    }

    private static RegionFileKey regionKey(String dimId, int lodLevel, int px, int pz) {
        return new RegionFileKey(dimId, lodLevel, px >> REGION_SHIFT, pz >> REGION_SHIFT);
    }

    private static int packLocal(int px, int pz) {
        return ((px & 7) << 3) | (pz & 7);
    }

    private record RegionFileKey(String dimensionId, int lodLevel, int regionX, int regionZ) {
    }

    private static final class RegionBucket {
        final ConcurrentHashMap<Integer, CachedPatch> patches = new ConcurrentHashMap<>();
        volatile boolean dirty = false;
    }

    /** Immutable cached LOD patch record (pure Java, zero Minecraft imports). */
    public record CachedPatch(
            String dimensionId,
            int lodLevel,
            int patchX,
            int patchZ,
            int cellSizeMeters,
            int gridSize,
            int seaLevel,
            int[] heights,
            int[] rgbColors) {
    }
}
