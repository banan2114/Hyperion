package dev.hyperion.util;

import dev.hyperion.gl.GlFence;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.gl.buffers.Buffer;
import dev.hyperion.gl.buffers.PersistentClientMappedBuffer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;

import static org.lwjgl.opengl.GL44.GL_CLIENT_MAPPED_BUFFER_BARRIER_BIT;

/** GPU-to-CPU downloads with explicit fence-based completion. */
public class DownloadTaskStream {
    public interface IDownloadFinishedCallback {
        void accept(long addr);
    }

    private static final class Download {
        private long addr;
        private IDownloadFinishedCallback callback;
    }

    private static final class DownloadBatch {
        private final ArrayList<Download> downloads = new ArrayList<>();
        private GlFence fence;
    }

    private final SegmentedManager allocator = new SegmentedManager();
    private final Deque<Download> downloadPool = new ArrayDeque<>();
    private final RenderDevice device;
    private final PersistentClientMappedBuffer buffer;
    private final int maxPendingBatches;
    private final Deque<DownloadBatch> completed = new ArrayDeque<>();
    private final Deque<DownloadBatch> batchPool = new ArrayDeque<>();

    // Copies which have been queued during this frame. A fence is created only
    // when the batch is sealed, after all of its copy commands were submitted.
    private DownloadBatch current = new DownloadBatch();
    private boolean processingCallback;
    private boolean deleted;

    public DownloadTaskStream(RenderDevice device, int frames, long size) {
        if (frames <= 0 || size <= 0) {
            throw new IllegalArgumentException("Download stream dimensions must be positive");
        }
        this.device = device;
        this.maxPendingBatches = frames;
        allocator.setLimit(size);
        buffer = device.createClientMappedBuffer(size, true);
        TickableManager.register(this);
    }

    public void download(Buffer source, long offset, int size, IDownloadFinishedCallback callback) {
        if (deleted) {
            throw new IllegalStateException("Download stream is deleted");
        }
        if (source == null || callback == null || size <= 0 || offset < 0
                || offset > source.getSize() - size || size > buffer.getSize()) {
            throw new IllegalArgumentException("Invalid download range");
        }

        if (!processingCallback && completed.size() >= maxPendingBatches) {
            sealCurrent();
            if (!awaitOldest()) {
                throw new IllegalStateException("Could not make room for download");
            }
        }

        long addr;
        while (true) {
            addr = allocator.alloc(size);
            if (addr != SegmentedManager.SIZE_LIMIT) {
                break;
            }
            if (processingCallback) {
                throw new IllegalStateException("Download buffer is full inside a completion callback");
            }
            // Apply backpressure instead of passing -1 to glCopyNamedBufferSubData.
            sealCurrent();
            if (!awaitOldest()) {
                throw new IllegalStateException("Download buffer is full and no copy is pending");
            }
        }

        Download download = this.downloadPool.poll();
        if (download == null) {
            download = new Download();
        }
        download.addr = addr;
        download.callback = callback;
        try {
            device.copyBuffer(source, buffer, offset, addr, size);
        } catch (RuntimeException | Error e) {
            allocator.free(addr);
            download.callback = null;
            this.downloadPool.offer(download);
            throw e;
        }
        current.downloads.add(download);
    }

    private void sealCurrent() {
        if (current.downloads.isEmpty()) {
            return;
        }
        // All copies in this batch target the same persistent mapping. One
        // barrier after the batch is sufficient before its fence/callback.
        device.barrier(GL_CLIENT_MAPPED_BUFFER_BARRIER_BIT);
        if (current.fence == null) {
            current.fence = new GlFence();
        }
        completed.add(current);
        current = obtainBatch();
    }

    private DownloadBatch obtainBatch() {
        DownloadBatch batch = batchPool.poll();
        return batch == null ? new DownloadBatch() : batch;
    }

    private boolean awaitOldest() {
        DownloadBatch batch = completed.peek();
        if (batch == null) {
            return false;
        }
        batch.fence.await();
        completed.removeFirst();
        releaseBatch(batch, true);
        return true;
    }

    private void releaseBatch(DownloadBatch batch, boolean invokeCallbacks) {
        processingCallback = true;
        RuntimeException failure = null;
        try {
            for (Download download : batch.downloads) {
                try {
                    if (invokeCallbacks) {
                        download.callback.accept(download.addr + buffer.clientAddress());
                    }
                } catch (RuntimeException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                } finally {
                    allocator.free(download.addr);
                    download.callback = null;
                    downloadPool.offer(download);
                }
            }
        } finally {
            batch.downloads.clear();
            if (batch.fence != null) {
                batch.fence.free();
                batch.fence = null;
            }
            processingCallback = false;
            batchPool.offer(batch);
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void processCompleted() {
        while (!completed.isEmpty() && completed.peek().fence.signaled()) {
            DownloadBatch batch = completed.removeFirst();
            releaseBatch(batch, true);
        }
    }

    void tick() {
        if (deleted) {
            return;
        }
        sealCurrent();
        processCompleted();
    }

    public void delete() {
        if (deleted) {
            return;
        }
        TickableManager.remove(this);
        deleted = true;
        try {
            // Cancel callbacks during disposal, but do not delete the mapped
            // buffer until every queued copy has completed. This is deliberately
            // a drain, not glFinish(): it waits only for this stream's fences.
            sealCurrent();
            while (!completed.isEmpty()) {
                DownloadBatch batch = completed.peek();
                batch.fence.await();
                completed.removeFirst();
                releaseBatch(batch, false);
            }
        } finally {
            buffer.delete();
            allocator.clear();
            current.downloads.clear();
            completed.clear();
            batchPool.clear();
        }
    }
}
