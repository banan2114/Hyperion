package dev.hyperion.gl.buffers;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import dev.hyperion.Hyperion;
import dev.hyperion.gl.GlFence;
import dev.hyperion.gl.GlObject;
import dev.hyperion.util.TickableManager;
import org.lwjgl.opengl.ARBSparseBuffer;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;

import static org.lwjgl.opengl.ARBDirectStateAccess.glCreateBuffers;
import static org.lwjgl.opengl.ARBDirectStateAccess.glNamedBufferStorage;
import static org.lwjgl.opengl.ARBSparseBuffer.GL_SPARSE_STORAGE_BIT_ARB;
import static org.lwjgl.opengl.GL15C.GL_READ_WRITE;
import static org.lwjgl.opengl.GL15C.glDeleteBuffers;
import static org.lwjgl.opengl.GL11.glGetInteger;
import static org.lwjgl.opengl.NVShaderBufferLoad.*;

import java.util.BitSet;

/** Sparse buffer with page refcounts and fence-delayed decommit. */
public class PersistentSparseAddressableBuffer extends GlObject implements IDeviceMappedBuffer {
    public static long alignUp(long number, long alignment) {
        if (number < 0 || alignment <= 0) {
            throw new IllegalArgumentException("Invalid alignment");
        }
        long delta = number % alignment;
        if (delta == 0) {
            return number;
        }
        return Math.addExact(number, alignment - delta);
    }

    public final long addr;
    public final long size;

    // One MiB pages are intentional: smaller pages fragment NVIDIA's sparse
    // allocator and make deferred decommit more expensive.
    public static final long PAGE_SIZE = 1 << 20;

    public PersistentSparseAddressableBuffer(long size) {
        super(glCreateBuffers());
        if (!Hyperion.SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER || size <= 0) {
            glDeleteBuffers(id);
            super.free0();
            throw new IllegalStateException("Sparse buffers are not supported or size is invalid");
        }
        this.size = alignUp(size, PAGE_SIZE);
        glNamedBufferStorage(id, this.size, GL_SPARSE_STORAGE_BIT_ARB);
        long[] holder = new long[1];
        glMakeNamedBufferResidentNV(id, GL_READ_WRITE);
        glGetNamedBufferParameterui64vNV(id, GL_BUFFER_GPU_ADDRESS_NV, holder);
        addr = holder[0];
        if (addr == 0) {
            glMakeNamedBufferNonResidentNV(id);
            glDeleteBuffers(id);
            super.free0();
            throw new IllegalStateException("Could not make sparse buffer resident");
        }
        TickableManager.register(this);
    }

    private static void doCommit(int buffer, long offset, long size, boolean commit) {
        int previousBinding = glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        GL21.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        try {
            ARBSparseBuffer.glBufferPageCommitmentARB(GL15.GL_ARRAY_BUFFER, offset, size, commit);
        } finally {
            GL21.glBindBuffer(GL15.GL_ARRAY_BUFFER, previousBinding);
        }
    }

    private final Int2IntOpenHashMap allocationCount = new Int2IntOpenHashMap();
    // A zero-refcount page remains resident until a fence created after the
    // draws which could reference it has signaled.
    private final BitSet pendingRelease = new BitSet();
    private final BitSet readyRelease = new BitSet();
    private GlFence releaseFence;

    private int totalPages() {
        return (int) (size / PAGE_SIZE);
    }

    private long pageRange(long address, long length) {
        if (address < 0 || length <= 0 || address > size || length > size - address) {
            throw new IllegalArgumentException("Sparse page range is outside the buffer");
        }
        long first = address / PAGE_SIZE;
        long last = (address + length - 1) / PAGE_SIZE;
        if (last >= totalPages()) {
            throw new IllegalArgumentException("Sparse page range is outside the buffer");
        }
        long count = last - first + 1;
        // Pack first/count instead of allocating a two-element array for every
        // sparse allocation or deallocation.
        return (first << 32) | count;
    }

