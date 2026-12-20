package dev.hyperion.worldgenprobe;

import com.google.common.collect.ImmutableList;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;

import java.util.ArrayList;
import java.util.List;

/** Test-only, same-JVM comparison of indexed and iterator material-rule traversal. */
final class WorldgenTraversalBenchmark {
    private static final int RULE_COUNT = 8;
    private static final int WARMUP_ITERATIONS = 20_000;
    private static final int ROUNDS = 7;
    private static final int MEASURED_ITERATIONS = 20_000;

    private WorldgenTraversalBenchmark() {
    }

    static void run() {
        int[] calls = new int[1];
        List<NoiseChunk.BlockStateFiller> rules = new ArrayList<>();
        for (int i = 0; i < RULE_COUNT; i++) {
            rules.add(context -> {
                calls[0]++;
                return null;
            });
        }

        MaterialRuleList indexed = new MaterialRuleList(ImmutableList.copyOf(rules));
        MaterialRuleList iterator = new MaterialRuleList(new ArrayList<>(rules));
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            indexed.calculate(null);
            iterator.calculate(null);
        }

        long indexedNanos = 0;
        long iteratorNanos = 0;
        for (int round = 0; round < ROUNDS; round++) {
            if ((round & 1) == 0) {
                indexedNanos += measure(indexed);
                iteratorNanos += measure(iterator);
            } else {
                iteratorNanos += measure(iterator);
                indexedNanos += measure(indexed);
            }
        }

        int expectedCalls = (2 * WARMUP_ITERATIONS + 2 * ROUNDS * MEASURED_ITERATIONS) * RULE_COUNT;
        if (calls[0] != expectedCalls) {
            throw new AssertionError("Traversal benchmark changed rule invocation count: "
                    + calls[0] + " != " + expectedCalls);
        }
        System.out.println("::notice::WORLDGEN_TRAVERSAL_INDEXED_NANOS=" + indexedNanos);
        System.out.println("::notice::WORLDGEN_TRAVERSAL_ITERATOR_NANOS=" + iteratorNanos);
        System.out.println("::notice::WORLDGEN_TRAVERSAL_INDEXED_OVER_ITERATOR="
                + ((double) indexedNanos / iteratorNanos));
    }

    private static long measure(MaterialRuleList rules) {
        long start = System.nanoTime();
        for (int i = 0; i < MEASURED_ITERATIONS; i++) {
            if (rules.calculate(null) != null) {
                throw new AssertionError("Traversal benchmark rule returned an unexpected state");
            }
        }
        return System.nanoTime() - start;
    }
}
