package dev.hyperion.managers;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class SectionSlotTableTest {
    @Test
    void swapRemoveUpdatesBothDirections() {
        SectionSlotTable table = new SectionSlotTable();
        assertEquals(0, table.allocate(0));
        assertEquals(1, table.allocate(1));
        assertEquals(2, table.allocate(2));

        SectionSlotTable.Removal removal = table.remove(1);
        assertEquals(1, removal.removedId());
        assertEquals(2, removal.movedFromId());
        assertEquals(2, removal.movedSectionPos());
        assertEquals(1, removal.movedToId());
        assertEquals(2, table.size());
        assertEquals(-1, table.getDenseId(1));
        assertEquals(1, table.getDenseId(2));
        assertEquals(2, table.getSectionPos(1));
        table.verifyIntegrity();

        // The released dense slot is reusable without corrupting the moved entry.
        assertEquals(2, table.allocate(1));
        assertEquals(1, table.getDenseId(2));
        table.verifyIntegrity();
    }

    @Test
    void duplicateAllocationDoesNotConsumeAnId() {
        SectionSlotTable table = new SectionSlotTable();
        table.allocate(7);
        assertThrows(IllegalStateException.class, () -> table.allocate(7));
        assertEquals(1, table.size());
        assertEquals(0, table.getDenseId(7));
        assertEquals(1, table.allocate(8));
    }

    @Test
    void removingLastEntryDoesNotReportAMove() {
        SectionSlotTable table = new SectionSlotTable();
        table.allocate(10);
        SectionSlotTable.Removal removal = table.remove(10);
        assertFalse(removal.moved());
        assertEquals(0, table.size());
        assertEquals(-1, table.getSectionPos(0));
        table.verifyIntegrity();
    }

    @Test
    void cachedBoundsMatchNaiveRecomputeAfterRandomSwapRemoves() {
        for (int seed = 0; seed < 20; seed++) {
            Random random = new Random(seed);
            SectionSlotTable table = new SectionSlotTable();
            TreeSet<Integer> occupied = new TreeSet<>();
            for (int step = 0; step < 500; step++) {
                if (occupied.isEmpty() || random.nextBoolean()) {
                    int pos = random.nextInt(SectionSlotTable.CAPACITY);
                    if (!occupied.contains(pos)) {
                        table.allocate(pos);
                        occupied.add(pos);
                    }
                } else {
                    Integer[] positions = occupied.toArray(new Integer[0]);
                    int pos = positions[random.nextInt(positions.length)];
                    table.remove(pos);
                    occupied.remove(pos);
                }
                table.verifyIntegrity();
                assertBounds(table, occupied, seed, step);
            }
        }
    }

    @Test
    void fullCapacityAndBoundaryRemovalsPreserveBounds() {
        SectionSlotTable table = new SectionSlotTable();
        TreeSet<Integer> occupied = new TreeSet<>();
        for (int pos = 0; pos < SectionSlotTable.CAPACITY; pos++) {
            table.allocate(pos);
            occupied.add(pos);
            assertBounds(table, occupied, 100, pos);
        }
        for (int pos = 0; pos < SectionSlotTable.CAPACITY; pos += 2) {
            table.remove(pos);
            occupied.remove(pos);
            assertBounds(table, occupied, 101, pos);
        }
        for (int pos = 1; pos < SectionSlotTable.CAPACITY; pos += 2) {
            table.remove(pos);
            occupied.remove(pos);
            assertBounds(table, occupied, 102, pos);
        }
        table.verifyIntegrity();
    }

    private static void assertBounds(SectionSlotTable table, TreeSet<Integer> occupied, int seed, int step) {
        if (occupied.isEmpty()) {
            assertEquals(0, table.getMinX(), "seed " + seed + ", step " + step);
            assertEquals(0, table.getMaxX(), "seed " + seed + ", step " + step);
            assertEquals(0, table.getMinY(), "seed " + seed + ", step " + step);
            assertEquals(0, table.getMaxY(), "seed " + seed + ", step " + step);
            assertEquals(0, table.getMinZ(), "seed " + seed + ", step " + step);
            assertEquals(0, table.getMaxZ(), "seed " + seed + ", step " + step);
            return;
        }

        int minX = 7, maxX = 0, minY = 3, maxY = 0, minZ = 7, maxZ = 0;
        for (int pos : occupied) {
            int x = pos & 7;
            int y = pos >>> 6;
            int z = (pos >>> 3) & 7;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        String message = "seed " + seed + ", step " + step;
        assertEquals(minX, table.getMinX(), message);
        assertEquals(maxX, table.getMaxX(), message);
        assertEquals(minY, table.getMinY(), message);
        assertEquals(maxY, table.getMaxY(), message);
        assertEquals(minZ, table.getMinZ(), message);
        assertEquals(maxZ, table.getMaxZ(), message);
    }
}