    private void allocatePages(int page, int pageCount) {
        if (pageCount <= 0) {
            return;
        }
        if (page < 0 || page + pageCount > totalPages()) {
            throw new IllegalArgumentException("Invalid sparse page range");
        }

        // Commit only physically uncommitted pages. A deferred page is still
        // resident, so reallocating it cancels its pending decommit.
        int commitStart = -1;
        for (int i = 0; i < pageCount; i++) {
            int currentPage = page + i;
            int count = allocationCount.get(currentPage);
            boolean deferred = pendingRelease.get(currentPage) || readyRelease.get(currentPage);
            if (deferred) {
                pendingRelease.clear(currentPage);
                readyRelease.clear(currentPage);
            }
            if (count == Integer.MAX_VALUE) {
                throw new IllegalStateException("Sparse page refcount overflow");
            }
            if (count == 0 && !deferred) {
                if (commitStart < 0) {
                    commitStart = currentPage;
                }
            } else if (commitStart >= 0) {
                doCommit(id, PAGE_SIZE * commitStart,
                        PAGE_SIZE * (currentPage - commitStart), true);
                commitStart = -1;
            }
            allocationCount.put(currentPage, count + 1);
        }
        if (commitStart >= 0) {
            doCommit(id, PAGE_SIZE * commitStart,
                    PAGE_SIZE * (page + pageCount - commitStart), true);
        }
    }

    private void deallocatePages(int page, int pageCount) {
        if (pageCount <= 0) {
            return;
        }
        if (page < 0 || page + pageCount > totalPages()) {
            throw new IllegalArgumentException("Invalid sparse page range");
        }

        for (int i = 0; i < pageCount; i++) {
            int currentPage = page + i;
            int count = allocationCount.get(currentPage);
            if (count <= 0) {
                throw new IllegalStateException("Duplicate sparse page deallocation at page " + currentPage);
            }
            int newCount = count - 1;
            allocationCount.put(currentPage, newCount);
            if (newCount == 0) {
                readyRelease.clear(currentPage);
                pendingRelease.set(currentPage);
            } else {
                // A live page must never be decommited, even if an older
                // deferred marker was left behind.
                pendingRelease.clear(currentPage);
                readyRelease.clear(currentPage);
            }
        }
    }

    private void flushReadyReleases() {
        int first = readyRelease.nextSetBit(0);
        while (first >= 0) {
            if (allocationCount.get(first) != 0) {
                // Defensive check for a stale marker: a live page is never
                // decommited and must not be discarded from the refcount map.
                readyRelease.clear(first);
                first = readyRelease.nextSetBit(first + 1);
                continue;
            }
            int end = first + 1;
            while (end < totalPages() && readyRelease.get(end) && allocationCount.get(end) == 0) {
                end++;
            }
            doCommit(id, PAGE_SIZE * first, PAGE_SIZE * (end - first), false);
            for (int page = first; page < end; page++) {
                allocationCount.remove(page);
            }
            readyRelease.clear(first, end);
            first = readyRelease.nextSetBit(end);
        }
    }

    public void tick() {
        if (isFreed()) {
            return;
        }
        if (releaseFence != null) {
            if (!releaseFence.signaled()) {
                return;
            }
            releaseFence.free();
            releaseFence = null;
            flushReadyReleases();
        } else if (!readyRelease.isEmpty()) {
            flushReadyReleases();
        }

        if (!pendingRelease.isEmpty()) {
            readyRelease.or(pendingRelease);
            pendingRelease.clear();
            // This fence is submitted after the current frame's draw commands.
            // Decommit happens only after a later tick observes it signaled.
            releaseFence = new GlFence();
        }
    }

    public int getPagesCommitted() {
        // Zero-refcount pages remain in the map until their deferred decommit,
        // so this is also the physical resident-page count during the delay.
        return allocationCount.size();
    }

    public void ensureAllocated(long addr, long size) {
        if (size <= 0) {
            return;
        }
        long range = pageRange(addr, size);
        allocatePages((int) (range >>> 32), (int) range);
    }

    public void deallocate(long addr, long size) {
        if (size <= 0) {
            return;
        }
        long range = pageRange(addr, size);
        deallocatePages((int) (range >>> 32), (int) range);
    }

    @Override
    public long getDeviceAddress() {
        return addr;
    }

    public void delete() {
        if (isFreed()) {
            return;
        }
        TickableManager.remove(this);
        // Wait for the last fence (or submit one if this buffer was disposed
        // between ticks) before making the object non-resident and deleting it.
        GlFence fence = releaseFence;
        if (fence == null) {
            fence = new GlFence();
        } else {
            releaseFence = null;
        }
        fence.await();
        fence.free();
        pendingRelease.clear();
        readyRelease.clear();
        allocationCount.clear();
        super.free0();
        glMakeNamedBufferNonResidentNV(id);
        glDeleteBuffers(id);
    }

    @Override
    public void free() {
        this.delete();
    }

    @Override
    public long getSize() {
        return size;
    }
}
