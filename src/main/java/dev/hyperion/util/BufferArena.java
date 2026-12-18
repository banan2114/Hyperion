package dev.hyperion.util;

import dev.hyperion.Hyperion;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.gl.buffers.IDeviceMappedBuffer;
import dev.hyperion.gl.buffers.PersistentSparseAddressableBuffer;

// Sparse pages are reference-counted by PersistentSparseAddressableBuffer;
// their decommit is deferred to a frame tick to avoid driver stalls.
public class BufferArena {
    SegmentedManager segments = new SegmentedManager();
    private final RenderDevice device;
    // Null until the first real allocation. In particular, do not reserve
    // gigabytes of fallback VRAM (or an 80 GB sparse address space) just to
    // construct the world renderer.
    public IDeviceMappedBuffer buffer;
    private long totalQuads;
    private final int vertexFormatSize;

    private final long memory_size;
    private final boolean sparse;
    private boolean deleted;


    public BufferArena(RenderDevice device, long memory, int vertexFormatSize) {
        this.device = device;
        this.vertexFormatSize = vertexFormatSize;
        this.memory_size = memory;
        this.sparse = Hyperion.SUPPORTS_PERSISTENT_SPARSE_ADDRESSABLE_BUFFER;
        if (!this.sparse) {
            this.segments.setLimit(memory/(4L*this.vertexFormatSize));
        }
        // Reserve index 0 without touching the GPU buffer.
        int reserved = (int) this.segments.alloc(1);
        if (reserved != SegmentedManager.SIZE_LIMIT) {
            this.totalQuads = 1;
        }
    }

    private void ensureBuffer() {
        if (this.deleted) {
            throw new IllegalStateException("Buffer arena is deleted");
        }
        if (this.buffer != null) {
            return;
        }
        this.buffer = this.sparse
                ? this.device.createSparseBuffer(80000000000L) // 80 GB sparse address space
                : this.device.createDeviceOnlyMappedBuffer(this.memory_size);
    }

    public long getDeviceAddress() {
        // RenderPipeline captures arena addresses while filling the scene
        // uniform, potentially before the first chunk allocation.
        ensureBuffer();
        return this.buffer.getDeviceAddress();
    }

    public int allocQuads(int quadCount) {
        if (this.deleted) {
            throw new IllegalStateException("Buffer arena is deleted");
        }
        if (quadCount <= 0) {
            throw new IllegalArgumentException("Quad count must be positive");
        }
        int addr = (int) segments.alloc(quadCount);
        if (addr == SegmentedManager.SIZE_LIMIT) {
            return addr;
        }
        try {
            // Do not reserve a GPU buffer for an allocation which did not fit.
            ensureBuffer();
            if (buffer instanceof PersistentSparseAddressableBuffer psab) {
                psab.ensureAllocated(Integer.toUnsignedLong(addr) * 4L * vertexFormatSize,
                        quadCount * 4L * vertexFormatSize);
            }
        } catch (RuntimeException | Error e) {
            segments.free(addr);
            throw e;
        }
        totalQuads += quadCount;
        return addr;
    }

    public void free(int addr) {
        int count = (int) segments.getSize(addr);
        // Deallocate GPU pages first. If that fails, the CPU allocation remains
        // tracked and the failure is visible instead of causing a double free.
        if (buffer instanceof PersistentSparseAddressableBuffer psab) {
            psab.deallocate(Integer.toUnsignedLong(addr) * 4L * vertexFormatSize,
                    count * 4L * vertexFormatSize);
        }
        int freed = segments.free(addr);
        totalQuads -= freed;
        if (totalQuads < 0) {
            throw new IllegalStateException("Arena quad count underflow");
        }
    }

    public long upload(UploadingBufferStream stream, int addr) {
        return upload(stream, addr, (int) segments.getSize(addr));
    }

    /**
     * Uploads only the live quad range. The allocation may have a larger
     * capacity after a previous rebuild, but stale tail data is not uploaded.
     */
    public long upload(UploadingBufferStream stream, int addr, int quads) {
        int capacity = (int) segments.getSize(addr);
        if (!canReuseCapacity(capacity, quads)) {
            throw new IllegalArgumentException("Quad range exceeds allocation capacity");
        }
        ensureBuffer();
        return stream.upload(buffer, Integer.toUnsignedLong(addr) * 4L * vertexFormatSize,
                uploadSize(quads, vertexFormatSize));
    }

    public void delete() {
        if (this.deleted) {
            return;
        }
        this.deleted = true;
        if (this.buffer != null) {
            this.buffer.delete();
            this.buffer = null;
        }
        this.segments.clear();
        this.totalQuads = 0;
    }

    public int getAllocatedMB() {
        if (this.buffer == null) {
            return 0;
        }
        if (buffer instanceof PersistentSparseAddressableBuffer psab) {
            return (int) ((psab.getPagesCommitted() * PersistentSparseAddressableBuffer.PAGE_SIZE) / (1024 * 1024));
        } else {
            return (int) (memory_size/(1024*1024));
        }
    }

    public int getUsedMB() {
        return (int) ((totalQuads * vertexFormatSize * 4)/(1024*1024));
    }

    public long getMemoryUsed() {
        if (this.buffer == null) {
            return 0;
        }
        if (buffer instanceof PersistentSparseAddressableBuffer psab) {
            return (psab.getPagesCommitted() * PersistentSparseAddressableBuffer.PAGE_SIZE);
        } else {
            return memory_size;
        }
    }

    public float getFragmentation() {
        long used = getMemoryUsed();
        if (used == 0) {
            return 0;
        }
        long expected = totalQuads * vertexFormatSize * 4;
        return (float) ((double)expected/used);
    }

    public boolean canReuse(int addr, int quads) {
        return canReuseCapacity(this.segments.getSize(addr), quads);
    }

    static boolean canReuseCapacity(long capacity, int quads) {
        return quads > 0 && capacity >= quads;
    }

    static long uploadSize(int quads, int vertexFormatSize) {
        if (quads <= 0 || vertexFormatSize <= 0) {
            throw new IllegalArgumentException("Quad count and vertex format size must be positive");
        }
        return quads * 4L * vertexFormatSize;
    }
}
