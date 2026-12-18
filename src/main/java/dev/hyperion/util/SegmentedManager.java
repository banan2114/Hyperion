package dev.hyperion.util;

import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * A bounded, coalescing segment allocator.
 *
 * <p>Addresses and sizes use the same packed representation as the original
 * implementation, but the bookkeeping is kept in two explicit indexes. This
 * makes the important invariant simple: every byte is either in {@code taken}
 * or in exactly one free block, and free blocks are coalesced on both sides.</p>
 */
public class SegmentedManager {
    public static final long SIZE_LIMIT = -1;

    private static final int ADDR_BITS = 34;
    private static final int SIZE_BITS = 64 - ADDR_BITS;
    private static final long SIZE_MSK = (1L << SIZE_BITS) - 1;
    private static final long ADDR_MSK = (1L << ADDR_BITS) - 1;
    private static final long ADDRESS_SPACE_SIZE = ADDR_MSK + 1;

    // Address -> allocation size. Address keys are positive and sorted naturally.
    private final TreeMap<Long, Integer> taken = new TreeMap<>();
    // Address -> free size, used for coalescing and expansion.
    private final TreeMap<Long, Integer> freeByAddress = new TreeMap<>();
    // (size << ADDR_BITS) | address, sorted by unsigned size then address.
    private final TreeMap<Long, Long> freeBySize = new TreeMap<>(Long::compareUnsigned);

    private long sizeLimit = Long.MAX_VALUE;
    private long totalSize;
    /** True when the last operation changed the required address-space size. */
    public boolean resized;

    public long getSize() {
        return totalSize;
    }

    public long alloc(int size) {
        checkSize(size);
        resized = false;

        // Find the smallest free block which can satisfy the request. The
        // unsigned comparator is important for the packed high bits.
        long searchKey = ((long) size << ADDR_BITS) - 1;
        Long candidate = freeBySize.ceilingKey(searchKey);
        if (candidate != null) {
            int freeSize = (int) (candidate >>> ADDR_BITS);
            long addr = candidate & ADDR_MSK;
            if (freeSize < size) {
                throw new IllegalStateException("Invalid free-block index");
            }
            removeFree(addr);
            taken.put(addr, size);
            if (freeSize != size) {
                addFree(addr + size, freeSize - size);
            }
            return addr;
        }

        // No suitable free block: extend the address space. Do not leave
        // resized set when the limit rejects the allocation.
        if (size > sizeLimit - totalSize || totalSize > ADDRESS_SPACE_SIZE - size) {
            return SIZE_LIMIT;
        }
        long addr = totalSize;
        totalSize += size;
        taken.put(addr, size);
        resized = true;
        return addr;
    }

    /** Frees an allocation, coalesces adjacent free blocks, and returns its size. */
    public int free(long addr) {
        addr &= ADDR_MSK;
        Integer allocationSize = taken.remove(addr);
        if (allocationSize == null) {
            throw new IllegalStateException("Free of unknown or already freed address: " + addr);
        }
        int allocationSizeValue = allocationSize;
        long start = addr;
        long length = allocationSizeValue;
        resized = false;

        // Merge a free block immediately before the released allocation.
        Map.Entry<Long, Integer> previous = freeByAddress.floorEntry(start);
        if (previous != null) {
            long previousStart = previous.getKey();
            long previousEnd = previousStart + previous.getValue();
            if (previousEnd == start) {
                removeFree(previousStart);
                start = previousStart;
                length += previous.getValue();
            } else if (previousStart == start || previousEnd > start) {
                throw new IllegalStateException("Overlapping free block at " + previousStart);
            }
        }

        // Merge a free block immediately after it. If this was the tail of
        // the address space, shrinking instead of retaining a free block is
        // what keeps repeated alloc/free cycles from leaking address space.
        long end = start + length;
        Integer nextSize = freeByAddress.get(end);
        if (nextSize != null) {
            removeFree(end);
            length += nextSize;
            end += nextSize;
        }
        if (end > totalSize) {
            throw new IllegalStateException("Freed range exceeds allocated address space");
        }

        if (end == totalSize) {
            totalSize = start;
            resized = true;
        } else {
            addFree(start, length);
        }
        return allocationSizeValue;
    }

