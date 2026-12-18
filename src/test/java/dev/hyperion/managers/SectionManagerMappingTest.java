package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SectionManagerMappingTest {
    @Test
    void swapRemoveRemapsOnlyTheMovedWorldKey() {
        Long2IntOpenHashMap mappings = new Long2IntOpenHashMap();
        mappings.defaultReturnValue(-1);
        long movedKey = 1234L;
        long deletedKey = 5678L;
        int oldDenseId = (7 << 8) | 3;
        int newDenseId = (7 << 8) | 2;
        mappings.put(movedKey, oldDenseId);
        mappings.put(deletedKey, (7 << 8) | 4);

        SectionManager.remapSectionId(mappings, movedKey, oldDenseId, newDenseId);
        assertEquals(newDenseId, mappings.get(movedKey));
        assertEquals((7 << 8) | 4, mappings.get(deletedKey));

        // A stale/duplicate callback must not resurrect a removed mapping.
        mappings.remove(deletedKey);
        SectionManager.remapSectionId(mappings, deletedKey, oldDenseId, newDenseId);
        assertEquals(-1, mappings.get(deletedKey));
    }

    @Test
    void randomizedStaleCallbacksMatchIndependentMapModel() {
        for (int seed = 0; seed < 20; seed++) {
            Random random = new Random(seed);
            Long2IntOpenHashMap actual = new Long2IntOpenHashMap();
            actual.defaultReturnValue(-1);
            Map<Long, Integer> expected = new HashMap<>();
            long[] keys = new long[8];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = 1000L + i;
                if (random.nextBoolean()) {
                    int id = random.nextInt(512);
                    actual.put(keys[i], id);
                    expected.put(keys[i], id);
                }
            }

            for (int step = 0; step < 150; step++) {
                long key = keys[random.nextInt(keys.length)];
                int oldId = random.nextInt(512) - 1;
                int newId = random.nextInt(512);
                if (random.nextBoolean()) {
                    actual.remove(key);
                    expected.remove(key);
                }

                SectionManager.remapSectionId(actual, key, oldId, newId);
                if (expected.containsKey(key) && expected.get(key) == oldId) {
                    expected.put(key, newId);
                }

                for (long candidate : keys) {
                    assertEquals(expected.getOrDefault(candidate, -1), actual.get(candidate),
                            "seed " + seed + ", step " + step + ", key " + candidate);
                }
            }
        }
    }
}
