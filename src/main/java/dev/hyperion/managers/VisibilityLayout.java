package dev.hyperion.managers;

/** Layout shared by the CPU visibility invalidation code and its tests. */
public final class VisibilityLayout {
    public static final int SECTIONS_PER_REGION = 256;

    private VisibilityLayout() {
    }

    public static long sectionOffset(int regionId) {
        return sectionOffset(regionId, 0);
    }

    public static long sectionOffset(int regionId, int sectionSlot) {
        if (regionId < 0 || sectionSlot < 0 || sectionSlot >= SECTIONS_PER_REGION) {
            throw new IllegalArgumentException("Invalid region/section visibility index");
        }
        return ((long) regionId << 8) + sectionSlot;
    }

    /** One byte of R8UI history per section; clearing 255 leaves slot 255 stale. */
    public static int regionClearSize() {
        return SECTIONS_PER_REGION;
    }

    public static long bufferSize(int maxRegions) {
        if (maxRegions < 0) {
            throw new IllegalArgumentException("Negative region capacity");
        }
        return (long) maxRegions * SECTIONS_PER_REGION;
    }
}