    /** Expands an allocation in place when the adjacent space permits it. */
    public boolean expand(long addr, int extra) {
        if (extra < 0) {
            throw new IllegalArgumentException("Negative expansion");
        }
        if (extra == 0) {
            return true;
        }
        checkSize(extra);
        addr &= ADDR_MSK;
        Integer oldSize = taken.get(addr);
        if (oldSize == null) {
            return false;
        }

        long end = addr + oldSize;
        Map.Entry<Long, Integer> next = taken.higherEntry(addr);
        resized = false;

        if (next != null) {
            long nextAddress = next.getKey();
            long gap = nextAddress - end;
            if (gap < 0) {
                throw new IllegalStateException("Overlapping allocations");
            }
            if (extra > gap) {
                return false;
            }
            if (gap > 0) {
                Integer freeSize = freeByAddress.get(end);
                if (freeSize == null || freeSize != gap) {
                    throw new IllegalStateException("Missing free gap before " + nextAddress);
                }
                removeFree(end);
                if (extra < gap) {
                    addFree(end + extra, gap - extra);
                }
            }
            taken.put(addr, oldSize + extra);
            return true;
        }

        // There is no following allocation. Consume the trailing free block
        // first, then extend the address space only by the remaining amount.
        Integer tailSize = freeByAddress.get(end);
        long tail = tailSize == null ? 0 : tailSize;
        long limitGrowth = Math.max(0, Math.min(sizeLimit, ADDRESS_SPACE_SIZE) - totalSize);
        if (extra > tail || extra - tail > limitGrowth) {
            return false;
        }
        if (tailSize != null) {
            removeFree(end);
        }
        long newEnd = end + extra;
        if (newEnd > totalSize) {
            totalSize = newEnd;
            resized = true;
        }
        long oldTailEnd = end + tail;
        if (newEnd < oldTailEnd) {
            addFree(newEnd, oldTailEnd - newEnd);
        }
        taken.put(addr, oldSize + extra);
        return true;
    }

    public long getSize(long addr) {
        addr &= ADDR_MSK;
        Integer size = taken.get(addr);
        if (size == null) {
            throw new IllegalArgumentException("Unknown allocation: " + addr);
        }
        return size;
    }

    public void setLimit(long size) {
        if (size < 0) {
            throw new IllegalArgumentException("Negative size limit");
        }
        this.sizeLimit = size;
    }

    /** Clears all allocations; useful when an arena is permanently disposed. */
    public void clear() {
        taken.clear();
        freeByAddress.clear();
        freeBySize.clear();
        totalSize = 0;
        resized = false;
    }

    private static void checkSize(int size) {
        if (size <= 0 || size > SIZE_MSK) {
            throw new IllegalArgumentException("Invalid allocation size: " + size);
        }
    }

    private static long pack(long addr, int size) {
        return ((long) size << ADDR_BITS) | addr;
    }

    private void addFree(long addr, long size) {
        if (size <= 0) {
            return;
        }
        if (size > Integer.MAX_VALUE || addr < 0 || addr + size > ADDRESS_SPACE_SIZE) {
            throw new IllegalStateException("Invalid free range");
        }
        if (freeByAddress.put(addr, (int) size) != null) {
            throw new IllegalStateException("Duplicate free block at " + addr);
        }
        freeBySize.put(pack(addr, (int) size), addr);
    }

    private void removeFree(long addr) {
        Integer size = freeByAddress.remove(addr);
        if (size == null) {
            throw new IllegalStateException("Unknown free block at " + addr);
        }
        Long packed = pack(addr, size);
        if (freeBySize.remove(packed) == null) {
            throw new IllegalStateException("Free-block indexes are inconsistent at " + addr);
        }
    }

    /** Small dependency-free randomized self-check, also usable as a smoke test. */
    public static void main(String[] args) {
        for (int seed = 0; seed < 100; seed++) {
            Random random = new Random(seed);
            SegmentedManager manager = new SegmentedManager();
            TreeMap<Long, Integer> live = new TreeMap<>();
            for (int step = 0; step < 2_000; step++) {
                int operation = random.nextInt(3);
                if (operation == 0 || live.isEmpty()) {
                    int size = random.nextInt(1000) + 1;
                    long address = manager.alloc(size);
                    if (address != SIZE_LIMIT) {
                        live.put(address, size);
                    }
                } else if (operation == 1) {
                    long address = live.keySet().toArray(new Long[0])[random.nextInt(live.size())];
                    int expected = live.remove(address);
                    if (manager.free(address) != expected) {
                        throw new AssertionError("Wrong freed size");
                    }
                } else {
                    long address = live.keySet().toArray(new Long[0])[random.nextInt(live.size())];
                    int extra = random.nextInt(10) + 1;
                    int oldSize = live.get(address);
                    if (manager.expand(address, extra)) {
                        live.put(address, oldSize + extra);
                    }
                }
                manager.verifyForTest(live);
            }
            for (long address : live.keySet()) {
                manager.free(address);
            }
            if (manager.getSize() != 0) {
                throw new AssertionError("Address space was not reclaimed for seed " + seed);
            }
        }
    }

    /* Package-private test hook kept out of the public allocator API. */
    private void verifyForTest(Map<Long, Integer> expected) {
        if (!taken.equals(expected)) {
            throw new AssertionError("Allocator model mismatch");
        }
        long previousEnd = 0;
        for (Map.Entry<Long, Integer> entry : taken.entrySet()) {
            if (entry.getKey() < previousEnd) {
                throw new AssertionError("Overlapping allocations");
            }
            previousEnd = entry.getKey() + entry.getValue();
        }
        if (previousEnd > totalSize) {
            throw new AssertionError("Allocation exceeds address space");
        }
    }
}
