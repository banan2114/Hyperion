package dev.hyperion.util;

import dev.hyperion.gl.buffers.PersistentSparseAddressableBuffer;

import java.util.ArrayList;
import java.util.List;

public class TickableManager {
    private static final List<UploadingBufferStream> UPLOADERS = new ArrayList<>();
    private static final List<DownloadTaskStream> DOWNLOADERS = new ArrayList<>();
    private static final List<PersistentSparseAddressableBuffer> SPARSE_BUFFERS = new ArrayList<>();

    public static void register(UploadingBufferStream stream) {
        if (!UPLOADERS.contains(stream)) {
            UPLOADERS.add(stream);
        }
    }

    public static void register(DownloadTaskStream stream) {
        if (!DOWNLOADERS.contains(stream)) {
            DOWNLOADERS.add(stream);
        }
    }

    public static void remove(UploadingBufferStream stream) {
        UPLOADERS.remove(stream);
    }

    public static void remove(DownloadTaskStream stream) {
        DOWNLOADERS.remove(stream);
    }

    public static void register(PersistentSparseAddressableBuffer buffer) {
        if (!SPARSE_BUFFERS.contains(buffer)) {
            SPARSE_BUFFERS.add(buffer);
        }
    }

    public static void remove(PersistentSparseAddressableBuffer buffer) {
        SPARSE_BUFFERS.remove(buffer);
    }

    public static void TickAll() {//Should be called at the very end of the frame
        for (int i = 0; i < UPLOADERS.size(); i++) {
            UPLOADERS.get(i).tick();
        }

        for (int i = 0; i < DOWNLOADERS.size(); i++) {
            DOWNLOADERS.get(i).tick();
        }

        for (int i = 0; i < SPARSE_BUFFERS.size(); i++) {
            SPARSE_BUFFERS.get(i).tick();
        }
    }
}
