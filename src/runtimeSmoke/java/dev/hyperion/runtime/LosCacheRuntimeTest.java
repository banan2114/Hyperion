package dev.hyperion.runtime;

import dev.hyperion.boost.LosCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test-only LOS measurements and failure injection. Reflection keeps the
 * production API unchanged while exercising the real render-thread methods.
 */
final class LosCacheRuntimeTest {
    private static final int SNAPSHOT_SAMPLES = 128;
    private static final int BATCH_REQUESTS = 64;
    private static final long GENERATION_MISMATCH = -1L;
    private static final Method CREATE_SNAPSHOT = method("createSnapshot",
            ClientLevel.class, Vec3.class, Vec3.class);
    private static final Method CHECK = method("check", Map.class, Set.class, long.class,
            ClientLevel.class, long.class, Vec3.class, Vec3.class, int.class);

    private LosCacheRuntimeTest() {
    }

    static List<String> run() {
        Ray ray = awaitRay();
        SnapshotStats snapshots = RuntimeSmokeThreading.onClient(() -> measureSnapshots(ray));

        int firstFrame = RuntimeSmokeThreading.frameCount();
        BatchResult batch = RuntimeSmokeThreading.onClient(() -> measureBatch(ray));
        awaitPending(batch.pending());
        RuntimeSmokeThreading.waitFrames(1);
        double batchFrameMs = maxFrameDurationSince(firstFrame) / 1_000_000.0;

        RetryResult retry = RuntimeSmokeThreading.onClient(LosCacheRuntimeTest::verifyExceptionRetry);
        awaitPending(retry.pending());

        return List.of(
                "los_ray_distance_blocks=" + format(ray.distance()),
                "los_snapshot_samples=" + snapshots.samples(),
                "los_snapshot_avg_ms=" + format(snapshots.averageMs()),
                "los_snapshot_p95_ms=" + format(snapshots.p95Ms()),
                "los_snapshot_max_ms=" + format(snapshots.maxMs()),
                "los_snapshot_total_ms=" + format(snapshots.totalMs()),
                "los_batch_distinct_requests=" + batch.stats().requests(),
                "los_batch_total_ms=" + format(batch.stats().totalMs()),
                "los_batch_avg_request_ms=" + format(batch.stats().averageMs()),
                "los_batch_max_request_ms=" + format(batch.stats().maxMs()),
                "los_batch_frame_ms=" + format(batchFrameMs),
                "los_snapshot_exception_retry=PASS"
        );
    }

    private static Ray awaitRay() {
        for (int attempt = 0; attempt < 120; attempt++) {
            Ray ray = RuntimeSmokeThreading.onClient(LosCacheRuntimeTest::findRay);
            if (ray != null) {
                return ray;
            }
            RuntimeSmokeThreading.waitFrames(1);
        }
        throw new AssertionError("Could not find a fully loaded LOS benchmark ray");
    }

    /** Runs on the render thread; null means that a chunk is still loading. */
    private static Ray findRay() throws Throwable {
        ClientLevel level = requireLevel();
        BlockPos playerPos = Minecraft.getInstance().player.blockPosition();
        int chunkX = playerPos.getX() >> 4;
        int chunkZ = playerPos.getZ() >> 4;
        double centerX = chunkX * 16.0 + 8.0;
        double centerZ = chunkZ * 16.0 + 8.0;
        double y = Minecraft.getInstance().player.getY() + 1.0;
        Vec3 from = new Vec3(centerX - 45.0, y, centerZ - 45.0);
        Vec3 to = new Vec3(centerX + 45.0, y, centerZ + 45.0);
        Ray ray = new Ray(from, to, from.distanceTo(to));
        return createSnapshot(level, from, to) == null ? null : ray;
    }

    private static SnapshotStats measureSnapshots(Ray ray) throws Throwable {
        ClientLevel level = requireLevel();
        for (int i = 0; i < 16; i++) {
            requireSnapshot(level, ray);
        }
        List<Long> durations = new ArrayList<>(SNAPSHOT_SAMPLES);
        for (int i = 0; i < SNAPSHOT_SAMPLES; i++) {
            long start = System.nanoTime();
            requireSnapshot(level, ray);
            durations.add(System.nanoTime() - start);
        }
        return snapshotStats(durations);
    }

    private static BatchResult measureBatch(Ray ray) throws Throwable {
        ClientLevel level = requireLevel();
        Map<Object, Object> cache = new ConcurrentHashMap<>();
        Set<Object> pending = ConcurrentHashMap.newKeySet();
        List<Long> requestDurations = new ArrayList<>(BATCH_REQUESTS);
        long batchStart = System.nanoTime();
        for (int i = 0; i < BATCH_REQUESTS; i++) {
            long requestStart = System.nanoTime();
            invokeCheck(level, cache, pending, 0x4c4f530000L + i, ray.from(), ray.to());
            requestDurations.add(System.nanoTime() - requestStart);
        }
        long total = System.nanoTime() - batchStart;
        return new BatchResult(batchStats(requestDurations, total), pending);
    }

