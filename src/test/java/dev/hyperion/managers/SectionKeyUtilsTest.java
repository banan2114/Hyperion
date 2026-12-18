package dev.hyperion.managers;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SectionKeyUtilsTest {
    private record Coord(int x, int y, int z) {
    }

    @Test
    void sectionKeysRoundTripForEverySpatialPosition() {
        int[][] regions = {{-3, -1, 2}, {0, 0, 0}, {4, 2, -3}};
        for (int[] region : regions) {
            for (int pos = 0; pos < SectionSlotTable.CAPACITY; pos++) {
                long key = SectionKeyUtils.sectionKey(region[0], region[1], region[2], pos);
                assertEquals(expectedCoord(region, pos), decode(key));
            }
        }
    }

    @Test
    void collectedKeysMatchIndependentModelAfterRandomSwapRemoves() {
        for (int seed = 0; seed < 12; seed++) {
            Random random = new Random(seed);
            int[] region = {seed % 5 - 2, seed % 3 - 1, seed % 7 - 3};
            SectionSlotTable table = new SectionSlotTable();
            TreeSet<Integer> occupied = new TreeSet<>();
            LongArrayList keys = new LongArrayList();

            for (int step = 0; step < 300; step++) {
                if (occupied.isEmpty() || random.nextBoolean()) {
                    int pos = random.nextInt(SectionSlotTable.CAPACITY);
                    if (!occupied.contains(pos)) {
                        table.allocate(pos);
                        occupied.add(pos);
                    }
                } else {
                    Integer[] positions = occupied.toArray(new Integer[0]);
                    int pos = positions[random.nextInt(positions.length)];
                    table.remove(pos);
                    occupied.remove(pos);
                }

                table.verifyIntegrity();
                keys.clear();
                SectionKeyUtils.collectSectionKeys(table, region[0], region[1], region[2], keys);
                assertEquals(expectedCoords(occupied, region), decodeAll(keys),
                        "seed " + seed + ", step " + step);
            }

            for (int pos : occupied.toArray(new Integer[0])) {
                table.remove(pos);
            }
            keys.clear();
            SectionKeyUtils.collectSectionKeys(table, region[0], region[1], region[2], keys);
            assertEquals(0, keys.size());
            table.verifyIntegrity();
        }
    }

    private static Coord expectedCoord(int[] region, int pos) {
        return new Coord(
                (region[0] << 3) + (pos & 7),
                (region[1] << 2) + (pos >>> 6),
                (region[2] << 3) + ((pos >>> 3) & 7));
    }

    private static TreeSet<Coord> expectedCoords(TreeSet<Integer> occupied, int[] region) {
        TreeSet<Coord> expected = new TreeSet<>((a, b) -> {
            int cmp = Integer.compare(a.x(), b.x());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.y(), b.y());
            return cmp != 0 ? cmp : Integer.compare(a.z(), b.z());
        });
        for (int pos : occupied) {
            expected.add(expectedCoord(region, pos));
        }
        return expected;
    }

    private static TreeSet<Coord> decodeAll(LongArrayList keys) {
        TreeSet<Coord> actual = new TreeSet<>((a, b) -> {
            int cmp = Integer.compare(a.x(), b.x());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.y(), b.y());
            return cmp != 0 ? cmp : Integer.compare(a.z(), b.z());
        });
        for (int i = 0; i < keys.size(); i++) {
            actual.add(decode(keys.getLong(i)));
        }
        return actual;
    }

    private static Coord decode(long key) {
        return new Coord(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key));
    }
}
