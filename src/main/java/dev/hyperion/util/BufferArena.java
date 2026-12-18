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
        if (this.buffer != null) {
            return;
        }
        this.buffer = this.sparse
                ? this.device.createSparseBuffer(80000000000L) // 80 GB sparse address space
                : this.device.createDeviceOnlyMappedBuffer(this.memory_size);
    }

    public long getDeviceAddress() {
        return this.buffer == null ? 0 : this.buffer.getDeviceAddress();
    }

    public int allocQuads(int quadCount) {
        ensureBuffer();
        int addr = (int) segments.alloc(quadCount);
        if (addr == SegmentedManager.SIZE_LIMIT) {
            return addr;
        }
        totalQuads += quadCount;
        if (buffer instanceof PersistentSparseAddressableBuffer psab) {
            psab.ensureAllocated(Integer.toUnsignedLong(addr) * 4L * vertexFormatSize, quadCount * 4L * vertexFormatSize);
        }
        return addr;
    }

    public void free(int addr) {
        int count = segments.free(addr);
        totalQuads -= count;
        if (buffer instanceof PersistentSparseAddressableBuffer psab) {
            psab.deallocate(Integer.toUnsignedLong(addr) * 4L * vertexFormatSize, count * 4L * vertexFormatSize);
        }
    }

    public long upload(UploadingBufferStream stream, int addr) {
        ensureBuffer();
        return stream.upload(buffer, Integer.toUnsignedLong(addr)*4L*vertexFormatSize, (int) segments.getSize(addr)*4*vertexFormatSize);
    }

    public void delete() {
        if (this.buffer != null) {
            this.buffer.delete();
            this.buffer = null;
        }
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
        return this.segments.getSize(addr) == quads;
    }
}
