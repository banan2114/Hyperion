package dev.hyperion.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The exact caches must return the stored value only for the identical
 * owner instance and identical input; anything else is a miss (null/NaN)
 * so the caller falls back to the vanilla computation.
 */
class WorldgenExactCachesTest {
    @Test
    void shiftCacheRoundTripsOnlyForSameOwnerAndColumn() {
        Object owner = new Object();
        assertTrue(Double.isNaN(WorldgenExactCaches.getShift(owner, 0, 3, -7)));

        WorldgenExactCaches.putShift(owner, 0, 3, -7, 1.25);
        assertEquals(1.25, WorldgenExactCaches.getShift(owner, 0, 3, -7));

        // Different column, kind, or owner instance: miss.
        assertTrue(Double.isNaN(WorldgenExactCaches.getShift(owner, 0, 4, -7)));
        assertTrue(Double.isNaN(WorldgenExactCaches.getShift(owner, 0, 3, 7)));
        assertTrue(Double.isNaN(WorldgenExactCaches.getShift(owner, 1, 3, -7)));
        assertTrue(Double.isNaN(WorldgenExactCaches.getShift(new Object(), 0, 3, -7)));

        // NaN is never stored as a hit.
        WorldgenExactCaches.putShift(owner, 1, 0, 0, Double.NaN);
        assertTrue(Double.isNaN(WorldgenExactCaches.getShift(owner, 1, 0, 0)));
    }

    @Test
    void sampleCacheRoundTripsOnlyForSameOwnerAndQuart() {
        Object owner = new Object();
        Object point = new Object();
        assertNull(WorldgenExactCaches.getSample(owner, 1, 2, 3));

        WorldgenExactCaches.putSample(owner, 1, 2, 3, point);
        assertSame(point, WorldgenExactCaches.getSample(owner, 1, 2, 3));

        assertNull(WorldgenExactCaches.getSample(owner, 1, 2, 4));
        assertNull(WorldgenExactCaches.getSample(owner, 0, 2, 3));
        assertNull(WorldgenExactCaches.getSample(new Object(), 1, 2, 3));
    }

    @Test
    void biomeCacheRoundTripsOnlyForSameOwnerAndTargetPoint() {
        Object owner = new Object();
        Object biome = new Object();
        assertNull(WorldgenExactCaches.getBiome(owner, 1, 2, 3, 4, 5, 6));

        WorldgenExactCaches.putBiome(owner, 1, 2, 3, 4, 5, 6, biome);
        assertSame(biome, WorldgenExactCaches.getBiome(owner, 1, 2, 3, 4, 5, 6));

        // Any differing coordinate or a different list instance misses.
        assertNull(WorldgenExactCaches.getBiome(owner, 9, 2, 3, 4, 5, 6));
        assertNull(WorldgenExactCaches.getBiome(owner, 1, 9, 3, 4, 5, 6));
        assertNull(WorldgenExactCaches.getBiome(owner, 1, 2, 9, 4, 5, 6));
        assertNull(WorldgenExactCaches.getBiome(owner, 1, 2, 3, 9, 5, 6));
        assertNull(WorldgenExactCaches.getBiome(owner, 1, 2, 3, 4, 9, 6));
        assertNull(WorldgenExactCaches.getBiome(owner, 1, 2, 3, 4, 5, 9));
        assertNull(WorldgenExactCaches.getBiome(new Object(), 1, 2, 3, 4, 5, 6));
    }

    @Test
    void attachCacheRoundTripsOnlyForIdenticalStatesAndTags() {
        Object firstState = new Object();
        Object firstTag = new Object();
        Object secondState = new Object();
        Object secondTag = new Object();
        assertNull(WorldgenExactCaches.getAttach(firstState, firstTag, secondState, secondTag));

        WorldgenExactCaches.putAttach(firstState, firstTag, secondState, secondTag, true);
        assertEquals(Boolean.TRUE,
                WorldgenExactCaches.getAttach(firstState, firstTag, secondState, secondTag));

        // Any identity change (other tag instance, swapped sides) misses.
        assertNull(WorldgenExactCaches.getAttach(firstState, new Object(), secondState, secondTag));
        assertNull(WorldgenExactCaches.getAttach(secondState, secondTag, firstState, firstTag));
        assertNull(WorldgenExactCaches.getAttach(firstState, firstTag, secondState, new Object()));
    }

    @Test
    void rotatedStateCacheRoundTripsOnlyForSameStateKindAndOrdinal() {
        Object state = new Object();
        Object rotated = new Object();
        assertNull(WorldgenExactCaches.getRotatedState(state, false, 1));

        WorldgenExactCaches.putRotatedState(state, false, 1, rotated);
        assertSame(rotated, WorldgenExactCaches.getRotatedState(state, false, 1));

        assertNull(WorldgenExactCaches.getRotatedState(state, true, 1));
        assertNull(WorldgenExactCaches.getRotatedState(state, false, 2));
        assertNull(WorldgenExactCaches.getRotatedState(new Object(), false, 1));

        // Null values are never stored as hits.
        WorldgenExactCaches.putRotatedState(state, true, 0, null);
        assertNull(WorldgenExactCaches.getRotatedState(state, true, 0));
    }

    @Test
    void nbtStringCacheRoundTripsOnlyForSameTagAndKey() {
        Object tag = new Object();
        assertNull(WorldgenExactCaches.getNbtString(tag, "name"));

        WorldgenExactCaches.putNbtString(tag, "name", "village/path");
        assertEquals("village/path", WorldgenExactCaches.getNbtString(tag, "name"));

        assertNull(WorldgenExactCaches.getNbtString(tag, "target"));
        assertNull(WorldgenExactCaches.getNbtString(new Object(), "name"));

        // Equal-but-distinct key instances hit; the empty default round-trips.
        assertEquals("village/path",
                WorldgenExactCaches.getNbtString(tag, String.join("", "na", "me")));
        WorldgenExactCaches.putNbtString(tag, "joint", "");
        assertEquals("", WorldgenExactCaches.getNbtString(tag, "joint"));
    }

    @Test
    void nbtIntCacheRoundTripsOnlyForSameTagAndKey() {
        Object tag = new Object();
        assertNull(WorldgenExactCaches.getNbtInt(tag, "placement_priority"));

        WorldgenExactCaches.putNbtInt(tag, "placement_priority", 3);
        assertEquals(Integer.valueOf(3), WorldgenExactCaches.getNbtInt(tag, "placement_priority"));

        assertNull(WorldgenExactCaches.getNbtInt(tag, "selection_priority"));
        assertNull(WorldgenExactCaches.getNbtInt(new Object(), "placement_priority"));

        WorldgenExactCaches.putNbtInt(tag, "selection_priority", 0);
        assertEquals(Integer.valueOf(0), WorldgenExactCaches.getNbtInt(tag, "selection_priority"));
    }
}
