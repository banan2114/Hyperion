package dev.hyperion.worldgenprobe;

import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Test-only, thread-safe timings around the two synchronous generation cores. */
public final class GenerationTimer {
    public enum Phase {
        BIOMES,
        NOISE
    }

    private static final ThreadLocal<ArrayDeque<Call>> CALLS = ThreadLocal.withInitial(ArrayDeque::new);
    private static final Map<ChunkAccess, EnumMap<Phase, Timing>> TIMES = new IdentityHashMap<>();

    private GenerationTimer() {
    }

    public static void reset() {
        synchronized (TIMES) {
            TIMES.clear();
        }
        CALLS.remove();
    }

    public static void start(ChunkAccess chunk, Phase phase) {
        CALLS.get().push(new Call(chunk, phase, System.nanoTime()));
    }

    public static void end(ChunkAccess chunk, Phase phase) {
        ArrayDeque<Call> calls = CALLS.get();
        Call call = calls.peek();
        if (call == null || call.chunk != chunk || call.phase != phase) {
            throw new AssertionError("Unbalanced generation timing for " + phase + " at "
                    + (chunk == null ? "null" : chunk.getPos()));
        }
        calls.pop();
        long nanos = System.nanoTime() - call.startedNanos;
        if (nanos < 0) {
            throw new AssertionError("Negative generation timing");
        }
        synchronized (TIMES) {
            TIMES.computeIfAbsent(chunk, ignored -> new EnumMap<>(Phase.class))
                    .computeIfAbsent(phase, ignored -> new Timing())
                    .record(nanos);
        }
    }

    /** Returns the sole core-method duration for this exact chunk and phase. */
    public static long nanos(ChunkAccess chunk, Phase phase) {
        synchronized (TIMES) {
            EnumMap<Phase, Timing> phases = TIMES.get(chunk);
            Timing timing = phases == null ? null : phases.get(phase);
            if (timing == null || timing.count != 1) {
                throw new AssertionError("Expected one " + phase + " generation timing at " + chunk.getPos()
                        + ", got " + (timing == null ? 0 : timing.count));
            }
            return timing.nanos;
        }
    }

    /** Like {@link #nanos}, but returns 0 when nothing was recorded. Full-pipeline
     *  requests convert ProtoChunk to LevelChunk, changing instance identity. */
    public static long nanosOrZero(ChunkAccess chunk, Phase phase) {
        synchronized (TIMES) {
            EnumMap<Phase, Timing> phases = TIMES.get(chunk);
            Timing timing = phases == null ? null : phases.get(phase);
            return timing == null ? 0L : timing.nanos;
        }
    }

    private record Call(ChunkAccess chunk, Phase phase, long startedNanos) {
    }

    private static final class Timing {
        private int count;
        private long nanos;

        private void record(long value) {
            count++;
            nanos += value;
        }
    }
}
