package dev.hyperion.profiler;

import dev.hyperion.util.FrameTimeProfiler;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Opt-in renderer instrumentation. Enable with
 * {@code -Dhyperion.performance.profiler=true} before creating the client renderer.
 *
 * <p>The disabled path is a single static-boolean check. GPU timestamp queries
 * are owned by {@link FrameTimeProfiler}; results are retired by polling, never
 * by a blocking query-result read.</p>
 */
public final class RenderPerformanceProfiler {
    public enum Stage {
        PIPELINE,
        TRANSLUCENT_PIPELINE,
        REGION_TRAVERSAL,
        REGION_SORT,
        UPLOAD,
        PRIMARY_TERRAIN,
        REGION_RASTER,
        SECTION_RASTER,
        TEMPORAL_TERRAIN,
        TRANSLUCENT_TERRAIN,
        REGION_VISIBILITY,
        REGION_SECTION_SORT,
        OCCLUSION_TRAVERSAL,
        OCCLUSION_WAIT,
        CHUNK_BUILD,
        CHUNK_SORT
    }

    /** A point-in-time report; maps contain one entry per stage. */
    public record Snapshot(
            Map<Stage, TimingStatistics> cpu,
            Map<Stage, TimingStatistics> gpu,
            long activeRegions,
            long visibleRegions,
            long checkedSections,
            long visibleSections,
            long quads,
            long meshWorkgroups,
            long computeWorkgroups,
            long gpuMeshWorkgroups,
            long gpuTaskWorkgroups,
            long gpuComputeWorkgroups,
            long uploadedBytesPerFrame,
            long visibilityReadbacksPerFrame,
            long uploadedBytesTotal,
            long visibilityReadbackRequestsTotal,
            long visibilityReadbacksCompletedTotal,
            long buildOutputs,
            long sortOutputs,
            long buildQuads,
            long sortQuads,
            long completedTraversals,
            long coalescedTraversals,
            long skippedTraversals,
            boolean traversalBusy,
            boolean traversalPending) {

        public Snapshot {
            cpu = Map.copyOf(cpu);
            gpu = Map.copyOf(gpu);
        }
    }

    private static final boolean ENABLED = Boolean.getBoolean("hyperion.performance.profiler");
    private static final FrameTimeProfiler[] GPU_PROFILERS = ENABLED ? createGpuProfilers() : null;
    private static final CpuRing[] CPU_RINGS = ENABLED ? createCpuRings() : null;

    private static final AtomicLong ACTIVE_REGIONS = new AtomicLong();
    private static final AtomicLong VISIBLE_REGIONS = new AtomicLong();
    private static final AtomicLong CHECKED_SECTIONS = new AtomicLong();
    private static final AtomicLong VISIBLE_SECTIONS = new AtomicLong();
    private static final AtomicLong QUADS = new AtomicLong();
    private static final AtomicLong MESH_WORKGROUPS = new AtomicLong();
    private static final AtomicLong COMPUTE_WORKGROUPS = new AtomicLong();
    private static final AtomicLong GPU_MESH_WORKGROUPS = new AtomicLong();
    private static final AtomicLong GPU_TASK_WORKGROUPS = new AtomicLong();
    private static final AtomicLong GPU_COMPUTE_WORKGROUPS = new AtomicLong();
    private static final AtomicLong UPLOADED_BYTES = new AtomicLong();
    private static final AtomicLong FRAME_UPLOADED_BYTES = new AtomicLong();
    private static final AtomicLong LAST_FRAME_UPLOADED_BYTES = new AtomicLong();
    private static final AtomicLong VISIBILITY_READBACK_REQUESTS = new AtomicLong();
    private static final AtomicLong VISIBILITY_READBACKS_COMPLETED = new AtomicLong();
    private static final AtomicLong FRAME_VISIBILITY_READBACKS = new AtomicLong();
    private static final AtomicLong LAST_FRAME_VISIBILITY_READBACKS = new AtomicLong();
    private static final AtomicLong BUILD_OUTPUTS = new AtomicLong();
    private static final AtomicLong SORT_OUTPUTS = new AtomicLong();
    private static final AtomicLong BUILD_QUADS = new AtomicLong();
    private static final AtomicLong SORT_QUADS = new AtomicLong();
    private static final AtomicLong COMPLETED_TRAVERSALS = new AtomicLong();
    private static final AtomicLong COALESCED_TRAVERSALS = new AtomicLong();
    private static final AtomicLong SKIPPED_TRAVERSALS = new AtomicLong();
    private static final AtomicLong TRAVERSAL_BUSY = new AtomicLong();
    private static final AtomicLong TRAVERSAL_PENDING = new AtomicLong();

