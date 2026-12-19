package dev.hyperion.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import net.minecraft.server.MinecraftServer;

/**
 * Small, test-only bridge between the render thread and the smoke-test thread.
 * Client tasks are drained at the start of every real Minecraft frame.
 */
final class RuntimeSmokeThreading {
    private static final long TASK_TIMEOUT_MINUTES = 10;
    private static final long STALL_TIMEOUT_MILLIS = TimeUnit.MINUTES.toMillis(5);

    private static final Queue<FutureTask<?>> CLIENT_TASKS = new ConcurrentLinkedQueue<>();
    private static final Object CLOCK = new Object();
    private static final List<Long> FRAME_DURATIONS = new ArrayList<>();

    private static long frames;
    private static long lastFrameNanos;

    static volatile Thread testThread;

    private RuntimeSmokeThreading() {
    }

    /** Render thread, at the start of every frame. */
    static void runClientTasks() {
        FutureTask<?> task;
        while ((task = CLIENT_TASKS.poll()) != null) {
            task.run();
        }
    }

    /** Render thread, after every real frame has been drawn. */
    static void onFrameEnd() {
        long now = System.nanoTime();
        synchronized (CLOCK) {
            frames++;
            FRAME_DURATIONS.add(lastFrameNanos == 0 ? 0L : now - lastFrameNanos);
            lastFrameNanos = now;
            CLOCK.notifyAll();
        }
    }

    static int frameCount() {
        synchronized (CLOCK) {
            return (int) frames;
        }
    }

    static List<Long> frameDurations() {
        synchronized (CLOCK) {
            return List.copyOf(FRAME_DURATIONS);
        }
    }

    static void waitFrames(int count) {
        if (count < 0) {
            throw new IllegalArgumentException("count cannot be negative");
        }
        synchronized (CLOCK) {
            long target = frames + count;
            awaitClock(() -> frames >= target, "drawing frames");
        }
    }

    private static void awaitClock(BooleanSupplier done, String what) {
        long lastFrames = frames;
        long lastProgress = System.currentTimeMillis();
        while (!done.getAsBoolean()) {
            try {
                CLOCK.wait(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the client", e);
            }
            long now = System.currentTimeMillis();
            if (frames != lastFrames) {
                lastFrames = frames;
                lastProgress = now;
            } else if (now - lastProgress > STALL_TIMEOUT_MILLIS) {
                throw new AssertionError("The client stopped " + what + " for " + STALL_TIMEOUT_MILLIS / 1000 + " seconds");
            }
        }
    }

    interface Task<T> {
        T run() throws Throwable;
    }

    interface ServerTask<T> {
        T run(MinecraftServer server) throws Throwable;
    }

    /** Runs work on the render thread and waits for its result or failure. */
    static <T> T onClient(Task<T> work) {
        FutureTask<T> task = new FutureTask<>(callable(work));
        CLIENT_TASKS.add(task);
        return await(task, "client");
    }

    /** Queues work without waiting for it. */
    static void onClientLater(Runnable runnable) {
        CLIENT_TASKS.add(new FutureTask<>(runnable, null));
    }

    /** Runs work on the integrated server thread and waits for its result or failure. */
    static <T> T onServer(MinecraftServer server, ServerTask<T> work) {
        FutureTask<T> task = new FutureTask<>(callable(() -> work.run(server)));
        server.execute(task);
        return await(task, "server");
    }

    private static <T> java.util.concurrent.Callable<T> callable(Task<T> work) {
        return () -> {
            try {
                return work.run();
            } catch (Throwable throwable) {
                throw RuntimeSmokeThreading.<RuntimeException>sneakyThrow(throwable);
            }
        };
    }

    private static <T> T await(FutureTask<T> task, String side) {
        try {
            return task.get(TASK_TIMEOUT_MINUTES, TimeUnit.MINUTES);
        } catch (ExecutionException e) {
            throw sneakyThrow(e.getCause());
        } catch (TimeoutException e) {
            throw new AssertionError("The " + side + " didn't finish a task within " + TASK_TIMEOUT_MINUTES + " minutes");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for the " + side, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> RuntimeException sneakyThrow(Throwable throwable) throws E {
        throw (E) throwable;
    }
}
