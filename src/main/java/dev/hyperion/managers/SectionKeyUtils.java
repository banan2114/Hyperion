package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.SectionPos;

/** Pure spatial-key helpers shared by region lifecycle code and synthetic tests. */
final class SectionKeyUtils {
    private SectionKeyUtils() {
    }

    static long sectionKey(int regionX, int regionY, int regionZ, int sectionPos) {
        int x = (regionX << 3) + (sectionPos & 7);
        int y = (regionY << 2) + (sectionPos >>> 6);
        int z = (regionZ << 3) + ((sectionPos >>> 3) & 7);
        return SectionPos.asLong(x, y, z);
    }

    static void collectSectionKeys(SectionSlotTable sections, int regionX, int regionY, int regionZ,
                                   LongArrayList keys) {
        for (int denseId = 0; denseId < sections.size(); denseId++) {
            int sectionPos = sections.getSectionPos(denseId);
            keys.add(sectionKey(regionX, regionY, regionZ, sectionPos));
        }
    }
}
