package dev.hyperion.util;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import dev.hyperion.gl.GlFence;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.gl.buffers.Buffer;
import dev.hyperion.gl.buffers.PersistentClientMappedBuffer;
import dev.hyperion.profiler.RenderPerformanceProfiler;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;

import static dev.hyperion.util.SegmentedManager.SIZE_LIMIT;
import static org.lwjgl.opengl.ARBDirectStateAccess.glCopyNamedBufferSubData;
import static org.lwjgl.opengl.ARBDirectStateAccess.glFlushMappedNamedBufferRange;
import static org.lwjgl.opengl.ARBMapBufferRange.*;
import static org.lwjgl.opengl.GL11.glGetError;
import static org.lwjgl.opengl.GL42.glMemoryBarrier;
import static org.lwjgl.opengl.GL42C.GL_BUFFER_UPDATE_BARRIER_BIT;
import static org.lwjgl.opengl.GL44.GL_CLIENT_MAPPED_BUFFER_BARRIER_BIT;

public class UploadingBufferStream {
    private final SegmentedManager allocationArena = new SegmentedManager();
    private final PersistentClientMappedBuffer uploadBuffer;

    private final Deque<UploadFrame> frames = new ArrayDeque<>();
    private final Deque<UploadFrame> framePool = new ArrayDeque<>();
    private LongArrayList thisFrameAllocations = new LongArrayList();
    private final ObjectArrayList<UploadData> uploadList = new ObjectArrayList<>();
    private final Deque<UploadData> uploadDataPool = new ArrayDeque<>();
    private final LongArrayList flushList = new LongArrayList();
    private boolean deleted;

    public UploadingBufferStream(RenderDevice device, long size) {
        this.allocationArena.setLimit(size);
        this.uploadBuffer = device.createClientMappedBuffer(size);
        TickableManager.register(this);
    }

    private static final int UPLOAD_BLOCK_SIZE = 64 * 1024;

    private long caddr = -1;
    private long offset = 0;
    private long capacity = 0;

    private int allocateBlock(int requested) {
        int blockSize = (int) Math.min(Math.max((long) requested, (long) UPLOAD_BLOCK_SIZE), this.uploadBuffer.size);
        long addr = this.allocationArena.alloc(blockSize);
        if (addr != SIZE_LIMIT) {
            this.capacity = blockSize;
            return (int) addr;
        }
        // A large block can fail near the limit even when the exact upload
        // fits. Retry with the exact size before declaring the stream full.
        if (blockSize != requested) {
            addr = this.allocationArena.alloc(requested);
            if (addr != SIZE_LIMIT) {
                this.capacity = requested;
                return (int) addr;
            }
        }
        this.capacity = 0;
        return (int) SIZE_LIMIT;
    }

    public long upload(Buffer buffer, long destOffset, long size) {
        if (deleted) {
            throw new IllegalStateException("Upload stream is deleted");
        }
        if (size > Integer.MAX_VALUE || size == 0 || size < 0) {
            throw new IllegalArgumentException();
        }
        if (size > this.uploadBuffer.size) {
            throw new IllegalArgumentException("Upload larger than the staging buffer");
        }
        if (destOffset < 0) {
            throw new IllegalStateException();
        }
        if (destOffset > buffer.getSize() - size) {
            throw new IllegalStateException("Destination range is outside the buffer");
        }

        long addr;
        if (this.caddr == -1 || this.offset + size > this.capacity) {
            this.caddr = allocateBlock((int) size);
            // If the upload stream is full, release only the oldest completed
            // frame. glFinish() here stalls the entire render pipeline.
            if (this.caddr == SIZE_LIMIT) {
                this.commit();
                int attempts = 10;
                while (--attempts != 0 && this.caddr == SIZE_LIMIT) {
                    this.tick();
                    if (!this.frames.isEmpty()) {
                        this.frames.peek().fence.await();
                        this.tick();
                    }
                    this.caddr = allocateBlock((int) size);
                    if (this.caddr == SIZE_LIMIT && this.frames.isEmpty()) {
                        break;
                    }
                }
                if (this.caddr == SIZE_LIMIT) {
                    throw new IllegalStateException("Could not allocate memory segment big enough for upload even after force flush");
                }
            }
            this.flushList.add(this.caddr);
            this.offset = size;
            addr = this.caddr;
        } else {
            addr = this.caddr + this.offset;
            this.offset += size;
        }

        if (addr + size > this.uploadBuffer.size) {
            throw new IllegalStateException();
        }

        UploadData entry = this.uploadDataPool.poll();
        if (entry == null) {
            entry = new UploadData();
        }
        entry.target = buffer;
        entry.uploadOffset = addr;
        entry.targetOffset = destOffset;
        entry.size = size;
        this.uploadList.add(entry);

        return this.uploadBuffer.addr + addr;
    }


