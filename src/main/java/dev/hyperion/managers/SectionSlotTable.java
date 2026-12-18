package dev.hyperion.managers;

import java.util.Arrays;

/**
 * Dense section ids with a stable spatial position mapping.
 *
 * <p>A region has 256 spatial positions, but only its occupied positions have
 * a dense id. Removing a section moves the last dense entry into the hole;
 * callers must use the returned {@link Removal} to update every external
 * mapping and every GPU visibility slot.</p>
 *
 * <p>Spatial bounds are maintained independently for X, Y and Z. Small
 * per-coordinate occupancy counters let a boundary removal recompute only the
 * affected axis instead of scanning all 256 positions.</p>
 */
public final class SectionSlotTable {
    public static final int CAPACITY = 256;
    private static final int X_SIZE = 8;
    private static final int Y_SIZE = 4;
    private static final int Z_SIZE = 8;
    private static final int Y_COUNT_OFFSET = X_SIZE;
    private static final int Z_COUNT_OFFSET = Y_COUNT_OFFSET + Y_SIZE;
    private static final int COUNT_SIZE = Z_COUNT_OFFSET + Z_SIZE;

    private final short[] pos2id = new short[CAPACITY];
    private final short[] id2pos = new short[CAPACITY];
    // At most 64 sections share one Y coordinate; shorts keep this compact.
    private final short[] coordinateCounts = new short[COUNT_SIZE];
    private int count;

    private int minX;
    private int maxX;
    private int minY;
    private int maxY;
    private int minZ;
    private int maxZ;
    private boolean xBoundsValid;
    private boolean yBoundsValid;
    private boolean zBoundsValid;

    public SectionSlotTable() {
        Arrays.fill(pos2id, (short) -1);
        Arrays.fill(id2pos, (short) -1);
    }

