package dev.hyperion.managers;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Growable native storage for dense section metadata.
 *
 * <p>The GPU buffer still uses the fixed 256-slot region stride. This class
 * only reduces the CPU/native staging allocation; {@link #copyTo(long, int,
 * int)} zero-fills slots which have not been allocated yet.</p>
 */
final class SectionDataStorage {
    private static final int TEMPLATE_ENTRY_SIZE = 48;
    private static final int TEMPLATE_CAPACITY = 256;
    private static final int TEMPLATE_TRANSLUCENCY_OFFSET = 32;
    private static final int TEMPLATE_TRANSLUCENCY_SIZE = 16;

    /** Shared immutable initial state for the production 256-slot layout. */
    private static final class InitialTail {
        private static final ByteBuffer BUFFER = create();
        private static final long ADDRESS = MemoryUtil.memAddress(BUFFER);

        private static ByteBuffer create() {
            ByteBuffer buffer = ByteBuffer.allocateDirect(TEMPLATE_CAPACITY * TEMPLATE_ENTRY_SIZE);
            long address = MemoryUtil.memAddress(buffer);
            MemoryUtil.memSet(address, 0, (long) TEMPLATE_CAPACITY * TEMPLATE_ENTRY_SIZE);
            for (int i = 0; i < TEMPLATE_CAPACITY; i++) {
                MemoryUtil.memSet(address + (long) i * TEMPLATE_ENTRY_SIZE + TEMPLATE_TRANSLUCENCY_OFFSET,
                        -1, TEMPLATE_TRANSLUCENCY_SIZE);
            }
            return buffer;
        }
    }

    private final int entrySize;
    private final int maxCapacity;
    private final int translucencyOffset;
    private final int translucencySize;
    private long address;
    private int capacity;

    SectionDataStorage(int entrySize, int initialCapacity, int maxCapacity) {
        this(entrySize, initialCapacity, maxCapacity, -1, 0);
    }

    SectionDataStorage(int entrySize, int initialCapacity, int maxCapacity,
                       int translucencyOffset, int translucencySize) {
        if (entrySize <= 0 || initialCapacity <= 0 || maxCapacity < initialCapacity
                || translucencyOffset < -1 || translucencySize < 0
                || (translucencySize > 0 && (translucencyOffset < 0
                || translucencyOffset + translucencySize > entrySize))) {
            throw new IllegalArgumentException("Invalid section storage dimensions");
        }
        this.entrySize = entrySize;
        this.maxCapacity = maxCapacity;
        this.translucencyOffset = translucencyOffset;
        this.translucencySize = translucencySize;
        this.capacity = initialCapacity;
        this.address = allocate(initialCapacity);
    }

    long address() {
        return this.address;
    }

    int capacity() {
        return this.capacity;
    }

    void ensureCapacity(int required) {
        if (required < 0 || required > this.maxCapacity) {
            throw new IllegalArgumentException("Section capacity out of bounds: " + required);
        }
        if (required <= this.capacity) {
            return;
        }
        if (this.address == 0) {
            throw new IllegalStateException("Section storage is freed");
        }

        int grown = this.capacity > this.maxCapacity / 2
                ? this.maxCapacity
                : this.capacity * 2;
        int newCapacity = Math.max(required, grown);
        long newAddress = allocate(newCapacity);
        MemoryUtil.memCopy(this.address, newAddress, (long) this.capacity * this.entrySize);
        MemoryUtil.nmemFree(this.address);
        this.address = newAddress;
        this.capacity = newCapacity;
    }

    /**
     * Copies the live prefix to the destination and zeroes the unallocated
     * tail, so a reused GPU region can never expose stale section metadata.
     */
    void copyTo(long destination, int first, int last) {
        if (destination == 0 || first < 0 || last < first || last >= this.maxCapacity) {
            throw new IllegalArgumentException("Invalid section copy range");
        }

        int sourceLast = Math.min(last, this.capacity - 1);
        if (first <= sourceLast) {
            MemoryUtil.memCopy(this.address + (long) first * this.entrySize, destination,
                    (long) (sourceLast - first + 1) * this.entrySize);
        }

        int zeroFirst = Math.max(first, this.capacity);
        if (zeroFirst <= last) {
            long destinationTail = destination + (long) (zeroFirst - first) * this.entrySize;
            long tailSize = (long) (last - zeroFirst + 1) * this.entrySize;
            if (this.entrySize == TEMPLATE_ENTRY_SIZE && this.maxCapacity == TEMPLATE_CAPACITY
                    && this.translucencyOffset == TEMPLATE_TRANSLUCENCY_OFFSET
                    && this.translucencySize == TEMPLATE_TRANSLUCENCY_SIZE) {
                MemoryUtil.memCopy(InitialTail.ADDRESS + (long) zeroFirst * this.entrySize,
                        destinationTail, tailSize);
            } else {
                MemoryUtil.memSet(destinationTail, 0, tailSize);
                if (this.translucencySize > 0) {
                    for (int i = zeroFirst; i <= last; i++) {
                        MemoryUtil.memSet(destination + (long) (i - first) * this.entrySize
                                        + this.translucencyOffset, -1, this.translucencySize);
                    }
                }
            }
        }
    }

    void free() {
        if (this.address != 0) {
            MemoryUtil.nmemFree(this.address);
            this.address = 0;
        }
        this.capacity = 0;
    }

    private long allocate(int count) {
        long size = (long) count * this.entrySize;
        long result = MemoryUtil.nmemAlloc(size);
        if (result == 0) {
            throw new OutOfMemoryError("Could not allocate section metadata: " + size + " bytes");
        }
        MemoryUtil.memSet(result, 0, size);
        return result;
    }
}
