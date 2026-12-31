package dev.leeeonidys.aeronauticsplus.space.cubic;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe telemetry for Copy-On-Write sparse {@code LevelChunkSection} state pooling.
 * Tracks how many empty air sections share the zero-allocation {@code SHARED_EMPTY_STATES}
 * container instead of allocating individual {@code PalettedContainer<BlockState>} instances.
 */
public final class SparseSectionStats {
    /** Conservative estimated heap bytes saved per pooled empty PalettedContainer<BlockState>. */
    public static final long ESTIMATED_BYTES_PER_CONTAINER = 256L;

    private static final AtomicLong POOLED_EMPTY_SECTIONS = new AtomicLong();
    private static final AtomicLong COPY_ON_WRITE_PROMOTIONS = new AtomicLong();
    private static final AtomicLong COMPACTED_TO_EMPTY = new AtomicLong();
    private static final AtomicLong COMPACTED_UNIFORM_SOLID = new AtomicLong();

    private SparseSectionStats() {
    }

    public static void recordPooledEmpty() {
        POOLED_EMPTY_SECTIONS.incrementAndGet();
    }

    public static void recordCopyOnWrite() {
        COPY_ON_WRITE_PROMOTIONS.incrementAndGet();
    }

    public static void recordCompactedToEmpty() {
        COMPACTED_TO_EMPTY.incrementAndGet();
    }

    public static void recordCompactedUniformSolid() {
        COMPACTED_UNIFORM_SOLID.incrementAndGet();
    }

    public static long pooledEmptyCount() {
        return POOLED_EMPTY_SECTIONS.get();
    }

    public static long copyOnWritePromotions() {
        return COPY_ON_WRITE_PROMOTIONS.get();
    }

    public static long compactedToEmptyCount() {
        return COMPACTED_TO_EMPTY.get();
    }

    public static long compactedUniformSolidCount() {
        return COMPACTED_UNIFORM_SOLID.get();
    }

    /** Net active sections currently sharing a pooled uniform container (air, rock, or water). */
    public static long netActivePooledSections() {
        return Math.max(0L, POOLED_EMPTY_SECTIONS.get()
                + COMPACTED_TO_EMPTY.get()
                + COMPACTED_UNIFORM_SOLID.get()
                - COPY_ON_WRITE_PROMOTIONS.get());
    }

    public static long estimatedSavedBytes() {
        return netActivePooledSections() * ESTIMATED_BYTES_PER_CONTAINER;
    }

    public static void reset() {
        POOLED_EMPTY_SECTIONS.set(0L);
        COPY_ON_WRITE_PROMOTIONS.set(0L);
        COMPACTED_TO_EMPTY.set(0L);
        COMPACTED_UNIFORM_SOLID.set(0L);
    }
}
