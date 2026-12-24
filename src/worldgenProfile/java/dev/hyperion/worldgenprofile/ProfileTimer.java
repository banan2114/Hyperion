package dev.hyperion.worldgenprofile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** Optional, test-only inclusive timings for the generation hot path. */
public final class ProfileTimer {
    public enum Phase {
        INTERPOLATED_STATE,
        MATERIAL_RULE_CALCULATE,
        WORLDGEN_WRITE
    }

    private static final Stats[] STATS = new Stats[Phase.values().length];
    private static final ThreadLocal<EnumMap<Phase, ArrayDeque<Long>>> STARTS =
            ThreadLocal.withInitial(() -> new EnumMap<>(Phase.class));

    private ProfileTimer() {
    }

    public static void reset() {
        synchronized (STATS) {
            Arrays.fill(STATS, null);
        }
        STARTS.remove();
    }

    private static Stats statsFor(Phase phase) {
        Stats stats = STATS[phase.ordinal()];
        if (stats == null) {
            synchronized (STATS) {
                stats = STATS[phase.ordinal()];
                if (stats == null) {
                    stats = new Stats();
                    STATS[phase.ordinal()] = stats;
                }
            }
        }
        return stats;
    }

    public static void start(Phase phase) {
        STARTS.get().computeIfAbsent(phase, ignored -> new ArrayDeque<>()).push(System.nanoTime());
    }

    public static void end(Phase phase) {
        ArrayDeque<Long> starts = STARTS.get().get(phase);
        if (starts == null || starts.isEmpty()) {
            throw new AssertionError("Unbalanced profile timing for " + phase);
        }
        long elapsed = System.nanoTime() - starts.pop();
        if (elapsed < 0) {
            throw new AssertionError("Negative profile timing for " + phase);
        }
        statsFor(phase).record(elapsed);
    }

    public static void writeReport(Path path) throws IOException {
        StringBuilder report = new StringBuilder();
        report.append("status=RECORDED\n");
        report.append("profile_scope=INCLUSIVE_METHOD_TIMINGS\n");
        report.append("nested_phases_overlap=true\n");
        for (Phase phase : Phase.values()) {
            Stats stats = STATS[phase.ordinal()];
            long calls = stats == null ? 0 : stats.calls.sum();
            long total = stats == null ? 0 : stats.totalNanos.sum();
            long maximum = stats == null ? 0 : stats.maxNanos.get();
            double average = calls == 0 ? 0.0 : (double) total / calls;
            report.append("phase.").append(phase.name()).append(".calls=").append(calls).append('\n');
            report.append("phase.").append(phase.name()).append(".total_nanos=").append(total).append('\n');
            report.append("phase.").append(phase.name()).append(".max_nanos=").append(maximum).append('\n');
            report.append("phase.").append(phase.name()).append(".avg_nanos=")
                    .append(String.format(Locale.ROOT, "%.3f", average)).append('\n');
        }
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        Files.writeString(path, report.toString(), StandardCharsets.UTF_8);
    }

    private static final class Stats {
        private final LongAdder calls = new LongAdder();
        private final LongAdder totalNanos = new LongAdder();
        private final AtomicLong maxNanos = new AtomicLong();

        private void record(long nanos) {
            calls.increment();
            totalNanos.add(nanos);
            maxNanos.accumulateAndGet(nanos, Math::max);
        }
    }
}
