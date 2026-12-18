package dev.hyperion.util;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class SegmentedManagerTest {
    @Test
    void limitAndTailReclaim() {
        SegmentedManager manager = new SegmentedManager();
        manager.setLimit(100);
        assertEquals(0, manager.alloc(60));
        assertEquals(SegmentedManager.SIZE_LIMIT, manager.alloc(50));
        assertEquals(60, manager.free(0));
        assertEquals(0, manager.getSize());
        assertEquals(0, manager.alloc(100));
        assertEquals(100, manager.free(0));
        assertEquals(0, manager.getSize());
    }

    @Test
    void expandCoalescesAndFreeMergesBothSides() {
        SegmentedManager manager = new SegmentedManager();
        long a = manager.alloc(10);
        long b = manager.alloc(10);
        long c = manager.alloc(10);
        // Expansion is in-place: release the adjacent block before growing.
        manager.free(b);
        assertTrue(manager.expand(a, 5));
        assertEquals(15, manager.getSize(a));
        assertTrue(manager.expand(a, 5));
        assertEquals(20, manager.getSize(a));
        manager.free(c);
        assertEquals(20, manager.getSize());
        manager.free(a);
        assertEquals(0, manager.getSize());
    }

    @Test
    void randomizedModelKeepsAllocationsDisjoint() {
        for (int seed = 0; seed < 40; seed++) {
            Random random = new Random(seed);
            SegmentedManager manager = new SegmentedManager();
            TreeMap<Long, Integer> live = new TreeMap<>();
            for (int step = 0; step < 1_000; step++) {
                int operation = random.nextInt(3);
                if (operation == 0 || live.isEmpty()) {
                    int size = random.nextInt(500) + 1;
                    long address = manager.alloc(size);
                    if (address != SegmentedManager.SIZE_LIMIT) {
                        assertFalse(live.containsKey(address));
                        live.put(address, size);
                    }
                } else if (operation == 1) {
                    long address = live.keySet().toArray(new Long[0])[random.nextInt(live.size())];
                    int expected = live.remove(address);
                    assertEquals(expected, manager.free(address));
                } else {
                    long address = live.keySet().toArray(new Long[0])[random.nextInt(live.size())];
                    int extra = random.nextInt(20) + 1;
                    int oldSize = live.get(address);
                    if (manager.expand(address, extra)) {
                        live.put(address, oldSize + extra);
                    }
                }
                long previousEnd = 0;
                for (var entry : live.entrySet()) {
                    assertTrue(entry.getKey() >= previousEnd, "overlapping allocations");
                    assertEquals(entry.getValue().longValue(), manager.getSize(entry.getKey()));
                    previousEnd = entry.getKey() + entry.getValue();
                }
                assertTrue(previousEnd <= manager.getSize());
            }
            for (long address : live.keySet()) {
                manager.free(address);
            }
            assertEquals(0, manager.getSize(), "seed " + seed);
        }
    }

    @Test
    void doubleFreeIsRejected() {
        SegmentedManager manager = new SegmentedManager();
        long address = manager.alloc(4);
        manager.free(address);
        assertThrows(IllegalStateException.class, () -> manager.free(address));
    }
}
