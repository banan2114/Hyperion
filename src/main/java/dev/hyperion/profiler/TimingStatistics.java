package dev.hyperion.profiler;

import java.util.Arrays;

/** Percentiles for a small, allocation-free-on-hot-path timing ring snapshot. */
public record TimingStatistics(
        long samples,
        double averageMs,
        double minimumMs,
        double maximumMs,
        double medianMs,
        double p95Ms,
        double p99Ms) {

    public static TimingStatistics empty() {
        return new TimingStatistics(0, 0, 0, 0, 0, 0, 0);
    }

    public static TimingStatistics from(long[] values) {
        if (values.length == 0) {
            return empty();
        }
        long[] sorted = Arrays.copyOf(values, values.length);
        Arrays.sort(sorted);
        long total = 0;
        for (long value : sorted) {
            total += value;
        }
        return new TimingStatistics(
                sorted.length,
                total / (double) sorted.length / 1_000_000.0,
                sorted[0] / 1_000_000.0,
                sorted[sorted.length - 1] / 1_000_000.0,
                percentile(sorted, 0.50) / 1_000_000.0,
                percentile(sorted, 0.95) / 1_000_000.0,
                percentile(sorted, 0.99) / 1_000_000.0);
    }

    private static long percentile(long[] sorted, double fraction) {
        int index = Math.max(0, (int) Math.ceil(sorted.length * fraction) - 1);
        return sorted[index];
    }
}
