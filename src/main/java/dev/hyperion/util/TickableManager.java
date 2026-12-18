package dev.hyperion.util;

import dev.hyperion.gl.buffers.PersistentSparseAddressableBuffer;

import java.util.concurrent.CopyOnWriteArrayList;

/** Render-thread tick registry with snapshot iteration during callbacks. */
public class TickableManager {
    private static final CopyOnWriteArrayList<UploadingBufferStream> UPLOADERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<DownloadTaskStream> DOWNLOADERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<PersistentSparseAddressableBuffer> SPARSE_BUFFERS = new CopyOnWriteArrayList<>();

    public static void register(UploadingBufferStream stream) {
        UPLOADERS.addIfAbsent(stream);
    }

    public static void register(DownloadTaskStream stream) {
        DOWNLOADERS.addIfAbsent(stream);
    }

    public static void remove(UploadingBufferStream stream) {
        UPLOADERS.remove(stream);
    }

    public static void remove(DownloadTaskStream stream) {
        DOWNLOADERS.remove(stream);
    }

    public static void register(PersistentSparseAddressableBuffer buffer) {
        SPARSE_BUFFERS.addIfAbsent(buffer);
    }

    public static void remove(PersistentSparseAddressableBuffer buffer) {
        SPARSE_BUFFERS.remove(buffer);
    }

    public static void TickAll() {
        // CopyOnWriteArrayList iterators are snapshots. A stream deleted by a
        // callback is not ticked again, and a newly registered stream starts
        // on the next frame rather than mutating this iteration.
        for (UploadingBufferStream stream : UPLOADERS) {
            if (UPLOADERS.contains(stream)) {
                stream.tick();
            }
        }
        for (DownloadTaskStream stream : DOWNLOADERS) {
            if (DOWNLOADERS.contains(stream)) {
                stream.tick();
            }
        }
        for (PersistentSparseAddressableBuffer buffer : SPARSE_BUFFERS) {
            if (SPARSE_BUFFERS.contains(buffer)) {
                buffer.tick();
            }
        }
    }
}
