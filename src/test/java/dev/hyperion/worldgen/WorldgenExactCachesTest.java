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
    void attachCacheRoundTripsOnlyForIdenticalStatesAndStrings() {
        Object first = new Object();
        Object second = new Object();
        String joint = new String("aligned");
        String target = new String("target");
        String name = new String("name");
        assertNull(WorldgenExactCaches.getAttach(first, second, joint, target, name));

        WorldgenExactCaches.putAttach(first, second, joint, target, name, true);
        assertEquals(Boolean.TRUE, WorldgenExactCaches.getAttach(first, second, joint, target, name));

        // Distinct-but-equal strings or swapped states miss (identity keying).
        assertNull(WorldgenExactCaches.getAttach(first, second, new String("aligned"), target, name));
        assertNull(WorldgenExactCaches.getAttach(second, first, joint, target, name));
        assertNull(WorldgenExactCaches.getAttach(first, second, joint, target, new String("name")));
    }
}
