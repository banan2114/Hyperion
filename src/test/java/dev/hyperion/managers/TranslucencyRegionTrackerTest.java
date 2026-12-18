package dev.hyperion.managers;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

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

    @Test
    void randomizedUpdatesMatchNaiveSectionTotals() {
        final int regions = 8;
        final int sectionsPerRegion = 12;
        for (int seed = 0; seed < 12; seed++) {
            Random random = new Random(seed);
            TranslucencyRegionTracker tracker = new TranslucencyRegionTracker(regions);
            int[][] sections = new int[regions][sectionsPerRegion];

            for (int step = 0; step < 400; step++) {
                int region = random.nextInt(regions);
                int section = random.nextInt(sectionsPerRegion);
                int operation = random.nextInt(10);
                if (operation < 6) {
                    int oldCount = sections[region][section];
                    int newCount = random.nextInt(40);
                    tracker.update(region, oldCount, newCount);
                    sections[region][section] = newCount;
                } else if (operation < 9) {
                    int oldCount = sections[region][section];
                    tracker.remove(region, oldCount);
                    sections[region][section] = 0;
                } else {
                    tracker.clearRegion(region);
                    Arrays.fill(sections[region], 0);
                }

                for (int r = 0; r < regions; r++) {
                    int expected = 0;
                    for (int count : sections[r]) {
                        expected += count;
                    }
                    String message = "seed " + seed + ", step " + step + ", region " + r;
                    assertEquals(expected, tracker.getQuadCount(r), message);
                    assertEquals(expected > 0, tracker.hasTranslucentSections(r), message);
                }
            }

            tracker.clear();
            for (int region = 0; region < regions; region++) {
                assertEquals(0, tracker.getQuadCount(region));
            }
        }
    }
}
