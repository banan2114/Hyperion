package dev.hyperion.util;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import dev.hyperion.gl.RenderDevice;
import dev.hyperion.gl.buffers.Buffer;
import dev.hyperion.gl.buffers.PersistentClientMappedBuffer;
import dev.hyperion.util.SegmentedManager;

import java.util.ArrayDeque;
import java.util.Deque;

//Download stream from gpu to cpu
public class DownloadTaskStream {
    public interface IDownloadFinishedCallback {void accept(long addr);}

    private static final class Download {
        private long addr;
        private IDownloadFinishedCallback callback;
    }

    private final SegmentedManager allocator = new SegmentedManager();
    private final Deque<Download> downloadPool = new ArrayDeque<>();
    private final RenderDevice device;
    private PersistentClientMappedBuffer buffer;

    private int cidx;
    private final ObjectList<Download>[] allocations;
    public DownloadTaskStream(RenderDevice device, int frames, long size) {
        this.device = device;
        allocator.setLimit(size);
        buffer = device.createClientMappedBuffer(size);
        TickableManager.register(this);
        allocations = new ObjectList[frames];
        for (int i = 0; i < frames; i++) {
            allocations[i] = new ObjectArrayList<>();
        }
    }

    public void download(Buffer source, long offset, int size, IDownloadFinishedCallback callback) {
        long addr = allocator.alloc(size);
        device.copyBuffer(source, buffer, offset, addr, size);
        Download download = this.downloadPool.poll();
        if (download == null) {
            download = new Download();
        }
        download.addr = addr;
        download.callback = callback;
        allocations[cidx].add(download);
    }

    void tick() {
        cidx = (cidx+1)%allocations.length;
        for (var download : allocations[cidx]) {
            download.callback.accept(download.addr + buffer.clientAddress());
            allocator.free(download.addr);
            download.callback = null;
            this.downloadPool.offer(download);
        }
        allocations[cidx].clear();
    }

    public void delete() {
        TickableManager.remove(this);
        buffer.delete();
    }
}
