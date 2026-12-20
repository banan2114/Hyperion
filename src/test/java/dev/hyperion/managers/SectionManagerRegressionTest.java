package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SectionManagerRegressionTest {
    @Test
    void translucentToNoTranslucentClearsCountsAndRegionContribution() {
        Long2ObjectOpenHashMap<int[]> counts = new Long2ObjectOpenHashMap<>();
        counts.defaultReturnValue(null);
        TranslucencyRegionTracker tracker = new TranslucencyRegionTracker(4);
        long key = SectionPos.asLong(1, 2, 3);
        int[] oldCounts = new int[ModelQuadFacing.VALUES.length];
        oldCounts[0] = 3;
        oldCounts[4] = 2;
        counts.put(key, oldCounts);
        tracker.update(1, 0, SectionManager.quadCount(oldCounts));

        SectionManager.updateTranslucencyBookkeeping(counts, tracker, key, 1, oldCounts, null);

        assertNull(counts.get(key));
        assertEquals(0, tracker.getQuadCount(1));
        assertFalse(tracker.hasTranslucentSections(1));
    }

    @Test
    void opaqueToTranslucentAddsAndReplacesRegionContribution() {
        Long2ObjectOpenHashMap<int[]> counts = new Long2ObjectOpenHashMap<>();
        counts.defaultReturnValue(null);
        TranslucencyRegionTracker tracker = new TranslucencyRegionTracker(4);
        long key = SectionPos.asLong(-4, 1, 7);
        int[] first = new int[ModelQuadFacing.VALUES.length];
        first[2] = 4;

        SectionManager.updateTranslucencyBookkeeping(counts, tracker, key, 2, null, first);
        assertEquals(4, tracker.getQuadCount(2));
        assertSame(first, counts.get(key));

        int[] second = new int[ModelQuadFacing.VALUES.length];
        second[1] = 2;
        second[5] = 3;
        SectionManager.updateTranslucencyBookkeeping(counts, tracker, key, 2, first, second);
        assertEquals(5, tracker.getQuadCount(2));
        assertSame(second, counts.get(key));
    }

    @Test
    void indexAllocationIsInvalidatedAtBothTransitionBoundaries() {
        int[] oldCounts = new int[ModelQuadFacing.VALUES.length];
        oldCounts[0] = 2;
        int[] newCounts = oldCounts.clone();

        assertFalse(SectionManager.shouldReuseTranslucencyIndex(oldCounts, null, true, 42));
        assertFalse(SectionManager.shouldReuseTranslucencyIndex(null, newCounts, true, 42));
        assertFalse(SectionManager.shouldReuseTranslucencyIndex(oldCounts, newCounts, false, 42));
        assertFalse(SectionManager.shouldReuseTranslucencyIndex(oldCounts, newCounts, true, -1));
        assertTrue(SectionManager.shouldReuseTranslucencyIndex(oldCounts, newCounts, true, 42));
    }

    @Test
    void staleSortAndReusedSectionOwnerAreRejected() {
        RenderSection original = new RenderSection(null, 4, -2, 8);
        RenderSection replacement = new RenderSection(null, 4, -2, 8);
        long key = SectionPos.asLong(4, -2, 8);
        Long2ObjectOpenHashMap<RenderSection> owners = new Long2ObjectOpenHashMap<>();
        owners.put(key, replacement);

        assertFalse(SectionManager.isCurrentSectionOwner(owners, key, original));
        assertTrue(SectionManager.isCurrentSectionOwner(owners, key, replacement));

        original.setLastUploadFrame(12);
        assertFalse(SectionManager.isStaleSortOutput(original, 12));
        assertTrue(SectionManager.isStaleSortOutput(original, 11));
        original.delete();
        assertTrue(SectionManager.isStaleSortOutput(original, 12));
    }

    @Test
    void translucentCountsUseAnIndependentArray() {
        assertNull(SectionManager.translucencyCounts(null));
        int[] vertices = new int[ModelQuadFacing.VALUES.length];
        vertices[0] = 16;
        vertices[3] = 8;
        int[] counts = SectionManager.translucencyCounts(vertices);
        assertEquals(4, counts[0]);
        assertEquals(2, counts[3]);
        assertEquals(6, SectionManager.quadCount(counts));
        counts[0] = 99;
        assertEquals(16, vertices[0]);
    }
}
