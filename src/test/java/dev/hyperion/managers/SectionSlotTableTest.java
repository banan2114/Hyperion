package dev.hyperion.managers;

import org.junit.jupiter.api.Test;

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
}
