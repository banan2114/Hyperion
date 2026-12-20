package dev.hyperion.util;

import dev.hyperion.profiler.RenderPerformanceProfiler;
import dev.hyperion.profiler.TimingStatistics;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import java.util.Arrays;

import static org.lwjgl.opengl.GL15.glDeleteQueries;

/**
 * A ring of timestamp-query pairs with deferred, non-blocking result reads.
 *
 * <p>A slot is reused only after both timestamps have been read. If every slot
 * is still awaiting the GPU, a new sample is skipped. In particular, this class
 * never calls {@code GL_QUERY_RESULT} to wait for an unfinished query.</p>
 */
public final class FrameTimeProfiler {
    private static final int FREE = 0;
    private static final int STARTED = 1;
    private static final int ENDED = 2;

    private static final class QuerySlot {
        private int startQuery;
        private int endQuery;
        private int state = FREE;
    }

    private final int size;
    /* Allocated only when timestamp queries are actually enabled. */
    private QuerySlot[] slots;
    private long[] samples;
    private int nextSlot;
    private int activeSlot = -1;
    private boolean queriesCreated;
    private boolean queryStarted;
    private int index;
    private int count;
    private long total;

    public FrameTimeProfiler(int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("Timestamp ring size must be positive");
        }
        this.size = size;
    }

    private void ensureStorage() {
        if (slots != null) {
            return;
        }
        slots = new QuerySlot[size];
        for (int i = 0; i < size; i++) {
            slots[i] = new QuerySlot();
        }
        samples = new long[size];
    }

    private static boolean enabled() {
        if (RenderPerformanceProfiler.isEnabled()) {
            return true;
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft != null && minecraft.getDebugOverlay().showDebugScreen();
    }

    private void ensureQueries() {
        if (queriesCreated) {
            return;
        }
        ensureStorage();
        for (QuerySlot slot : slots) {
            slot.startQuery = GL15.glGenQueries();
            slot.endQuery = GL15.glGenQueries();
        }
        queriesCreated = true;
    }

    private int findFreeSlot() {
        for (int i = 0; i < slots.length; i++) {
            int candidate = (nextSlot + i) % slots.length;
            if (slots[candidate].state == FREE) {
                nextSlot = (candidate + 1) % slots.length;
                return candidate;
            }
        }
        return -1;
    }

    private void addSample(long timeNs) {
        if (timeNs < 0) {
            return;
        }
        total -= samples[index];
        samples[index] = timeNs;
        total += timeNs;
        index = (index + 1) % samples.length;
        if (count < samples.length) {
            count++;
        }
    }

    public double getAverageMs() {
        pollResults();
        return count == 0 ? 0 : total / count / 1_000_000.0;
    }

    public TimingStatistics getStatistics() {
        pollResults();
        if (count == 0 || samples == null) {
            return TimingStatistics.empty();
        }
        return TimingStatistics.from(Arrays.copyOf(samples, count));
    }

    /** Retires completed query pairs without waiting for the GPU. */
    public void pollResults() {
        if (!queriesCreated || slots == null || !enabled()) {
            return;
        }
        for (QuerySlot slot : slots) {
            if (slot.state != ENDED) {
                continue;
            }
            if (GL33.glGetQueryObjecti(slot.startQuery, GL33.GL_QUERY_RESULT_AVAILABLE) == 0
                    || GL33.glGetQueryObjecti(slot.endQuery, GL33.GL_QUERY_RESULT_AVAILABLE) == 0) {
                continue;
            }
            long start = GL33.glGetQueryObjectui64(slot.startQuery, GL33.GL_QUERY_RESULT);
            long end = GL33.glGetQueryObjectui64(slot.endQuery, GL33.GL_QUERY_RESULT);
            addSample(end - start);
            slot.state = FREE;
        }
    }

    public void startQuery() {
        // Pairing is expected from the render thread. Close a missed end before
        // reusing the profiler so a slot cannot be stranded in STARTED state.
        if (queryStarted && activeSlot >= 0) {
            endQuery();
        }
        queryStarted = false;
        activeSlot = -1;
        if (!enabled()) {
            return;
        }
        ensureQueries();
        pollResults();
        int slotIndex = findFreeSlot();
        if (slotIndex < 0) {
            return;
        }
        activeSlot = slotIndex;
        QuerySlot slot = slots[slotIndex];
        slot.state = STARTED;
        GL33.glQueryCounter(slot.startQuery, GL33.GL_TIMESTAMP);
        queryStarted = true;
    }

    public void endQuery() {
        if (!queryStarted || activeSlot < 0) {
            return;
        }
        QuerySlot slot = slots[activeSlot];
        GL33.glQueryCounter(slot.endQuery, GL33.GL_TIMESTAMP);
        slot.state = ENDED;
        queryStarted = false;
    }

    public void delete() {
        if (slots != null) {
            for (QuerySlot slot : slots) {
                if (slot.startQuery != 0) {
                    glDeleteQueries(slot.startQuery);
                }
                if (slot.endQuery != 0) {
                    glDeleteQueries(slot.endQuery);
                }
                slot.startQuery = 0;
                slot.endQuery = 0;
                slot.state = FREE;
            }
        }
        slots = null;
        samples = null;
        queriesCreated = false;
        queryStarted = false;
        activeSlot = -1;
        nextSlot = 0;
        index = 0;
        count = 0;
        total = 0;
    }
}
