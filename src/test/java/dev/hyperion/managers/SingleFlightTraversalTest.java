package dev.hyperion.managers;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SingleFlightTraversalTest {
    @Test
    void busyWorkerKeepsOnlyLatestPendingState() throws Exception {
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        List<String> executed = new ArrayList<>();
        SingleFlightTraversal<String> traversal = new SingleFlightTraversal<>(
                "test-cull",
                String::equals,
                state -> {
                    synchronized (executed) {
                        executed.add(state);
                    }
                    if (state.equals("a")) {
                        firstStarted.countDown();
                        assertTrue(releaseFirst.await(5, TimeUnit.SECONDS));
                    }
                });
        traversal.start(Thread.NORM_PRIORITY);
        try {
            traversal.submit("a");
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            traversal.submit("b");
            traversal.submit("c");
            traversal.submit("c");
            assertTrue(traversal.counters().pending());
            releaseFirst.countDown();
            awaitCompletion(traversal, 2);
            assertEquals(List.of("a", "c"), executed);
            assertEquals(2, traversal.counters().completed());
            assertEquals(2, traversal.counters().coalesced());
            assertEquals(1, traversal.counters().skipped());
            assertFalse(traversal.counters().pending());
        } finally {
            releaseFirst.countDown();
            traversal.close();
        }
    }

    @Test
    void duplicateActiveAndCompletedStatesAreSkipped() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<String> executed = new ArrayList<>();
        SingleFlightTraversal<String> traversal = new SingleFlightTraversal<>(
                "test-cull-duplicate",
                String::equals,
                state -> {
                    synchronized (executed) {
                        executed.add(state);
                    }
                    if (executed.size() == 1) {
                        started.countDown();
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    }
                });
        traversal.start(Thread.NORM_PRIORITY);
        try {
            traversal.submit("a");
            assertTrue(started.await(5, TimeUnit.SECONDS));
            traversal.submit("a");
            assertFalse(traversal.counters().pending());
            release.countDown();
            awaitCompletion(traversal, 1);
            traversal.submit("a");
            assertEquals(2, traversal.counters().skipped());
            assertEquals(List.of("a"), executed);
        } finally {
            release.countDown();
            traversal.close();
        }
    }

    @Test
    void closeDropsPendingStateAndWaitsForActiveTraversal() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        List<String> executed = new ArrayList<>();
        SingleFlightTraversal<String> traversal = new SingleFlightTraversal<>(
                "test-cull-shutdown",
                String::equals,
                state -> {
                    worker.set(Thread.currentThread());
                    synchronized (executed) {
                        executed.add(state);
                    }
                    started.countDown();
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                });
        traversal.start(Thread.MAX_PRIORITY);
        traversal.submit("a");
        assertTrue(started.await(5, TimeUnit.SECONDS));
        traversal.submit("b");

        Thread closer = new Thread(traversal::close, "test-cull-closer");
        closer.start();
        // close() clears pending under the same monitor used by the worker.
        // Wait for that transition before releasing the active traversal.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (traversal.counters().pending() && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertFalse(traversal.counters().pending());
        release.countDown();
        closer.join(5000);
        assertFalse(closer.isAlive());
        assertFalse(worker.get().isAlive());
        assertEquals(List.of("a"), executed);
        assertEquals(1, traversal.counters().completed());
        assertTrue(traversal.counters().pending() == false);
    }

    @Test
    void supportsNormalAndMaximumThreadPriority() throws Exception {
        for (int priority : new int[]{Thread.NORM_PRIORITY, Thread.MAX_PRIORITY}) {
            AtomicReference<Integer> observed = new AtomicReference<>();
            SingleFlightTraversal<String> traversal = new SingleFlightTraversal<>(
                    "test-cull-priority-" + priority,
                    String::equals,
                    state -> observed.set(Thread.currentThread().getPriority()));
            traversal.start(priority);
            traversal.submit("a");
            awaitCompletion(traversal, 1);
            assertEquals(priority, observed.get());
            traversal.close();
        }
    }

    private static void awaitCompletion(SingleFlightTraversal<String> traversal, long completed)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (traversal.counters().completed() < completed && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(completed, traversal.counters().completed());
    }
}
