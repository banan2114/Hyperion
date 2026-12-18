package dev.hyperion.gl.buffers;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import dev.hyperion.Hyperion;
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

public class PersistentSparseAddressableBuffer extends GlObject implements IDeviceMappedBuffer {
    public static long alignUp(long number, long alignment) {
        long delta = number % alignment;
        return delta == 0?number: number + (alignment - delta);
    }

    public final long addr;
    public final long size;

    //The reason the page size is now 1mb is cause the nv driver doesnt defrag the sparse allocations easily
    // meaning smaller pages result in more fragmented memory and not happy for the driver
    // 1mb seems to work well
    public static final long PAGE_SIZE = 1<<20;//16

    public PersistentSparseAddressableBuffer(long size) {
        super(glCreateBuffers());
        if (!Hyperion.SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER) {
            throw new IllegalStateException();
        }
        this.size = alignUp(size, PAGE_SIZE);
        glNamedBufferStorage(id, size, GL_SPARSE_STORAGE_BIT_ARB);
        long[] holder = new long[1];
        glMakeNamedBufferResidentNV(id, GL_READ_WRITE);
        glGetNamedBufferParameterui64vNV(id, GL_BUFFER_GPU_ADDRESS_NV, holder);
        addr = holder[0];
        if (addr == 0) {
            throw new IllegalStateException();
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
    // Zero-refcount pages stay resident for one frame. pendingRelease is
    // moved to readyRelease at tick; ready pages are decommited at the next
    // tick, after the draw commands which could still reference them.
    private final BitSet pendingRelease = new BitSet();
    private final BitSet readyRelease = new BitSet();

    private void allocatePages(int page, int pageCount) {
        if (pageCount <= 0) {
            return;
        }

        // Commit only physically uncommitted pages. A deferred page is still
        // resident, so reallocating it just cancels its pending decommit.
        int commitStart = -1;
        for (int i = 0; i < pageCount; i++) {
            int currentPage = page + i;
            int count = allocationCount.get(currentPage);
            boolean deferred = pendingRelease.get(currentPage) || readyRelease.get(currentPage);
            if (deferred) {
                pendingRelease.clear(currentPage);
                readyRelease.clear(currentPage);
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

        for (int i = 0; i < pageCount; i++) {
            int currentPage = page + i;
            int count = allocationCount.get(currentPage);
            // Ignore a duplicate free instead of underflowing the refcount.
            if (count <= 0) {
                continue;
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
            int end = readyRelease.nextClearBit(first);
            doCommit(id, PAGE_SIZE * first, PAGE_SIZE * (end - first), false);
            for (int page = first; page < end; page++) {
                allocationCount.remove(page);
            }
            readyRelease.clear(first, end);
            first = readyRelease.nextSetBit(end);
        }
    }

    public void tick() {
        flushReadyReleases();
        if (!pendingRelease.isEmpty()) {
            readyRelease.or(pendingRelease);
            pendingRelease.clear();
        }
    }

    public int getPagesCommitted() {
        return allocationCount.size();
    }

    public void ensureAllocated(long addr, long size) {
        if (size <= 0) {
            return;
        }
        int pstart = (int) (addr/PAGE_SIZE);
        int pend   = (int) ((addr+size+PAGE_SIZE-1)/PAGE_SIZE);
        allocatePages(pstart, pend-pstart);
    }

    public void deallocate(long addr, long size) {
        if (size <= 0) {
            return;
        }
        int pstart = (int) (addr/PAGE_SIZE);
        int pend   = (int) ((addr+size+PAGE_SIZE-1)/PAGE_SIZE);
        deallocatePages(pstart, pend-pstart);
    }

    @Override
    public long getDeviceAddress() {
        return addr;
    }

    public void delete() {
        TickableManager.remove(this);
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