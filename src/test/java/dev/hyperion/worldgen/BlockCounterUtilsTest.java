package dev.hyperion.worldgen;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BlockCounterUtilsTest {
    @Test
    void updatesMatchNaiveCounterModel() {
        for (int seed = 0; seed < 100; seed++) {
            Random random = new Random(seed);
            for (int step = 0; step < 200; step++) {
                int[] before = {random.nextInt(4097), random.nextInt(4097), random.nextInt(4097)};
                boolean oldNonEmpty = random.nextBoolean();
                boolean newNonEmpty = random.nextBoolean();
                boolean oldTicking = oldNonEmpty && random.nextBoolean();
                boolean newTicking = newNonEmpty && random.nextBoolean();
                boolean oldFluid = random.nextBoolean();
                boolean newFluid = random.nextBoolean();

                int[] expected = before.clone();
                if (oldNonEmpty) {
                    expected[0]--;
                    if (oldTicking) {
                        expected[1]--;
                    }
                }
                if (oldFluid) {
                    expected[2]--;
                }
                if (newNonEmpty) {
                    expected[0]++;
                    if (newTicking) {
                        expected[1]++;
                    }
                }
                if (newFluid) {
                    expected[2]++;
                }

                int[] actual = {
                        BlockCounterUtils.update(before[0], oldNonEmpty, newNonEmpty),
                        BlockCounterUtils.update(before[1], oldTicking, newTicking),
                        BlockCounterUtils.update(before[2], oldFluid, newFluid)
                };
                assertArrayEquals(expected, actual, "seed " + seed + ", step " + step);
                assertEquals(before[0] + (newNonEmpty ? 1 : 0) - (oldNonEmpty ? 1 : 0), actual[0]);
            }
        }
    }
}
