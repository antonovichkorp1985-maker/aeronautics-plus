package dev.leeeonidys.aeronauticsplus.space.cubic;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Compact 3D binary disk cache for {@link CubicSection} cubes grouped into {@code 8 × 8 × 8}
 * 3D cube regions ({@code .apcube} files, GZIP-compressed).
 *
 * <p>Uniform cubes (air, deep ocean water, deep crust) serialize as just 2 bytes
 * ({@code type=0, material}), while non-uniform surface cubes serialize their 4 096-byte
 * voxel payload. Bounded in-memory region cache prevents unbounded heap growth.</p>
 */
public final class CubicRegionDiskCache {
    private static final int MAGIC = 0x41504333; // "APC3"
    private static final int VERSION = 1;
    private static final int REGION_SHIFT = 3; // 8x8x8 cubes = 512 cubes per 3D region
    private static final int MAX_LOADED_REGIONS = 64;

    private final Path rootDir;
    private final Map<Region3DKey, RegionBucket> loadedRegions = new ConcurrentHashMap<>();

    public CubicRegionDiskCache(Path rootDir) {
        this.rootDir = rootDir;
    }

    public Optional<CubicSection> get(String dimensionId, CubePos pos) {
        Region3DKey rKey = regionKeyOf(dimensionId, pos);
        RegionBucket bucket = getOrLoadRegion(rKey);
        return Optional.ofNullable(bucket.cubes.get(pos));
    }

    public void put(String dimensionId, CubicSection section) {
        if (section == null) {
            return;
        }
        Region3DKey rKey = regionKeyOf(dimensionId, section.pos());
        RegionBucket bucket = getOrLoadRegion(rKey);
        bucket.cubes.put(section.pos(), section);
        bucket.dirty = true;
    }

    public void flushDirty() {
        for (Map.Entry<Region3DKey, RegionBucket> entry : loadedRegions.entrySet()) {
            RegionBucket bucket = entry.getValue();
            if (bucket.dirty) {
                saveRegion(entry.getKey(), bucket);
                bucket.dirty = false;
            }
        }
    }

    public void flushAndClear() {
        flushDirty();
        loadedRegions.clear();
    }

    public int loadedRegionCount() {
        return loadedRegions.size();
    }

    private RegionBucket getOrLoadRegion(Region3DKey key) {
        RegionBucket existing = loadedRegions.get(key);
        if (existing != null) {
            return existing;
        }
        if (loadedRegions.size() >= MAX_LOADED_REGIONS) {
            flushAndClear();
        }
        return loadedRegions.computeIfAbsent(key, this::loadRegion);
    }

    private RegionBucket loadRegion(Region3DKey key) {
        RegionBucket bucket = new RegionBucket();
        Path file = regionFile(key);
        if (!Files.isRegularFile(file)) {
            return bucket;
        }
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            int magic = in.readInt();
            int version = in.readInt();
            if (magic != MAGIC || version != VERSION) {
                return bucket;
            }
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                int cx = in.readInt();
                int cy = in.readInt();
                int cz = in.readInt();
                byte storageType = in.readByte();
                CubePos pos = new CubePos(cx, cy, cz);
                if (storageType == 0) {
                    byte mat = in.readByte();
                    bucket.cubes.put(pos, CubicSection.uniform(pos, mat));
                } else {
                    byte[] voxels = new byte[CubePos.VOLUME];
                    in.readFully(voxels);
                    bucket.cubes.put(pos, CubicSection.fromArray(pos, voxels));
                }
            }
        } catch (IOException ignored) {
            // Corrupted or partial cache file is safely ignored and regenerated
        }
        return bucket;
    }

    private void saveRegion(Region3DKey key, RegionBucket bucket) {
        Path file = regionFile(key);
        try {
            Files.createDirectories(file.getParent());
            try (DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(file))))) {
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeInt(bucket.cubes.size());
                for (CubicSection sec : bucket.cubes.values()) {
                    CubePos pos = sec.pos();
                    out.writeInt(pos.cx());
                    out.writeInt(pos.cy());
                    out.writeInt(pos.cz());
                    if (sec.isUniform()) {
                        out.writeByte(0);
                        out.writeByte(sec.get(0, 0, 0));
                    } else {
                        out.writeByte(1);
                        byte[] buf = new byte[CubePos.VOLUME];
                        for (int ly = 0; ly < CubePos.CUBE_SIZE; ly++) {
                            for (int lz = 0; lz < CubePos.CUBE_SIZE; lz++) {
                                for (int lx = 0; lx < CubePos.CUBE_SIZE; lx++) {
                                    buf[CubePos.localIndex(lx, ly, lz)] = sec.get(lx, ly, lz);
                                }
                            }
                        }
                        out.write(buf);
                    }
                }
            }
        } catch (IOException ignored) {
            // Best-effort disk cache
        }
    }

    private Path regionFile(Region3DKey key) {
        String safeDim = key.dimensionId().replace(':', '_').replace('/', '_');
        return rootDir.resolve(safeDim)
                .resolve("cube_r." + key.rx() + "." + key.ry() + "." + key.rz() + ".apcube");
    }

    private static Region3DKey regionKeyOf(String dimensionId, CubePos pos) {
        return new Region3DKey(
                dimensionId,
                pos.cx() >> REGION_SHIFT,
                pos.cy() >> REGION_SHIFT,
                pos.cz() >> REGION_SHIFT);
    }

    private record Region3DKey(String dimensionId, int rx, int ry, int rz) {
    }

    private static final class RegionBucket {
        final Map<CubePos, CubicSection> cubes = new ConcurrentHashMap<>();
        volatile boolean dirty;
    }
}
