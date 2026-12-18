package dev.hyperion.util;

import java.util.Locale;
import java.util.Random;

/** Deterministic allocator benchmark; no Minecraft or OpenGL context required. */
public final class SegmentedManagerBenchmark {
    private SegmentedManagerBenchmark() {
    }

    public static void main(String[] args) {
        int iterations = args.length > 0 ? Integer.parseInt(args[0]) : 500_000;
        long seed = args.length > 1 ? Long.parseLong(args[1]) : 0x4859504552L;
        if (iterations <= 0) {
            throw new IllegalArgumentException("iterations must be positive");
        }

        run(iterations / 10 + 1, seed + 1); // JIT warmup, not reported.
        Result result = run(iterations, seed);
        double seconds = result.elapsedNanos / 1_000_000_000.0;
        System.out.printf(Locale.ROOT,
                "segments,iterations=%d,seed=%d,elapsedMs=%.3f,opsPerSecond=%.0f,peakAddressSpace=%d,finalAddressSpace=%d,checksum=%d%n",
                iterations, seed, result.elapsedNanos / 1_000_000.0,
                iterations / seconds, result.peakAddressSpace, result.finalAddressSpace, result.checksum);
    }

    private static Result run(int iterations, long seed) {
        SegmentedManager manager = new SegmentedManager();
        long[] addresses = new long[256];
        int[] sizes = new int[256];
        int count = 0;
        int checksum = 0;
        long peakAddressSpace = 0;
        Random random = new Random(seed);
        long start = System.nanoTime();
        for (int step = 0; step < iterations; step++) {
            int operation = random.nextInt(100);
            if (count == 0 || (count < addresses.length && operation < 45)) {
                int size = random.nextInt(4096) + 1;
                long address = manager.alloc(size);
                if (address != SegmentedManager.SIZE_LIMIT) {
                    addresses[count] = address;
                    sizes[count] = size;
                    count++;
                    checksum += size;
                }
            } else if (operation < 75) {
                int index = random.nextInt(count);
                checksum += manager.free(addresses[index]);
                addresses[index] = addresses[count - 1];
                sizes[index] = sizes[count - 1];
                count--;
            } else {
                int index = random.nextInt(count);
                int extra = random.nextInt(64) + 1;
                if (manager.expand(addresses[index], extra)) {
                    sizes[index] += extra;
                    checksum += extra;
                }
            }
            peakAddressSpace = Math.max(peakAddressSpace, manager.getSize());
        }
        for (int i = 0; i < count; i++) {
            checksum += manager.free(addresses[i]);
        }
        long elapsed = System.nanoTime() - start;
        if (manager.getSize() != 0) {
            throw new AssertionError("benchmark did not reclaim the address space");
        }
        return new Result(elapsed, peakAddressSpace, manager.getSize(), checksum);
    }

    private record Result(long elapsedNanos, long peakAddressSpace, long finalAddressSpace, int checksum) {
    }
}
