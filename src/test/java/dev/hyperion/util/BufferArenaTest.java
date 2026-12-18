package dev.hyperion.util;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BufferArenaTest {
    @Test
    void capacityReuseMatchesIndependentModel() {
        assertTrue(BufferArena.canReuseCapacity(128, 128));
        assertTrue(BufferArena.canReuseCapacity(128, 64));
        assertFalse(BufferArena.canReuseCapacity(128, 129));
        assertFalse(BufferArena.canReuseCapacity(128, 0));

        for (int seed = 0; seed < 20; seed++) {
            Random random = new Random(seed);
            for (int step = 0; step < 500; step++) {
                long capacity = random.nextInt(100_000) + 1;
                int requested = random.nextInt(120_000) + 1;
                assertEquals(requested <= capacity, BufferArena.canReuseCapacity(capacity, requested),
                        "seed " + seed + ", step " + step);
            }
        }
    }

    @Test
    void uploadSizeUsesLiveQuadsAndLongArithmetic() {
        for (int seed = 0; seed < 20; seed++) {
            Random random = new Random(seed);
            for (int step = 0; step < 500; step++) {
                int quads = random.nextInt(100_000) + 1;
                int vertexSize = random.nextInt(128) + 1;
                assertEquals(quads * 4L * vertexSize, BufferArena.uploadSize(quads, vertexSize),
                        "seed " + seed + ", step " + step);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> BufferArena.uploadSize(0, 16));
        assertThrows(IllegalArgumentException.class, () -> BufferArena.uploadSize(1, 0));
    }
}
