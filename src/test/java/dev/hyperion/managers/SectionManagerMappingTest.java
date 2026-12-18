package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.junit.jupiter.api.Test;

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
}
