package dev.hyperion.profiler;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Records whole-frame intervals on Minecraft's render thread.
 *
 * <p>The first frame-end callback after {@link #start(boolean, int, int)} only
 * establishes a clock. Subsequent callbacks are stored as warmup or measured
 * samples. A mode mismatch invalidates the recording immediately; it is never
 * silently converted into a usable benchmark result.</p>
 */
public final class FrameTimeRecorder {
    public enum Phase {
        WARMUP,
        MEASURED
    }

    public record Sample(
            int frame,
            Phase phase,
            long durationNanos,
            boolean requestedHyperionEnabled,
            boolean actualHyperionEnabled,
            boolean rendererPresent) {
    }

    public record Statistics(
            int samples,
            long totalNanos,
            double averageFps,
            double averageFrameMs,
            double minimumFrameMs,
            double maximumFrameMs,
            double medianFrameMs,
            double p95FrameMs,
            double p99FrameMs,
            double onePercentLowFrameMs,
            double onePercentLowFps) {

        /** Retains the original constructor for source compatibility. */
        public Statistics(
                int samples,
                long totalNanos,
                double averageFps,
                double averageFrameMs,
                double minimumFrameMs,
                double maximumFrameMs,
                double medianFrameMs,
                double p95FrameMs,
                double p99FrameMs) {
            this(samples, totalNanos, averageFps, averageFrameMs, minimumFrameMs,
                    maximumFrameMs, medianFrameMs, p95FrameMs, p99FrameMs, 0, 0);
        }

        public static Statistics from(List<Sample> samples) {
            if (samples.isEmpty()) {
                throw new IllegalArgumentException("At least one frame sample is required");
            }
            long total = 0;
            long minimum = Long.MAX_VALUE;
            long maximum = 0;
            List<Long> sorted = new ArrayList<>(samples.size());
            for (Sample sample : samples) {
                if (sample.durationNanos() <= 0) {
                    throw new IllegalArgumentException("Frame durations must be positive");
                }
                total += sample.durationNanos();
                minimum = Math.min(minimum, sample.durationNanos());
                maximum = Math.max(maximum, sample.durationNanos());
                sorted.add(sample.durationNanos());
            }
            sorted.sort(Comparator.naturalOrder());
            int lowSampleCount = Math.max(1, (int) Math.ceil(samples.size() * 0.01));
            long lowTotal = 0;
            for (int i = sorted.size() - lowSampleCount; i < sorted.size(); i++) {
                lowTotal += sorted.get(i);
            }
            double onePercentLowFrameMs = lowTotal / (double) lowSampleCount / 1_000_000.0;
            return new Statistics(
                    samples.size(),
                    total,
                    samples.size() * 1_000_000_000.0 / total,
                    total / (double) samples.size() / 1_000_000.0,
                    minimum / 1_000_000.0,
                    maximum / 1_000_000.0,
                    percentile(sorted, 0.50) / 1_000_000.0,
                    percentile(sorted, 0.95) / 1_000_000.0,
                    percentile(sorted, 0.99) / 1_000_000.0,
                    onePercentLowFrameMs,
                    onePercentLowFrameMs == 0 ? 0 : 1000.0 / onePercentLowFrameMs);
        }

        private static long percentile(List<Long> sorted, double fraction) {
            int index = Math.max(0, (int) Math.ceil(sorted.size() * fraction) - 1);
            return sorted.get(index);
        }
    }

    private final List<Sample> samples = new ArrayList<>();
    private boolean recording;
    private boolean complete;
    private boolean requestedHyperionEnabled;
    private boolean clockValid;
    private long lastFrameEndNanos;
    private int warmupFrames;
    private int sampleFrames;
    private int warmupRecorded;
    private int measuredRecorded;
    private String invalidReason;

    /**
     * Starts a recording. Warmup and measured samples are both retained in the
     * raw CSV, while statistics are calculated from measured samples only.
     */
    public void start(boolean requestedHyperionEnabled, int warmupFrames, int sampleFrames) {
        if (recording) {
            throw new IllegalStateException("A recording is already active");
        }
        if (warmupFrames < 0) {
            throw new IllegalArgumentException("Warmup frames cannot be negative");
        }
        if (sampleFrames <= 0) {
            throw new IllegalArgumentException("At least one measured frame is required");
        }
        this.requestedHyperionEnabled = requestedHyperionEnabled;
        this.warmupFrames = warmupFrames;
        this.sampleFrames = sampleFrames;
        this.samples.clear();
        this.warmupRecorded = 0;
        this.measuredRecorded = 0;
        this.invalidReason = null;
        this.complete = false;
        this.recording = true;
        resetClock();
    }

    /** Called on the render thread after each complete Minecraft frame. */
    public void onFrameEnd(long nowNanos, boolean actualHyperionEnabled, boolean rendererPresent) {
        if (!recording || complete) {
            return;
        }
        if (actualHyperionEnabled != requestedHyperionEnabled
                || rendererPresent != requestedHyperionEnabled) {
            invalidate("Hyperion state changed during the recording: requested="
                    + requestedHyperionEnabled + ", actual=" + actualHyperionEnabled
                    + ", rendererPresent=" + rendererPresent);
            return;
        }
        if (!clockValid) {
            lastFrameEndNanos = nowNanos;
            clockValid = true;
            return;
        }
        long duration = nowNanos - lastFrameEndNanos;
        lastFrameEndNanos = nowNanos;
        if (duration <= 0) {
            invalidate("The frame clock moved backwards");
            return;
        }

        Phase phase = warmupRecorded < warmupFrames ? Phase.WARMUP : Phase.MEASURED;
        samples.add(new Sample(
                samples.size() + 1,
                phase,
                duration,
                requestedHyperionEnabled,
                actualHyperionEnabled,
                rendererPresent));
        if (phase == Phase.WARMUP) {
            warmupRecorded++;
        } else {
            measuredRecorded++;
            if (measuredRecorded >= sampleFrames) {
                complete = true;
                recording = false;
                clockValid = false;
            }
        }
    }

    /** Discards the next clock sample without discarding recorded frames. */
    public void resetClock() {
        clockValid = false;
    }

    public void stop() {
        recording = false;
        clockValid = false;
    }

    /** Marks a cancelled, incomplete, or otherwise unusable recording. */
    public void invalidate(String reason) {
        if (invalidReason == null) {
            invalidReason = reason == null || reason.isBlank() ? "Recording invalidated" : reason;
        }
        stop();
    }

    public boolean isRecording() {
        return recording;
    }

    public boolean isComplete() {
        return complete;
    }

    public boolean isRequestedHyperionEnabled() {
        return requestedHyperionEnabled;
    }

    public int size() {
        return samples.size();
    }

    public int warmupSampleCount() {
        return warmupRecorded;
    }

    public int measuredSampleCount() {
        return measuredRecorded;
    }

    public int requestedWarmupFrames() {
        return warmupFrames;
    }

    public int requestedSampleFrames() {
        return sampleFrames;
    }

    /** Returns warmup and measured raw frames in recording order. */
    public List<Sample> samples() {
        return List.copyOf(samples);
    }

    public List<Sample> measuredSamples() {
        List<Sample> result = new ArrayList<>(measuredRecorded);
        for (Sample sample : samples) {
            if (sample.phase() == Phase.MEASURED) {
                result.add(sample);
            }
        }
        return List.copyOf(result);
    }

    public Statistics statistics() {
        return Statistics.from(measuredSamples());
    }

    public String invalidReason() {
        return invalidReason;
    }

    public boolean isValid() {
        return complete && invalidReason == null && measuredRecorded == sampleFrames;
    }
}
