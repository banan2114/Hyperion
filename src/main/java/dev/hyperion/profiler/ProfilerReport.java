package dev.hyperion.profiler;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Writes raw frame samples and human-readable profiler reports. */
public final class ProfilerReport {
    public record Run(
            String id,
            boolean requestedHyperionEnabled,
            boolean actualHyperionEnabled,
            boolean rendererPresent,
            boolean complete,
            Map<String, String> metadata,
            List<FrameTimeRecorder.Sample> samples,
            FrameTimeRecorder.Statistics statistics,
            String invalidReason,
            Path csvPath,
            Path summaryPath) {

        public Run {
            metadata = Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
            samples = List.copyOf(samples);
        }

        public boolean isValid() {
            return complete
                    && invalidReason == null
                    && statistics != null
                    && actualHyperionEnabled == requestedHyperionEnabled
                    && rendererPresent == requestedHyperionEnabled;
        }

        /** Metadata which must match for two runs to form a comparison. */
        public Map<String, String> comparisonMetadata() {
            return metadata;
        }
    }

    public record Comparison(Path path, boolean comparable, String invalidReason) {
    }

    private ProfilerReport() {
    }

    /** Writes one run, including its warmup and measured raw frames. */
    public static Run writeRun(
            Path directory,
            String id,
            Map<String, String> metadata,
            FrameTimeRecorder recorder,
            boolean actualHyperionEnabled,
            boolean rendererPresent) throws IOException {
        Files.createDirectories(directory);
        List<FrameTimeRecorder.Sample> samples = recorder.samples();
        FrameTimeRecorder.Statistics statistics = recorder.measuredSampleCount() == 0
                ? null
                : recorder.statistics();
        String safeId = safeId(id);
        Path csv = directory.resolve(safeId + ".csv");
        Path summary = directory.resolve(safeId + ".txt");
        writeCsv(csv, samples);

        Map<String, String> reportMetadata = new LinkedHashMap<>(metadata);
        reportMetadata.put("run_id", id);
        reportMetadata.put("requested_hyperion_enabled", Boolean.toString(recorder.isRequestedHyperionEnabled()));
        reportMetadata.put("actual_hyperion_enabled", Boolean.toString(actualHyperionEnabled));
        reportMetadata.put("renderer_present", Boolean.toString(rendererPresent));
        reportMetadata.put("warmup_frames_requested", Integer.toString(recorder.requestedWarmupFrames()));
        reportMetadata.put("warmup_frames_recorded", Integer.toString(recorder.warmupSampleCount()));
        reportMetadata.put("sample_frames_requested", Integer.toString(recorder.requestedSampleFrames()));
        reportMetadata.put("sample_frames_recorded", Integer.toString(recorder.measuredSampleCount()));
        reportMetadata.put("complete", Boolean.toString(recorder.isComplete()));
        reportMetadata.put("status", recorder.isValid() ? "MEASURED" : "INVALID");
        if (recorder.invalidReason() != null) {
            reportMetadata.put("invalid_reason", recorder.invalidReason());
        }
        if (statistics != null) {
            reportMetadata.put("average_fps", Double.toString(statistics.averageFps()));
            reportMetadata.put("average_frame_ms", Double.toString(statistics.averageFrameMs()));
            reportMetadata.put("minimum_frame_ms", Double.toString(statistics.minimumFrameMs()));
            reportMetadata.put("maximum_frame_ms", Double.toString(statistics.maximumFrameMs()));
            reportMetadata.put("median_frame_ms", Double.toString(statistics.medianFrameMs()));
            reportMetadata.put("p95_frame_ms", Double.toString(statistics.p95FrameMs()));
            reportMetadata.put("p99_frame_ms", Double.toString(statistics.p99FrameMs()));
            reportMetadata.put("one_percent_low_frame_ms", Double.toString(statistics.onePercentLowFrameMs()));
            reportMetadata.put("one_percent_low_fps", Double.toString(statistics.onePercentLowFps()));
        }
        reportMetadata.put("csv", csv.getFileName().toString());
        writeProperties(summary, reportMetadata);
        return new Run(id, recorder.isRequestedHyperionEnabled(), actualHyperionEnabled,
                rendererPresent, recorder.isComplete(), metadata, samples, statistics,
                recorder.invalidReason(), csv, summary);
    }