    public void commit() {
        if (deleted) {
            throw new IllegalStateException("Upload stream is deleted");
        }
        if (this.uploadList.isEmpty() && this.flushList.isEmpty()) {
            this.caddr = -1;
            this.offset = 0;
            this.capacity = 0;
            return;
        }

        // Flush contiguous allocations together, but retain every individual
        // allocation for the later fence-based free.
        for (int i = 0; i < this.flushList.size();) {
            long start = this.flushList.getLong(i);
            long end = start + this.allocationArena.getSize(start);
            int next = i + 1;
            while (next < this.flushList.size()) {
                long candidate = this.flushList.getLong(next);
                if (candidate != end) {
                    break;
                }
                end += this.allocationArena.getSize(candidate);
                next++;
            }
            glFlushMappedNamedBufferRange(this.uploadBuffer.getId(), start, end - start);
            for (int j = i; j < next; j++) {
                this.thisFrameAllocations.add(this.flushList.getLong(j));
            }
            i = next;
        }
        this.flushList.clear();
        glMemoryBarrier(GL_CLIENT_MAPPED_BUFFER_BARRIER_BIT);
        // Execute copies in batches. Chunk uploads and region metadata are
        // often written to consecutive source and destination ranges; one
        // larger GL copy is cheaper than a driver call for every small piece.
        for (int i = 0; i < this.uploadList.size();) {
            UploadData first = this.uploadList.get(i);
            long sourceOffset = first.uploadOffset;
            long targetOffset = first.targetOffset;
            long copySize = first.size;
            int end = i + 1;

            while (end < this.uploadList.size()) {
                UploadData next = this.uploadList.get(end);
                if (next.target != first.target
                        || next.uploadOffset != sourceOffset + copySize
                        || next.targetOffset != targetOffset + copySize) {
                    break;
                }
                copySize += next.size;
                end++;
            }

            glCopyNamedBufferSubData(this.uploadBuffer.getId(), first.target.getId(),
                    sourceOffset, targetOffset, copySize);
            RenderPerformanceProfiler.recordUpload(copySize);
            for (int j = i; j < end; j++) {
                UploadData entry = this.uploadList.get(j);
                entry.target = null;
                this.uploadDataPool.offer(entry);
            }
            i = end;
        }
        this.uploadList.clear();

        glMemoryBarrier(GL_BUFFER_UPDATE_BARRIER_BIT);

        this.caddr = -1;
        this.offset = 0;
        this.capacity = 0;
    }

    public void tick() {
        if (deleted) {
            return;
        }
        this.commit();
        if (!this.thisFrameAllocations.isEmpty()) {
            UploadFrame frame = this.framePool.poll();
            if (frame == null) {
                frame = new UploadFrame();
            }
            frame.fence = new GlFence();
            // Swap the list objects instead of copying every address. The
            // selected frame's old list becomes the empty current-frame list.
            LongArrayList completedAllocations = this.thisFrameAllocations;
            this.thisFrameAllocations = frame.allocations;
            frame.allocations = completedAllocations;
            this.thisFrameAllocations.clear();
            this.frames.add(frame);
        }

        while (!this.frames.isEmpty()) {
            //Since the ordering of frames is the ordering of the gl commands if we encounter an unsignaled fence
            // all the other fences should also be unsignaled
            if (!this.frames.peek().fence.signaled()) {
                break;
            }
            //Release all the allocations from the frame
            var frame = this.frames.pop();
            for (int i = 0; i < frame.allocations.size(); i++) {
                this.allocationArena.free(frame.allocations.getLong(i));
            }
            frame.fence.free();
            frame.fence = null;
            this.framePool.offer(frame);
        }
    }

    public void delete() {
        if (deleted) {
            return;
        }
        TickableManager.remove(this);
        // Submit anything still mapped, create its fence, and wait for every
        // outstanding copy before deleting the persistent staging buffer.
        this.commit();
        this.tick();
        while (!this.frames.isEmpty()) {
            this.frames.peek().fence.await();
            this.tick();
        }
        deleted = true;
        this.uploadBuffer.delete();
        this.frames.clear();
        this.framePool.clear();
        this.thisFrameAllocations.clear();
        this.flushList.clear();
        for (int i = 0; i < this.uploadList.size(); i++) {
            this.uploadList.get(i).target = null;
            this.uploadDataPool.offer(this.uploadList.get(i));
        }
        this.uploadList.clear();
    }

    private static final class UploadFrame {
        private GlFence fence;
        private LongArrayList allocations = new LongArrayList();
    }

    private static final class UploadData {
        private Buffer target;
        private long uploadOffset;
        private long targetOffset;
        private long size;
    }

}
