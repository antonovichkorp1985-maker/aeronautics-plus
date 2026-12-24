package dev.leeeonidys.aeronauticsplus.space.lod;

import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * 3D cubic octree section key {@code (cx, cy, cz, lodLevel)} representing a
 * {@code (16 * 2^L)³} metre cube in world space — NOT a full-height vertical column.
 *
 * <p>At {@code lodLevel = 0}, one section is a standard {@code 16×16×16} m cube (1 m voxels).
 * Higher levels double edge length and voxel spacing per level, enabling 1:1 vertical worlds
 * (Mariana Trench −11 km to Everest +8.8 km to Karman line +100 km) and long-range "earth
 * horizon" rendering at Mach 3+ without loading full vertical columns.</p>
 */
public record CubicSectionKey(int cx, int cy, int cz, int lodLevel) {
    /** Base cubic section edge length in metres (matches Minecraft 16×16×16 sub-chunk). */
    public static final int BASE_SECTION_METERS = 16;
    /** Maximum supported octree LOD level (16 * 2^10 = 16,384 m macro cube). */
    public static final int MAX_LOD_LEVEL = 10;

    public CubicSectionKey {
        if (lodLevel < 0 || lodLevel > MAX_LOD_LEVEL) {
            throw new IllegalArgumentException("lodLevel must be in [0, " + MAX_LOD_LEVEL + "], got " + lodLevel);
        }
    }

    /** Voxel edge size in metres at this LOD level ({@code 2^lodLevel}). */
    public int voxelSizeMeters() {
        return 1 << lodLevel;
    }

    /** Full cube edge length in metres ({@code 16 * 2^lodLevel}). */
    public int sizeMeters() {
        return BASE_SECTION_METERS << lodLevel;
    }

    /** World-space centre of this 3D cube in metres. */
    public Vector3d centerMeters() {
        double size = sizeMeters();
        return new Vector3d((cx + 0.5) * size, (cy + 0.5) * size, (cz + 0.5) * size);
    }

    /** Minimum world-space corner of this 3D cube in metres. */
    public Vector3d minCornerMeters() {
        double size = sizeMeters();
        return new Vector3d(cx * size, cy * size, cz * size);
    }

    /** Parent cube at {@code lodLevel + 1}. */
    public CubicSectionKey parent() {
        if (lodLevel >= MAX_LOD_LEVEL) {
            throw new IllegalStateException("Already at MAX_LOD_LEVEL");
        }
        return new CubicSectionKey(
                Math.floorDiv(cx, 2),
                Math.floorDiv(cy, 2),
                Math.floorDiv(cz, 2),
                lodLevel + 1);
    }

    /** Eight octree children at {@code lodLevel - 1}. */
    public List<CubicSectionKey> children() {
        if (lodLevel == 0) {
            throw new IllegalStateException("LOD 0 section has no children");
        }
        int bx = cx * 2;
        int by = cy * 2;
        int bz = cz * 2;
        int childLod = lodLevel - 1;
        List<CubicSectionKey> result = new ArrayList<>(8);
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dz = 0; dz <= 1; dz++) {
                    result.add(new CubicSectionKey(bx + dx, by + dy, bz + dz, childLod));
                }
            }
        }
        return List.copyOf(result);
    }

    /** Locate the 3D cubic section containing world point {@code (x, y, z)} at {@code lodLevel}. */
    public static CubicSectionKey fromWorldMeters(double x, double y, double z, int lodLevel) {
        double size = BASE_SECTION_METERS << lodLevel;
        return new CubicSectionKey(
                (int) Math.floor(x / size),
                (int) Math.floor(y / size),
                (int) Math.floor(z / size),
                lodLevel);
    }
}