    /** Verifies both exception containment and a successful pending retry. */
    private static RetryResult verifyExceptionRetry() throws Throwable {
        ClientLevel level = requireLevel();
        Map<Object, Object> cache = new ConcurrentHashMap<>();
        CountingPendingSet pending = new CountingPendingSet();
        long key = 0x4c4f53ffffL;

        invokeCheck(level, cache, pending, key, new ThrowingVec3(), new Vec3(1.0, 0.0, 0.0));
        if (pending.successfulAdds() != 1 || !pending.isEmpty()) {
            throw new AssertionError("Failed LOS snapshot left its pending key behind");
        }

        // A short ray avoids any world access in the retry and therefore
        // isolates whether the same pending key can be submitted again.
        invokeCheck(level, cache, pending, key, new Vec3(0.0, 0.0, 0.0), new Vec3(0.5, 0.0, 0.0));
        if (pending.successfulAdds() != 2) {
            throw new AssertionError("LOS pending key could not be retried after snapshot failure");
        }
        return new RetryResult(pending);
    }

    private static void requireSnapshot(ClientLevel level, Ray ray) throws Throwable {
        if (createSnapshot(level, ray.from(), ray.to()) == null) {
            throw new AssertionError("LOS benchmark ray crossed an unloaded chunk");
        }
    }

    private static Object createSnapshot(ClientLevel level, Vec3 from, Vec3 to) throws Throwable {
        try {
            return CREATE_SNAPSHOT.invoke(null, level, from, to);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static void invokeCheck(ClientLevel level, Map<Object, Object> cache, Set<Object> pending,
                                    long key, Vec3 from, Vec3 to) throws Throwable {
        try {
            CHECK.invoke(null, cache, pending, key, level, GENERATION_MISMATCH, from, to, 0);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static SnapshotStats snapshotStats(List<Long> durations) {
        long total = 0;
        long maximum = 0;
        for (long duration : durations) {
            total += duration;
            maximum = Math.max(maximum, duration);
        }
        List<Long> sorted = new ArrayList<>(durations);
        sorted.sort(null);
        long p95 = sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1);
        return new SnapshotStats(durations.size(), total / 1_000_000.0 / durations.size(),
                p95 / 1_000_000.0, maximum / 1_000_000.0, total / 1_000_000.0);
    }

    private static BatchStats batchStats(List<Long> durations, long total) {
        long maximum = 0;
        for (long duration : durations) {
            maximum = Math.max(maximum, duration);
        }
        return new BatchStats(durations.size(), total / 1_000_000.0,
                total / 1_000_000.0 / durations.size(), maximum / 1_000_000.0);
    }

    private static void awaitPending(Set<?> pending) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!pending.isEmpty() && System.nanoTime() < deadline) {
            RuntimeSmokeThreading.waitFrames(1);
        }
        if (!pending.isEmpty()) {
            pending.clear();
            throw new AssertionError("LOS worker did not release pending requests");
        }
    }

    private static double maxFrameDurationSince(int firstFrame) {
        List<Long> durations = RuntimeSmokeThreading.frameDurations();
        int end = Math.min(RuntimeSmokeThreading.frameCount(), durations.size());
        long maximum = 0;
        for (int i = Math.max(0, firstFrame); i < end; i++) {
            maximum = Math.max(maximum, durations.get(i));
        }
        return maximum;
    }

    private static ClientLevel requireLevel() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            throw new AssertionError("LOS benchmark requires a loaded client world");
        }
        return minecraft.level;
    }

    private static Method method(String name, Class<?>... parameters) {
        try {
            Method method = LosCache.class.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private record Ray(Vec3 from, Vec3 to, double distance) {
    }

    private record SnapshotStats(int samples, double averageMs, double p95Ms,
                                 double maxMs, double totalMs) {
    }

    private record BatchStats(int requests, double totalMs, double averageMs, double maxMs) {
    }

    private record BatchResult(BatchStats stats, Set<Object> pending) {
    }

    private record RetryResult(Set<Object> pending) {
    }

    private static final class CountingPendingSet extends AbstractSet<Object> {
        private final Set<Object> delegate = ConcurrentHashMap.newKeySet();
        private final AtomicInteger successfulAdds = new AtomicInteger();

        @Override
        public boolean add(Object key) {
            boolean added = delegate.add(key);
            if (added) {
                successfulAdds.incrementAndGet();
            }
            return added;
        }

        @Override
        public boolean remove(Object key) {
            return delegate.remove(key);
        }

        @Override
        public void clear() {
            delegate.clear();
        }

        @Override
        public Iterator<Object> iterator() {
            return delegate.iterator();
        }

        @Override
        public int size() {
            return delegate.size();
        }

        int successfulAdds() {
            return successfulAdds.get();
        }
    }

    private static final class ThrowingVec3 extends Vec3 {
        private ThrowingVec3() {
            super(0.0, 0.0, 0.0);
        }

        @Override
        public double distanceTo(Vec3 vec) {
            throw new IllegalStateException("intentional LOS snapshot failure");
        }
    }
}
