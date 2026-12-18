package dev.hyperion.managers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TranslucencyRegionTrackerTest {
    @Test
    void tracksRegionsIndependently() {
        TranslucencyRegionTracker tracker = new TranslucencyRegionTracker(4);
        tracker.update(1, 0, 6);
        tracker.update(1, 0, 4);
        tracker.update(3, 0, 2);

        assertEquals(10, tracker.getQuadCount(1));
        assertEquals(2, tracker.getQuadCount(3));
        assertTrue(tracker.hasTranslucentSections(1));
        assertTrue(tracker.hasTranslucentSections(3));
        assertFalse(tracker.hasTranslucentSections(2));

        tracker.remove(1, 6);
        assertEquals(4, tracker.getQuadCount(1));
        assertTrue(tracker.hasTranslucentSections(1));
        tracker.remove(1, 4);
        assertFalse(tracker.hasTranslucentSections(1));
        assertTrue(tracker.hasTranslucentSections(3));
    }

    @Test
    void updatedSectionCountReplacesItsPreviousContribution() {
        TranslucencyRegionTracker tracker = new TranslucencyRegionTracker(2);
        tracker.update(0, 0, 8);
        tracker.update(0, 3, 12);
        assertEquals(17, tracker.getQuadCount(0));
        tracker.remove(0, 17);
        assertEquals(0, tracker.getQuadCount(0));
    }

    @Test
    void clearRegionDoesNotAffectOtherRegions() {
        TranslucencyRegionTracker tracker = new TranslucencyRegionTracker(3);
        tracker.update(0, 0, 1);
        tracker.update(2, 0, 1);
        tracker.clearRegion(0);
        assertFalse(tracker.hasTranslucentSections(0));
        assertTrue(tracker.hasTranslucentSections(2));
        tracker.clear();
        assertFalse(tracker.hasTranslucentSections(2));
    }
}
