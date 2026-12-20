package dev.hyperion.profiler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfilerReportTest {
    @TempDir
    Path directory;

    @Test
    void writesRawFramesAndComparablePair() throws Exception {
        Map<String, String> metadata = metadata("NVIDIA RTX 3060");
        FrameTimeRecorder enabledRecorder = recorder(true);
        FrameTimeRecorder disabledRecorder = recorder(false);
        ProfilerReport.Run enabled = ProfilerReport.writeRun(
                directory, "pair-enabled", metadata, enabledRecorder, true, true);
        ProfilerReport.Run disabled = ProfilerReport.writeRun(
                directory, "pair-disabled", metadata, disabledRecorder, false, false);

        ProfilerReport.Comparison comparison = ProfilerReport.writeComparison(
                directory, "pair-comparison", enabled, disabled);

        assertTrue(comparison.comparable());
        String csv = Files.readString(enabled.csvPath());
        assertTrue(csv.contains("frame,phase,duration_ns"));
        assertTrue(csv.contains("warmup"));
        assertTrue(csv.contains("measured"));
        assertEquals(6, csv.lines().count());
        String report = Files.readString(comparison.path());
        assertTrue(report.contains("status=COMPARABLE"));
        assertTrue(report.contains("gpu_renderer=NVIDIA RTX 3060"));
        assertTrue(report.contains("world_name=Test world"));
        assertTrue(report.contains("render_distance=12"));
        assertTrue(report.contains("settings_json="));
        assertTrue(report.contains("enabled_to_disabled_fps_ratio=1.0"));
        assertTrue(report.contains("enabled_one_percent_low_frame_ms="));
        assertTrue(report.contains("enabled_one_percent_low_fps="));
        assertTrue(report.contains("disabled_one_percent_low_frame_ms="));
        assertTrue(report.contains("disabled_one_percent_low_fps="));
    }

    @Test
    void invalidStateMismatchProducesNoComparisonRatios() throws Exception {
        Map<String, String> metadata = metadata("NVIDIA RTX 3060");
        FrameTimeRecorder enabledRecorder = recorder(true);
        FrameTimeRecorder disabledRecorder = new FrameTimeRecorder();
        disabledRecorder.start(false, 0, 1);
        disabledRecorder.onFrameEnd(0, true, true);
        ProfilerReport.Run enabled = ProfilerReport.writeRun(
                directory, "pair-enabled", metadata, enabledRecorder, true, true);
        ProfilerReport.Run disabled = ProfilerReport.writeRun(
                directory, "pair-disabled", metadata, disabledRecorder, true, true);

        ProfilerReport.Comparison comparison = ProfilerReport.writeComparison(
                directory, "pair-comparison", enabled, disabled);

        assertFalse(comparison.comparable());
        String report = Files.readString(comparison.path());
        assertTrue(report.contains("status=INVALID"));
        assertTrue(report.contains("Hyperion-disabled run is invalid"));
        assertFalse(report.contains("enabled_to_disabled_fps_ratio="));
    }

    @Test
    void changedMetadataInvalidatesPair() throws Exception {
        FrameTimeRecorder enabledRecorder = recorder(true);
        FrameTimeRecorder disabledRecorder = recorder(false);
        ProfilerReport.Run enabled = ProfilerReport.writeRun(
                directory, "pair-enabled", metadata("NVIDIA RTX 3060"), enabledRecorder, true, true);
        ProfilerReport.Run disabled = ProfilerReport.writeRun(
                directory, "pair-disabled", metadata("Different GPU"), disabledRecorder, false, false);

        ProfilerReport.Comparison comparison = ProfilerReport.writeComparison(
                directory, "pair-comparison", enabled, disabled);

        assertFalse(comparison.comparable());
        assertTrue(Files.readString(comparison.path()).contains("metadata changed between runs"));
    }

    private static FrameTimeRecorder recorder(boolean requested) {
        FrameTimeRecorder recorder = new FrameTimeRecorder();
        recorder.start(requested, 2, 3);
        recorder.onFrameEnd(0, requested, requested);
        for (int i = 1; i <= 5; i++) {
            recorder.onFrameEnd(i * 10_000_000L, requested, requested);
        }
        return recorder;
    }

    private static Map<String, String> metadata(String gpu) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("gpu_renderer", gpu);
        result.put("world_name", "Test world");
        result.put("render_distance", "12");
        result.put("settings_json", "{\"async_bfs\":true}");
        return result;
    }
}
