package dev.hyperion.managers;

import java.util.Arrays;

/**
 * Dense section ids with a stable spatial position mapping.
 *
 * <p>A region has 256 spatial positions, but only its occupied positions have
 * a dense id. Removing a section moves the last dense entry into the hole;
 * callers must use the returned {@link Removal} to update every external
 * mapping and every GPU visibility slot.</p>
 */
public final class SectionSlotTable {
    public static final int CAPACITY = 256;

    private final short[] pos2id = new short[CAPACITY];
    private final short[] id2pos = new short[CAPACITY];
    private int count;

    // Cached spatial bounds avoid scanning all 256 positions whenever region
    // metadata is rebuilt. They are invalidated only when a boundary is removed.
    private int minX;
    private int maxX;
    private int minY;
    private int maxY;
    private int minZ;
    private int maxZ;
    private boolean boundsValid;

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
        if (id == 0) {
            minX = maxX = sectionPos & 7;
            minY = maxY = sectionPos >>> 6;
            minZ = maxZ = (sectionPos >>> 3) & 7;
            boundsValid = true;
        } else if (boundsValid) {
            int x = sectionPos & 7;
            int y = sectionPos >>> 6;
            int z = (sectionPos >>> 3) & 7;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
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
        invalidateBoundsAfterRemoval(sectionPos);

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
        for (int pos = 0; pos < CAPACITY; pos++) {
            int id = pos2id[pos];
            if (id == -1) {
                continue;
            }
            occupied++;
            if (id < 0 || id >= count || id2pos[id] != pos) {
                throw new IllegalStateException("Invalid position/id mapping at position " + pos);
            }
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
    }

    private void invalidateBoundsAfterRemoval(int sectionPos) {
        if (!boundsValid) {
            return;
        }
        if (count == 0) {
            boundsValid = false;
            return;
        }
        int x = sectionPos & 7;
        int y = sectionPos >>> 6;
        int z = (sectionPos >>> 3) & 7;
        if (x == minX || x == maxX || y == minY || y == maxY || z == minZ || z == maxZ) {
            boundsValid = false;
        }
    }

    private void ensureBounds() {
        if (boundsValid) {
            return;
        }
        if (count == 0) {
            minX = maxX = minY = maxY = minZ = maxZ = 0;
            boundsValid = true;
            return;
        }

        int newMinX = 7;
        int newMaxX = 0;
        int newMinY = 3;
        int newMaxY = 0;
        int newMinZ = 7;
        int newMaxZ = 0;
        for (int pos = 0; pos < CAPACITY; pos++) {
            if (pos2id[pos] == -1) {
                continue;
            }
            int x = pos & 7;
            int y = pos >>> 6;
            int z = (pos >>> 3) & 7;
            newMinX = Math.min(newMinX, x);
            newMaxX = Math.max(newMaxX, x);
            newMinY = Math.min(newMinY, y);
            newMaxY = Math.max(newMaxY, y);
            newMinZ = Math.min(newMinZ, z);
            newMaxZ = Math.max(newMaxZ, z);
        }
        minX = newMinX;
        maxX = newMaxX;
        minY = newMinY;
        maxY = newMaxY;
        minZ = newMinZ;
        maxZ = newMaxZ;
        boundsValid = true;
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
