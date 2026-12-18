package dev.hyperion.managers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VisibilityLayoutTest {
    @Test
    void wholeRegionClearIncludesSlot255() {
        assertEquals(256, VisibilityLayout.regionClearSize());
        assertEquals(3L << 8, VisibilityLayout.sectionOffset(3));
        assertEquals((3L << 8) + 255, VisibilityLayout.sectionOffset(3, 255));
        assertEquals(256L * 50_000, VisibilityLayout.bufferSize(50_000));
    }

    @Test
    void rejectsInvalidRanges() {
        assertThrows(IllegalArgumentException.class, () -> VisibilityLayout.sectionOffset(-1));
        assertThrows(IllegalArgumentException.class, () -> VisibilityLayout.sectionOffset(0, 256));
        assertThrows(IllegalArgumentException.class, () -> VisibilityLayout.bufferSize(-1));
    }
}
