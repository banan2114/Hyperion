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