    /** Writes renderer-stage and visibility metrics for one enabled run. */
    public static Path writePerformanceSummary(
            Path directory,
            String id,
            Map<String, String> metadata,
            RenderPerformanceProfiler.Snapshot snapshot,
            FrameTimeRecorder.Statistics frameStatistics) throws IOException {
        Files.createDirectories(directory);
        Map<String, String> values = new LinkedHashMap<>(metadata);
        values.put("run_id", id);
        values.put("status", "MEASURED");
        if (frameStatistics != null) {
            values.put("frame_median_ms", Double.toString(frameStatistics.medianFrameMs()));
            values.put("frame_p95_ms", Double.toString(frameStatistics.p95FrameMs()));
            values.put("frame_p99_ms", Double.toString(frameStatistics.p99FrameMs()));
            values.put("frame_one_percent_low_ms", Double.toString(frameStatistics.onePercentLowFrameMs()));
            values.put("frame_one_percent_low_fps", Double.toString(frameStatistics.onePercentLowFps()));
        }
        for (RenderPerformanceProfiler.Stage stage : RenderPerformanceProfiler.Stage.values()) {
            String prefix = stage.name().toLowerCase(java.util.Locale.ROOT);
            addTiming(values, "cpu_" + prefix, snapshot.cpu().get(stage));
            addTiming(values, "gpu_" + prefix, snapshot.gpu().get(stage));
        }
        values.put("active_regions", Long.toString(snapshot.activeRegions()));
        values.put("visible_regions", Long.toString(snapshot.visibleRegions()));
        values.put("checked_sections", Long.toString(snapshot.checkedSections()));
        values.put("visible_sections", Long.toString(snapshot.visibleSections()));
        values.put("quads", Long.toString(snapshot.quads()));
        values.put("mesh_workgroups_submitted", Long.toString(snapshot.meshWorkgroups()));
        values.put("compute_workgroups_submitted", Long.toString(snapshot.computeWorkgroups()));
        values.put("gpu_mesh_workgroups_latest", Long.toString(snapshot.gpuMeshWorkgroups()));
        values.put("gpu_task_workgroups_latest", Long.toString(snapshot.gpuTaskWorkgroups()));
        values.put("gpu_compute_workgroups_latest", Long.toString(snapshot.gpuComputeWorkgroups()));
        values.put("uploaded_bytes_previous_frame", Long.toString(snapshot.uploadedBytesPerFrame()));
        values.put("uploaded_bytes_total", Long.toString(snapshot.uploadedBytesTotal()));
        values.put("visibility_readbacks_previous_frame", Long.toString(snapshot.visibilityReadbacksPerFrame()));
        values.put("visibility_readback_requests_total", Long.toString(snapshot.visibilityReadbackRequestsTotal()));
        values.put("visibility_readbacks_completed_total", Long.toString(snapshot.visibilityReadbacksCompletedTotal()));
        values.put("build_outputs", Long.toString(snapshot.buildOutputs()));
        values.put("sort_outputs", Long.toString(snapshot.sortOutputs()));
        values.put("build_quads", Long.toString(snapshot.buildQuads()));
        values.put("sort_quads", Long.toString(snapshot.sortQuads()));
        values.put("completed_traversals", Long.toString(snapshot.completedTraversals()));
        values.put("coalesced_traversals", Long.toString(snapshot.coalescedTraversals()));
        values.put("skipped_traversals", Long.toString(snapshot.skippedTraversals()));
        values.put("traversal_busy", Boolean.toString(snapshot.traversalBusy()));
        values.put("traversal_pending", Boolean.toString(snapshot.traversalPending()));
        Path path = directory.resolve(safeId(id) + ".txt");
        writeProperties(path, values);
        return path;
    }

    private static void addTiming(Map<String, String> values, String prefix, TimingStatistics statistics) {
        if (statistics == null) {
            return;
        }
        values.put(prefix + "_samples", Long.toString(statistics.samples()));
        values.put(prefix + "_average_ms", Double.toString(statistics.averageMs()));
        values.put(prefix + "_median_ms", Double.toString(statistics.medianMs()));
        values.put(prefix + "_p95_ms", Double.toString(statistics.p95Ms()));
        values.put(prefix + "_p99_ms", Double.toString(statistics.p99Ms()));
        values.put(prefix + "_min_ms", Double.toString(statistics.minimumMs()));
        values.put(prefix + "_max_ms", Double.toString(statistics.maximumMs()));
    }

