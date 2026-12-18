package dev.hyperion.managers;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SectionDataStorageTest {
    private static final int ENTRY_SIZE = 48;

    @Test
    void growthPreservesExistingEntries() {
        SectionDataStorage storage = new SectionDataStorage(ENTRY_SIZE, 2, 8);
        long destination = MemoryUtil.nmemAlloc((long) 8 * ENTRY_SIZE);
        try {
            for (int entry = 0; entry < 2; entry++) {
                for (int b = 0; b < ENTRY_SIZE; b++) {
                    MemoryUtil.memPutByte(storage.address() + (long) entry * ENTRY_SIZE + b,
                            (byte) (entry * 16 + b));
                }
            }

            storage.ensureCapacity(5);
            assertTrue(storage.capacity() >= 5);
            for (int entry = 0; entry < 2; entry++) {
                for (int b = 0; b < ENTRY_SIZE; b++) {
                    assertEquals((entry * 16 + b) & 0xFF,
                            MemoryUtil.memGetByte(storage.address() + (long) entry * ENTRY_SIZE + b) & 0xFF);
                }
            }

            MemoryUtil.memSet(destination, 0x7F, (long) 8 * ENTRY_SIZE);
            storage.copyTo(destination, 0, 7);
            for (int entry = 0; entry < 8; entry++) {
                for (int b = 0; b < ENTRY_SIZE; b++) {
                    int expected = entry < 2 ? (entry * 16 + b) & 0xFF : 0;
                    assertEquals(expected,
                            MemoryUtil.memGetByte(destination + (long) entry * ENTRY_SIZE + b) & 0xFF);
                }
            }
        } finally {
            storage.free();
            MemoryUtil.nmemFree(destination);
        }
    }

    @Test
    void tailInitializesTranslucencySentinel() {
        SectionDataStorage storage = new SectionDataStorage(ENTRY_SIZE, 2, 256, 32, 16);
        long destination = MemoryUtil.nmemAlloc((long) 256 * ENTRY_SIZE);
        try {
            MemoryUtil.memSet(destination, 0x7F, (long) 256 * ENTRY_SIZE);
            storage.copyTo(destination, 0, 255);
            for (int entry = 0; entry < 256; entry++) {
                for (int b = 0; b < ENTRY_SIZE; b++) {
                    int expected = entry >= 2 && b >= 32 ? 0xFF : 0;
                    assertEquals(expected,
                            MemoryUtil.memGetByte(destination + (long) entry * ENTRY_SIZE + b) & 0xFF,
                            "entry " + entry + ", byte " + b);
                }
            }
        } finally {
            storage.free();
            MemoryUtil.nmemFree(destination);
        }
    }

    @Test
    void randomizedRangesMatchIndependentByteModel() {
        final int maxCapacity = 16;
        final int entrySize = 16;
        for (int seed = 0; seed < 10; seed++) {
            Random random = new Random(seed);
            SectionDataStorage storage = new SectionDataStorage(entrySize, 1, maxCapacity);
            long destination = MemoryUtil.nmemAlloc((long) maxCapacity * entrySize);
            byte[] model = new byte[maxCapacity * entrySize];
            int capacity = 1;
            try {
                for (int step = 0; step < 150; step++) {
                    int operation = random.nextInt(3);
                    if (operation == 0) {
                        storage.ensureCapacity(random.nextInt(maxCapacity) + 1);
                        capacity = storage.capacity();
                    } else if (operation == 1) {
                        int entry = random.nextInt(capacity);
                        int b = random.nextInt(entrySize);
                        byte value = (byte) random.nextInt(256);
                        MemoryUtil.memPutByte(storage.address() + (long) entry * entrySize + b, value);
                        model[entry * entrySize + b] = value;
                    } else {
                        int first = random.nextInt(maxCapacity);
                        int last = first + random.nextInt(maxCapacity - first);
                        MemoryUtil.memSet(destination, 0x7F, (long) maxCapacity * entrySize);
                        // The destination is the staging pointer for this range,
                        // not the beginning of the full region allocation.
                        storage.copyTo(destination, first, last);
                        for (int entry = first; entry <= last; entry++) {
                            for (int b = 0; b < entrySize; b++) {
                                int expected = entry < capacity ? model[entry * entrySize + b] & 0xFF : 0;
                                assertEquals(expected, MemoryUtil.memGetByte(
                                                destination + (long) (entry - first) * entrySize + b) & 0xFF,
                                        "seed " + seed + ", step " + step + ", entry " + entry + ", byte " + b);
                            }
                        }
                    }
                }
            } finally {
                storage.free();
                MemoryUtil.nmemFree(destination);
            }
        }
    }
}
