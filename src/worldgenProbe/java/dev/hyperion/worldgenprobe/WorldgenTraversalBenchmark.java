package dev.hyperion.worldgenprobe;

import com.google.common.collect.ImmutableList;
import dev.hyperion.worldgen.WorldgenMaterialRuleCalculator;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseChunk;

import java.util.ArrayList;
import java.util.List;

/** Test-only, same-JVM comparison of material-rule traversal strategies. */
final class WorldgenTraversalBenchmark {
    private static final int RULE_COUNT = 8;
    private static final int WARMUP_ITERATIONS = 20_000;
    private static final int ROUNDS = 7;
    private static final int MEASURED_ITERATIONS = 20_000;

    private WorldgenTraversalBenchmark() {
    }

    static List<String> run() {
        int[] calls = new int[1];
        List<NoiseChunk.BlockStateFiller> rules = new ArrayList<>();
        for (int i = 0; i < RULE_COUNT; i++) {
            rules.add(context -> {
                calls[0]++;
                return null;
            });
        }

        ImmutableList<NoiseChunk.BlockStateFiller> immutableRules = ImmutableList.copyOf(rules);
        List<NoiseChunk.BlockStateFiller> iteratorRules = new ArrayList<>(rules);
        NoiseChunk.BlockStateFiller[] arrayRules = rules.toArray(new NoiseChunk.BlockStateFiller[0]);
        Calculation indexed = () -> WorldgenMaterialRuleCalculator.calculateImmutableList(immutableRules, null);
        Calculation iterator = () -> calculateIterator(iteratorRules);
        Calculation array = () -> calculateArray(arrayRules);

        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            indexed.calculate();
            iterator.calculate();
            array.calculate();
        }

        long indexedNanos = 0;
        long iteratorNanos = 0;
        long arrayNanos = 0;
        for (int round = 0; round < ROUNDS; round++) {
            switch (round % 3) {
                case 0 -> {
                    indexedNanos += measure(indexed);
                    iteratorNanos += measure(iterator);
                    arrayNanos += measure(array);
                }
                case 1 -> {
                    arrayNanos += measure(array);
                    indexedNanos += measure(indexed);
                    iteratorNanos += measure(iterator);
                }
                default -> {
                    iteratorNanos += measure(iterator);
                    arrayNanos += measure(array);
                    indexedNanos += measure(indexed);
                }
            }
        }

        int expectedCalls = (3 * WARMUP_ITERATIONS + 3 * ROUNDS * MEASURED_ITERATIONS) * RULE_COUNT;
        if (calls[0] != expectedCalls) {
            throw new AssertionError("Traversal benchmark changed rule invocation count: "
                    + calls[0] + " != " + expectedCalls);
        }
        return List.of(
                "traversal_indexed_nanos=" + indexedNanos,
                "traversal_iterator_nanos=" + iteratorNanos,
                "traversal_array_nanos=" + arrayNanos,
                "traversal_indexed_over_iterator=" + ((double) indexedNanos / iteratorNanos),
                "traversal_array_over_indexed=" + ((double) arrayNanos / indexedNanos),
                "traversal_array_over_iterator=" + ((double) arrayNanos / iteratorNanos));
    }

    private static long measure(Calculation calculation) {
        long start = System.nanoTime();
        for (int i = 0; i < MEASURED_ITERATIONS; i++) {
            if (calculation.calculate() != null) {
                throw new AssertionError("Traversal benchmark rule returned an unexpected state");
            }
        }
        return System.nanoTime() - start;
    }

    private static BlockState calculateArray(NoiseChunk.BlockStateFiller[] rules) {
        final int size = rules.length;
        for (int i = 0; i < size; i++) {
            BlockState state = rules[i].calculate(null);
            if (state != null) {
                return state;
            }
        }
        return null;
    }

    private static BlockState calculateIterator(List<NoiseChunk.BlockStateFiller> rules) {
        for (NoiseChunk.BlockStateFiller rule : rules) {
            BlockState state = rule.calculate(null);
            if (state != null) {
                return state;
            }
        }
        return null;
    }

    @FunctionalInterface
    private interface Calculation {
        BlockState calculate();
    }
}
