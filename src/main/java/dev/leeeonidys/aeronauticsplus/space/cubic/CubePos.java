package dev.leeeonidys.aeronauticsplus.space.cubic;

/**
 * 3D Cubic Chunk coordinate {@code (cx, cy, cz)} where each cube spans {@code 16 × 16 × 16} blocks.
 *
 * <p>Unlike vanilla {@code BlockPos.asLong()} which is limited to 12-bit signed Y ({@code -2048..+2047}),
 * {@code CubePos} stores full 32-bit signed {@code cy}, supporting seamless 1:1 planetary depths
 * ({@code -11 034 m} Mariana Trench), mountains ({@code +8 849 m} Mount Everest), and orbital
 * altitudes ({@code +100 000+ m}) without bit-packing overflow.</p>
 */
public record CubePos(int cx, int cy, int cz) {
    public static final int CUBE_SHIFT = 4;
    public static final int CUBE_SIZE = 1 << CUBE_SHIFT; // 16
    public static final int CUBE_MASK = CUBE_SIZE - 1;   // 15
    public static final int VOLUME = CUBE_SIZE * CUBE_SIZE * CUBE_SIZE; // 4096

    /** Convert world block coordinates {@code (wx, wy, wz)} to their containing {@code CubePos}. */
    public static CubePos fromBlock(int wx, int wy, int wz) {
        return new CubePos(wx >> CUBE_SHIFT, wy >> CUBE_SHIFT, wz >> CUBE_SHIFT);
    }

    /** Convert world position in metres {@code (x, y, z)} to its containing {@code CubePos}. */
    public static CubePos fromWorldMeters(double x, double y, double z) {
        return fromBlock((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    /** Pack local coordinates {@code (lx, ly, lz)} in {@code [0, 15]} into a flat index {@code [0, 4095]}. */
    public static int localIndex(int lx, int ly, int lz) {
        return ((ly & CUBE_MASK) << 8) | ((lz & CUBE_MASK) << 4) | (lx & CUBE_MASK);
    }

    public int minBlockX() {
        return cx << CUBE_SHIFT;
    }

    public int minBlockY() {
        return cy << CUBE_SHIFT;
    }

    public int minBlockZ() {
        return cz << CUBE_SHIFT;
    }

    public int maxBlockX() {
        return minBlockX() + CUBE_MASK;
    }

    public int maxBlockY() {
        return minBlockY() + CUBE_MASK;
    }

    public int maxBlockZ() {
        return minBlockZ() + CUBE_MASK;
    }

    /** 3D Chebyshev distance (in cubes) between this cube and {@code other}. */
    public int chebyshevDistance(CubePos other) {
        int dx = Math.abs(this.cx - other.cx);
        int dy = Math.abs(this.cy - other.cy);
        int dz = Math.abs(this.cz - other.cz);
        return Math.max(dx, Math.max(dy, dz));
    }

    /** Squared 3D Euclidean distance (in cubes) to {@code other}. */
    public long distanceSquared(CubePos other) {
        long dx = (long) this.cx - other.cx;
        long dy = (long) this.cy - other.cy;
        long dz = (long) this.cz - other.cz;
        return dx * dx + dy * dy + dz * dz;
    }
}