    /**
     * Writes a paired report. Invalid or mismatched runs are reported as
     * INVALID rather than producing misleading FPS ratios.
     */
    public static Comparison writeComparison(Path directory, String id, Run enabled, Run disabled)
            throws IOException {
        return writeComparison(directory, id, enabled, disabled, null);
    }

    /** Writes a pair while preserving an explicit failure reason from the harness. */
    public static Comparison writeComparison(
            Path directory,
            String id,
            Run enabled,
            Run disabled,
            String failureReason) throws IOException {
        Files.createDirectories(directory);
        String reason = failureReason != null ? failureReason : comparisonInvalidReason(enabled, disabled);
        boolean comparable = reason == null;
        Path path = directory.resolve(safeId(id) + ".txt");
        List<String> lines = new ArrayList<>();
        lines.add("status=" + (comparable ? "COMPARABLE" : "INVALID"));
        lines.add("enabled_run=" + (enabled == null ? "missing" : enabled.id()));
        lines.add("disabled_run=" + (disabled == null ? "missing" : disabled.id()));
        if (!comparable) {
            lines.add("invalid_reason=" + singleLine(reason));
        }
        if (enabled != null) {
            addRunSummary(lines, "enabled", enabled);
        }
        if (disabled != null) {
            addRunSummary(lines, "disabled", disabled);
        }
        if (comparable) {
            double fpsRatio = enabled.statistics().averageFps() / disabled.statistics().averageFps();
            double frameTimeRatio = enabled.statistics().averageFrameMs()
                    / disabled.statistics().averageFrameMs();
            lines.add("enabled_average_fps=" + enabled.statistics().averageFps());
            lines.add("disabled_average_fps=" + disabled.statistics().averageFps());
            lines.add("enabled_average_frame_ms=" + enabled.statistics().averageFrameMs());
            lines.add("disabled_average_frame_ms=" + disabled.statistics().averageFrameMs());
            lines.add("enabled_to_disabled_fps_ratio=" + fpsRatio);
            lines.add("enabled_to_disabled_frame_time_ratio=" + frameTimeRatio);
            lines.add("enabled_p95_frame_ms=" + enabled.statistics().p95FrameMs());
            lines.add("disabled_p95_frame_ms=" + disabled.statistics().p95FrameMs());
            lines.add("enabled_p99_frame_ms=" + enabled.statistics().p99FrameMs());
            lines.add("disabled_p99_frame_ms=" + disabled.statistics().p99FrameMs());
            lines.add("enabled_one_percent_low_frame_ms=" + enabled.statistics().onePercentLowFrameMs());
            lines.add("disabled_one_percent_low_frame_ms=" + disabled.statistics().onePercentLowFrameMs());
            lines.add("enabled_one_percent_low_fps=" + enabled.statistics().onePercentLowFps());
            lines.add("disabled_one_percent_low_fps=" + disabled.statistics().onePercentLowFps());
            addMetadata(lines, enabled.comparisonMetadata());
        } else {
            if (enabled != null) {
                addMetadata(lines, "enabled_", enabled.comparisonMetadata());
            }
            if (disabled != null) {
                addMetadata(lines, "disabled_", disabled.comparisonMetadata());
            }
        }
        writeLines(path, lines);
        return new Comparison(path, comparable, reason);
    }

    /** Writes an invalid report when a pair could not be started or completed. */
    public static Path writeInvalidReport(
            Path directory,
            String id,
            Map<String, String> metadata,
            String reason) throws IOException {
        Files.createDirectories(directory);
        Path path = directory.resolve(safeId(id) + ".txt");
        List<String> lines = new ArrayList<>();
        lines.add("status=INVALID");
        lines.add("invalid_reason=" + singleLine(reason));
        addMetadata(lines, metadata);
        writeLines(path, lines);
        return path;
    }