    /** Allocates the next dense id, or throws without changing the table. */
    public int allocate(int sectionPos) {
        checkPosition(sectionPos);
        if (pos2id[sectionPos] != -1) {
            throw new IllegalStateException("Section position is already allocated: " + sectionPos);
        }
        if (count >= CAPACITY) {
            throw new IllegalStateException("Region section capacity exceeded");
        }
        if (id2pos[count] != -1) {
            throw new IllegalStateException("Dense section slot is not free: " + count);
        }

        int id = count++;
        pos2id[sectionPos] = (short) id;
        id2pos[id] = (short) sectionPos;

        int x = sectionPos & 7;
        int y = sectionPos >>> 6;
        int z = (sectionPos >>> 3) & 7;
        coordinateCounts[x]++;
        coordinateCounts[Y_COUNT_OFFSET + y]++;
        coordinateCounts[Z_COUNT_OFFSET + z]++;

        if (id == 0) {
            minX = maxX = x;
            minY = maxY = y;
            minZ = maxZ = z;
            xBoundsValid = true;
            yBoundsValid = true;
            zBoundsValid = true;
        } else {
            if (xBoundsValid) {
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
            }
            if (yBoundsValid) {
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
            if (zBoundsValid) {
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
        }
        return id;
    }

    /**
     * Removes a spatial position and performs the same swap-remove as the GPU
     * metadata layout. The returned ids are packed region-independent slot
     * numbers; the region id is added by {@link RegionManager}.
     */
    public Removal remove(int sectionPos) {
        checkPosition(sectionPos);
        int removedId = pos2id[sectionPos];
        if (removedId < 0 || removedId >= count || id2pos[removedId] != sectionPos) {
            throw new IllegalStateException("Section position is not allocated: " + sectionPos);
        }

        int previousLastId = --count;
        pos2id[sectionPos] = (short) -1;
        id2pos[removedId] = (short) -1;
        updateBoundsAfterRemoval(sectionPos);

        if (previousLastId == removedId) {
            return new Removal(removedId, -1, -1, -1);
        }

        int movedSectionPos = id2pos[previousLastId];
        if (movedSectionPos < 0 || pos2id[movedSectionPos] != previousLastId) {
            throw new IllegalStateException("Broken dense section mapping at slot " + previousLastId);
        }

        id2pos[previousLastId] = (short) -1;
        pos2id[movedSectionPos] = (short) -1;
        id2pos[removedId] = (short) movedSectionPos;
        pos2id[movedSectionPos] = (short) removedId;
        return new Removal(removedId, previousLastId, movedSectionPos, removedId);
    }

    public int getDenseId(int sectionPos) {
        checkPosition(sectionPos);
        return pos2id[sectionPos];
    }

    public int getSectionPos(int denseId) {
        if (denseId < 0 || denseId >= count) {
            return -1;
        }
        return id2pos[denseId];
    }

    public int size() {
        return count;
    }

    public int getMinX() {
        ensureBounds();
        return minX;
    }

    public int getMaxX() {
        ensureBounds();
        return maxX;
    }

    public int getMinY() {
        ensureBounds();
        return minY;
    }

    public int getMaxY() {
        ensureBounds();
        return maxY;
    }

    public int getMinZ() {
        ensureBounds();
        return minZ;
    }

    public int getMaxZ() {
        ensureBounds();
        return maxZ;
    }

    public void verifyIntegrity() {
        int occupied = 0;
        short[] expectedCounts = new short[COUNT_SIZE];
        for (int pos = 0; pos < CAPACITY; pos++) {
            int id = pos2id[pos];
            if (id == -1) {
                continue;
            }
            occupied++;
            if (id < 0 || id >= count || id2pos[id] != pos) {
                throw new IllegalStateException("Invalid position/id mapping at position " + pos);
            }
            expectedCounts[pos & 7]++;
            expectedCounts[Y_COUNT_OFFSET + (pos >>> 6)]++;
            expectedCounts[Z_COUNT_OFFSET + ((pos >>> 3) & 7)]++;
        }
        for (int id = 0; id < CAPACITY; id++) {
            int pos = id2pos[id];
            if (pos == -1) {
                continue;
            }
            if (id >= count || pos < 0 || pos >= CAPACITY || pos2id[pos] != id) {
                throw new IllegalStateException("Invalid id/position mapping at slot " + id);
            }
        }
        if (occupied != count) {
            throw new IllegalStateException("Dense count does not match occupied positions");
        }
        if (!Arrays.equals(expectedCounts, coordinateCounts)) {
            throw new IllegalStateException("Spatial occupancy counters do not match section mappings");
        }
    }

    private void updateBoundsAfterRemoval(int sectionPos) {
        int x = sectionPos & 7;
        int y = sectionPos >>> 6;
        int z = (sectionPos >>> 3) & 7;
        coordinateCounts[x]--;
        coordinateCounts[Y_COUNT_OFFSET + y]--;
        coordinateCounts[Z_COUNT_OFFSET + z]--;

        if (count == 0) {
            resetBounds();
            return;
        }
        if (xBoundsValid && (x == minX || x == maxX)) {
            xBoundsValid = false;
        }
        if (yBoundsValid && (y == minY || y == maxY)) {
            yBoundsValid = false;
        }
        if (zBoundsValid && (z == minZ || z == maxZ)) {
            zBoundsValid = false;
        }
    }

    private void ensureBounds() {
        if (count == 0) {
            resetBounds();
            return;
        }
        if (!xBoundsValid) {
            recomputeXBounds();
        }
        if (!yBoundsValid) {
            recomputeYBounds();
        }
        if (!zBoundsValid) {
            recomputeZBounds();
        }
    }

    private void recomputeXBounds() {
        int newMin = X_SIZE - 1;
        int newMax = 0;
        for (int x = 0; x < X_SIZE; x++) {
            if (coordinateCounts[x] != 0) {
                newMin = Math.min(newMin, x);
                newMax = Math.max(newMax, x);
            }
        }
        minX = newMin;
        maxX = newMax;
        xBoundsValid = true;
    }

    private void recomputeYBounds() {
        int newMin = Y_SIZE - 1;
        int newMax = 0;
        for (int y = 0; y < Y_SIZE; y++) {
            if (coordinateCounts[Y_COUNT_OFFSET + y] != 0) {
                newMin = Math.min(newMin, y);
                newMax = Math.max(newMax, y);
            }
        }
        minY = newMin;
        maxY = newMax;
        yBoundsValid = true;
    }

    private void recomputeZBounds() {
        int newMin = Z_SIZE - 1;
        int newMax = 0;
        for (int z = 0; z < Z_SIZE; z++) {
            if (coordinateCounts[Z_COUNT_OFFSET + z] != 0) {
                newMin = Math.min(newMin, z);
                newMax = Math.max(newMax, z);
            }
        }
        minZ = newMin;
        maxZ = newMax;
        zBoundsValid = true;
    }

    private void resetBounds() {
        minX = maxX = minY = maxY = minZ = maxZ = 0;
        xBoundsValid = true;
        yBoundsValid = true;
        zBoundsValid = true;
    }

    private static void checkPosition(int sectionPos) {
        if (sectionPos < 0 || sectionPos >= CAPACITY) {
            throw new IllegalArgumentException("Section position out of bounds: " + sectionPos);
        }
    }

    public record Removal(int removedId, int movedFromId, int movedSectionPos, int movedToId) {
        public boolean moved() {
            return movedFromId >= 0;
        }
    }
}
