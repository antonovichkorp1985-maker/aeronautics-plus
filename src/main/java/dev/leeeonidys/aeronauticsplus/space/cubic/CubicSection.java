package dev.leeeonidys.aeronauticsplus.space.cubic;

import java.util.Arrays;

/**
 * Sparse {@code 16 × 16 × 16} cubic chunk section with zero-allocation uniform storage.
 *
 * <p>In a 1:1 scale world spanning {@code -11 km .. +100 km}, over 99% of 3D cubes are either
 * completely uniform air, uniform deep ocean water, or uniform bedrock/mantle. Uniform cubes
 * store a single {@code byte} material ID and allocate {@code 0} bytes for the 4 096-voxel array,
 * preventing the 52× RAM explosion of vanilla full-height chunk columns.</p>
 */
public final class CubicSection {
    public static final byte MAT_AIR = 0;
    public static final byte MAT_WATER = 1;
    public static final byte MAT_STONE = 2;
    public static final byte MAT_DEEPSLATE = 3;
    public static final byte MAT_DIRT = 4;
    public static final byte MAT_GRASS = 5;
    public static final byte MAT_SAND = 6;
    public static final byte MAT_SNOW = 7;
    public static final byte MAT_ICE = 8;

    private final CubePos pos;
    private byte uniformMaterial;
    private byte[] voxels; // null when uniform -> 0 B voxel array overhead
    private int nonAirCount;

    private CubicSection(CubePos pos, byte uniformMaterial, byte[] voxels, int nonAirCount) {
        this.pos = pos;
        this.uniformMaterial = uniformMaterial;
        this.voxels = voxels;
        this.nonAirCount = nonAirCount;
    }

    /** Create a zero-overhead uniform cube (e.g., all air, all water, or all solid rock). */
    public static CubicSection uniform(CubePos pos, byte material) {
        int nonAir = (material == MAT_AIR) ? 0 : CubePos.VOLUME;
        return new CubicSection(pos, material, null, nonAir);
    }

    /** Create a dense cube from a 4 096-byte array; automatically collapses to uniform if homogeneous. */
    public static CubicSection fromArray(CubePos pos, byte[] data) {
        if (data == null || data.length != CubePos.VOLUME) {
            throw new IllegalArgumentException("CubicSection requires exactly 4096 voxels");
        }
        byte first = data[0];
        boolean allSame = true;
        int nonAir = 0;
        for (int i = 0; i < CubePos.VOLUME; i++) {
            byte b = data[i];
            if (b != first) {
                allSame = false;
            }
            if (b != MAT_AIR) {
                nonAir++;
            }
        }
        if (allSame) {
            return uniform(pos, first);
        }
        return new CubicSection(pos, MAT_AIR, data, nonAir);
    }

    public CubePos pos() {
        return pos;
    }

    public boolean isUniform() {
        return voxels == null;
    }

    public boolean isEmptyAir() {
        return nonAirCount == 0;
    }

    public int nonAirCount() {
        return nonAirCount;
    }

    public byte get(int lx, int ly, int lz) {
        if (voxels == null) {
            return uniformMaterial;
        }
        return voxels[CubePos.localIndex(lx, ly, lz)];
    }

    public void set(int lx, int ly, int lz, byte material) {
        if (voxels == null) {
            if (material == uniformMaterial) {
                return;
            }
            voxels = new byte[CubePos.VOLUME];
            if (uniformMaterial != 0) {
                Arrays.fill(voxels, uniformMaterial);
            }
        }
        int idx = CubePos.localIndex(lx, ly, lz);
        byte prev = voxels[idx];
        if (prev == material) {
            return;
        }
        voxels[idx] = material;
        if (prev == MAT_AIR && material != MAT_AIR) {
            nonAirCount++;
        } else if (prev != MAT_AIR && material == MAT_AIR) {
            nonAirCount--;
        }
    }

    /** Collapse a dense cube back to zero-allocation uniform storage if all 4 096 voxels match. */
    public boolean compactIfUniform() {
        if (voxels == null) {
            return true;
        }
        byte first = voxels[0];
        for (int i = 1; i < CubePos.VOLUME; i++) {
            if (voxels[i] != first) {
                return false;
            }
        }
        uniformMaterial = first;
        voxels = null;
        nonAirCount = (first == MAT_AIR) ? 0 : CubePos.VOLUME;
        return true;
    }

    /** Estimated heap memory footprint in bytes for bounded storage budgeting. */
    public long estimatedHeapBytes() {
        return (voxels == null) ? 48L : (48L + 16L + CubePos.VOLUME);
    }
}