    private static String comparisonInvalidReason(Run enabled, Run disabled) {
        if (enabled == null || disabled == null) {
            return "Both Hyperion-enabled and Hyperion-disabled runs are required";
        }
        if (!enabled.isValid()) {
            return "Hyperion-enabled run is invalid: " + invalidReason(enabled);
        }
        if (!disabled.isValid()) {
            return "Hyperion-disabled run is invalid: " + invalidReason(disabled);
        }
        if (!enabled.requestedHyperionEnabled() || disabled.requestedHyperionEnabled()) {
            return "The pair must contain one enabled and one disabled run";
        }
        if (!enabled.comparisonMetadata().equals(disabled.comparisonMetadata())) {
            return "GPU, world, render-distance, or settings metadata changed between runs";
        }
        return null;
    }

    private static String invalidReason(Run run) {
        return run.invalidReason() == null ? "run did not complete cleanly" : run.invalidReason();
    }

    private static void addRunSummary(List<String> lines, String prefix, Run run) {
        lines.add(prefix + "_csv=" + run.csvPath.getFileName());
        lines.add(prefix + "_summary=" + run.summaryPath.getFileName());
        lines.add(prefix + "_requested_hyperion_enabled=" + run.requestedHyperionEnabled());
        lines.add(prefix + "_actual_hyperion_enabled=" + run.actualHyperionEnabled());
        lines.add(prefix + "_renderer_present=" + run.rendererPresent());
        lines.add(prefix + "_complete=" + run.complete());
        lines.add(prefix + "_raw_frames=" + run.samples().size());
        if (run.statistics() != null) {
            lines.add(prefix + "_average_fps=" + run.statistics().averageFps());
            lines.add(prefix + "_average_frame_ms=" + run.statistics().averageFrameMs());
            lines.add(prefix + "_p95_frame_ms=" + run.statistics().p95FrameMs());
            lines.add(prefix + "_p99_frame_ms=" + run.statistics().p99FrameMs());
            lines.add(prefix + "_one_percent_low_frame_ms=" + run.statistics().onePercentLowFrameMs());
            lines.add(prefix + "_one_percent_low_fps=" + run.statistics().onePercentLowFps());
        }
        if (run.invalidReason() != null) {
            lines.add(prefix + "_invalid_reason=" + singleLine(run.invalidReason()));
        }
    }

    private static void addMetadata(List<String> lines, Map<String, String> metadata) {
        addMetadata(lines, "metadata_", metadata);
    }

    private static void addMetadata(
            List<String> lines,
            String prefix,
            Map<String, String> metadata) {
        for (Map.Entry<String, String> entry : metadata.entrySet()) {
            lines.add(prefix + entry.getKey() + "=" + singleLine(entry.getValue()));
        }
    }

    private static void writeCsv(Path path, List<FrameTimeRecorder.Sample> samples) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write("frame,phase,duration_ns,requested_hyperion_enabled,actual_hyperion_enabled,renderer_present");
            writer.newLine();
            for (FrameTimeRecorder.Sample sample : samples) {
                writer.write(sample.frame() + ","
                        + sample.phase().name().toLowerCase(Locale.ROOT) + ","
                        + sample.durationNanos() + ","
                        + sample.requestedHyperionEnabled() + ","
                        + sample.actualHyperionEnabled() + ","
                        + sample.rendererPresent());
                writer.newLine();
            }
        }
    }

    private static void writeProperties(Path path, Map<String, String> values) throws IOException {
        List<String> lines = new ArrayList<>(values.size());
        for (Map.Entry<String, String> entry : values.entrySet()) {
            lines.add(entry.getKey() + "=" + singleLine(entry.getValue()));
        }
        writeLines(path, lines);
    }

    private static void writeLines(Path path, List<String> lines) throws IOException {
        Files.write(path, lines, StandardCharsets.UTF_8);
    }

    private static String singleLine(String value) {
        return value == null ? "null" : value.replace('\r', ' ').replace('\n', ' ');
    }

    private static String safeId(String id) {
        String safe = id.replaceAll("[^A-Za-z0-9_.-]", "_");
        if (safe.isBlank()) {
            throw new IllegalArgumentException("Report id cannot be blank");
        }
        return safe;
    }
}
