package dev.hyperion.managers;

import java.util.Arrays;

/** Tracks regions which contain at least one translucent section. */
public final class TranslucencyRegionTracker {
    private final int[] translucentQuadsByRegion;

    public TranslucencyRegionTracker(int maxRegions) {
        if (maxRegions <= 0) {
            throw new IllegalArgumentException("Region capacity must be positive");
        }
        this.translucentQuadsByRegion = new int[maxRegions];
    }

    /** Applies the change in one section's translucent quad count. */
    public void update(int regionId, int oldQuadCount, int newQuadCount) {
        checkRegion(regionId);
        if (oldQuadCount < 0 || newQuadCount < 0) {
            throw new IllegalArgumentException("Quad counts must be non-negative");
        }
        long updated = (long) translucentQuadsByRegion[regionId] - oldQuadCount + newQuadCount;
        if (updated < 0 || updated > Integer.MAX_VALUE) {
            throw new IllegalStateException("Invalid translucent quad count for region " + regionId);
        }
        translucentQuadsByRegion[regionId] = (int) updated;
    }

    public void remove(int regionId, int quadCount) {
        update(regionId, quadCount, 0);
    }

    public boolean hasTranslucentSections(int regionId) {
        return regionId >= 0 && regionId < translucentQuadsByRegion.length
                && translucentQuadsByRegion[regionId] > 0;
    }

    public void clearRegion(int regionId) {
        checkRegion(regionId);
        translucentQuadsByRegion[regionId] = 0;
    }

    public void clear() {
        Arrays.fill(translucentQuadsByRegion, 0);
    }

    int getQuadCount(int regionId) {
        checkRegion(regionId);
        return translucentQuadsByRegion[regionId];
    }

    private void checkRegion(int regionId) {
        if (regionId < 0 || regionId >= translucentQuadsByRegion.length) {
            throw new IllegalArgumentException("Region id out of bounds: " + regionId);
        }
    }
}