    private RenderPerformanceProfiler() {
    }

    private static int ringSize(Stage stage) {
        return stage == Stage.PIPELINE || stage == Stage.TRANSLUCENT_PIPELINE ? 128 : 32;
    }

    private static FrameTimeProfiler[] createGpuProfilers() {
        FrameTimeProfiler[] result = new FrameTimeProfiler[Stage.values().length];
        for (Stage stage : Stage.values()) {
            result[stage.ordinal()] = new FrameTimeProfiler(ringSize(stage));
        }
        return result;
    }

    private static CpuRing[] createCpuRings() {
        CpuRing[] result = new CpuRing[Stage.values().length];
        for (Stage stage : Stage.values()) {
            result[stage.ordinal()] = new CpuRing(ringSize(stage));
        }
        return result;
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    public static void cpuStart(Stage stage) {
        if (ENABLED) {
            CPU_RINGS[stage.ordinal()].start();
        }
    }

    public static void cpuEnd(Stage stage) {
        if (ENABLED) {
            CPU_RINGS[stage.ordinal()].end();
        }
    }

    public static void recordCpu(Stage stage, long nanos) {
        if (ENABLED) {
            CPU_RINGS[stage.ordinal()].record(nanos);
        }
    }

    public static void gpuStart(Stage stage) {
        if (ENABLED) {
            GPU_PROFILERS[stage.ordinal()].startQuery();
        }
    }

    public static void gpuEnd(Stage stage) {
        if (ENABLED) {
            GPU_PROFILERS[stage.ordinal()].endQuery();
        }
    }

    /** Polls all timestamp rings. Called on the render thread, never from a worker. */
    public static void poll() {
        if (!ENABLED) {
            return;
        }
        for (FrameTimeProfiler profiler : GPU_PROFILERS) {
            profiler.pollResults();
        }
    }

    public static void recordRegions(long active, long visible) {
        if (ENABLED) {
            ACTIVE_REGIONS.set(active);
            VISIBLE_REGIONS.set(visible);
        }
    }

    public static void recordTraversalSections(long checked, long visible) {
        if (ENABLED) {
            CHECKED_SECTIONS.set(checked);
            VISIBLE_SECTIONS.set(visible);
        }
    }

    public static void recordGeometryStats(long quads) {
        if (ENABLED) {
            QUADS.set(quads);
        }
    }

    public static void recordMeshWorkgroups(long count) {
        if (ENABLED) {
            MESH_WORKGROUPS.addAndGet(count);
        }
    }

    public static void recordComputeWorkgroups(long count) {
        if (ENABLED) {
            COMPUTE_WORKGROUPS.addAndGet(count);
        }
    }

    /** Records the latest deferred GPU workgroup statistics readback. */
    public static void recordGpuWorkgroups(long mesh, long task, long compute) {
        if (ENABLED) {
            GPU_MESH_WORKGROUPS.set(mesh);
            GPU_TASK_WORKGROUPS.set(task);
            GPU_COMPUTE_WORKGROUPS.set(compute);
        }
    }

    public static void recordUpload(long bytes) {
        if (ENABLED && bytes > 0) {
            UPLOADED_BYTES.addAndGet(bytes);
            FRAME_UPLOADED_BYTES.addAndGet(bytes);
        }
    }

    public static void recordVisibilityReadbackRequest(long regions) {
        if (ENABLED) {
            VISIBILITY_READBACK_REQUESTS.incrementAndGet();
        }
    }

    public static void recordVisibilityReadbackComplete(long regions) {
        if (ENABLED) {
            // One completed region-visibility download, irrespective of its byte size.
            VISIBILITY_READBACKS_COMPLETED.incrementAndGet();
            FRAME_VISIBILITY_READBACKS.incrementAndGet();
        }
    }

    public static void recordBuildOutput(long quads) {
        if (ENABLED) {
            BUILD_OUTPUTS.incrementAndGet();
            BUILD_QUADS.addAndGet(Math.max(0, quads));
        }
    }

    public static void recordSortOutput(long quads) {
        if (ENABLED) {
            SORT_OUTPUTS.incrementAndGet();
            SORT_QUADS.addAndGet(Math.max(0, quads));
        }
    }

    public static void recordTraversalCounters(
            long completed, long coalesced, long skipped, boolean busy, boolean pending) {
        if (ENABLED) {
            COMPLETED_TRAVERSALS.set(completed);
            COALESCED_TRAVERSALS.set(coalesced);
            SKIPPED_TRAVERSALS.set(skipped);
            TRAVERSAL_BUSY.set(busy ? 1 : 0);
            TRAVERSAL_PENDING.set(pending ? 1 : 0);
        }
    }

    /**
     * Closes the previous complete frame bucket. The translucent pass runs after
     * the opaque pass, so its uploads are included when the next frame begins.
     */
    public static void beginFrame() {
        if (!ENABLED) {
            return;
        }
        LAST_FRAME_UPLOADED_BYTES.set(FRAME_UPLOADED_BYTES.getAndSet(0));
        LAST_FRAME_VISIBILITY_READBACKS.set(FRAME_VISIBILITY_READBACKS.getAndSet(0));
        MESH_WORKGROUPS.set(0);
        COMPUTE_WORKGROUPS.set(0);
    }

    public static Snapshot snapshot() {
        if (!ENABLED) {
            return emptySnapshot();
        }
        poll();
        EnumMap<Stage, TimingStatistics> cpu = new EnumMap<>(Stage.class);
        EnumMap<Stage, TimingStatistics> gpu = new EnumMap<>(Stage.class);
        for (Stage stage : Stage.values()) {
            cpu.put(stage, CPU_RINGS[stage.ordinal()].statistics());
            gpu.put(stage, GPU_PROFILERS[stage.ordinal()].getStatistics());
        }
        return new Snapshot(
                cpu,
                gpu,
                ACTIVE_REGIONS.get(),
                VISIBLE_REGIONS.get(),
                CHECKED_SECTIONS.get(),
                VISIBLE_SECTIONS.get(),
                QUADS.get(),
                MESH_WORKGROUPS.get(),
                COMPUTE_WORKGROUPS.get(),
                GPU_MESH_WORKGROUPS.get(),
                GPU_TASK_WORKGROUPS.get(),
                GPU_COMPUTE_WORKGROUPS.get(),
                LAST_FRAME_UPLOADED_BYTES.get(),
                LAST_FRAME_VISIBILITY_READBACKS.get(),
                UPLOADED_BYTES.get(),
                VISIBILITY_READBACK_REQUESTS.get(),
                VISIBILITY_READBACKS_COMPLETED.get(),
                BUILD_OUTPUTS.get(),
                SORT_OUTPUTS.get(),
                BUILD_QUADS.get(),
                SORT_QUADS.get(),
                COMPLETED_TRAVERSALS.get(),
                COALESCED_TRAVERSALS.get(),
                SKIPPED_TRAVERSALS.get(),
                TRAVERSAL_BUSY.get() != 0,
                TRAVERSAL_PENDING.get() != 0);
    }

    private static Map<Stage, TimingStatistics> emptyTimings() {
        EnumMap<Stage, TimingStatistics> result = new EnumMap<>(Stage.class);
        for (Stage stage : Stage.values()) {
            result.put(stage, TimingStatistics.empty());
        }
        return result;
    }

    private static Snapshot emptySnapshot() {
        return new Snapshot(
                emptyTimings(), emptyTimings(),
                0, 0, 0, 0, 0, 0, 0, // CPU regions/sections/quads and submitted workgroups
                0, 0, 0, // latest GPU mesh/task/compute workgroups
                0, 0, 0, 0, 0, // frame uploads/readbacks and cumulative counters
                0, 0, 0, 0, // build/sort outputs and quads
                0, 0, 0, // completed/coalesced/skipped traversals
                false, false);
    }

    public static void delete() {
        if (!ENABLED) {
            return;
        }
        for (FrameTimeProfiler profiler : GPU_PROFILERS) {
            profiler.delete();
        }
    }

    private static final class CpuRing {
        private final long[] values;
        private long started;
        private boolean active;
        private int index;
        private int count;

        private CpuRing(int size) {
            values = new long[size];
        }

        private synchronized void start() {
            started = System.nanoTime();
            active = true;
        }

        private synchronized void end() {
            if (active) {
                record(System.nanoTime() - started);
                active = false;
            }
        }

        private synchronized void record(long nanos) {
            if (nanos < 0) {
                return;
            }
            values[index] = nanos;
            index = (index + 1) % values.length;
            if (count < values.length) {
                count++;
            }
        }

        private synchronized TimingStatistics statistics() {
            return TimingStatistics.from(count == values.length
                    ? values
                    : Arrays.copyOf(values, count));
        }
    }
}
