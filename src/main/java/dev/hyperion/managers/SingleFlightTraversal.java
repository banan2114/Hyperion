package dev.hyperion.managers;

/**
 * Runs one traversal at a time and keeps at most one pending state.
 *
 * <p>States are compared by the caller. A state which is already active or
 * pending is coalesced instead of being queued again. The most recently
 * submitted state always replaces an older pending state.</p>
 */
final class SingleFlightTraversal<T> {
    @FunctionalInterface
    interface StateEquality<T> {
        boolean matches(T first, T second);
    }

    @FunctionalInterface
    interface Task<T> {
        void run(T state) throws Throwable;
    }

    record Counters(long completed, long coalesced, long skipped,
                    boolean workerBusy, boolean pending) {
    }

    private final Object monitor = new Object();
    private final StateEquality<T> equality;
    private final Task<T> task;
    private final Thread thread;

    private T pending;
    private T active;
    private T lastCompleted;
    private boolean running = true;
    private boolean workerBusy;
    private long completedCount;
    private long coalescedCount;
    private long skippedCount;
    private volatile Throwable failure;

    SingleFlightTraversal(String name, StateEquality<T> equality, Task<T> task) {
        this.equality = equality;
        this.task = task;
        this.thread = new Thread(this::run, name);
    }

    void start(int priority) {
        thread.setPriority(priority);
        thread.start();
    }

    /** Submits or coalesces a state. Called by the render thread. */
    void submit(T state) {
        if (state == null) {
            return;
        }
        synchronized (monitor) {
            if (!running) {
                return;
            }

            if (workerBusy) {
                if (equality.matches(active, state)) {
                    // The newest request is already being processed. Any older
                    // pending state is superseded and must not cause a repeat.
                    pending = null;
                    skippedCount++;
                    return;
                }
                if (pending != null) {
                    if (equality.matches(pending, state)) {
                        skippedCount++;
                        return;
                    }
                    pending = state;
                    coalescedCount++;
                    return;
                }
                pending = state;
                coalescedCount++;
                return;
            }

            if (pending != null) {
                if (lastCompleted != null && equality.matches(lastCompleted, state)) {
                    // The worker has not started the pending state yet. The
                    // latest request refers to an already completed state.
                    pending = null;
                    skippedCount++;
                    return;
                }
                if (equality.matches(pending, state)) {
                    skippedCount++;
                    return;
                }
                pending = state;
                coalescedCount++;
                return;
            }

            if (lastCompleted != null && equality.matches(lastCompleted, state)) {
                skippedCount++;
                return;
            }
            pending = state;
            monitor.notify();
        }
    }

    private void run() {
        boolean interrupted = false;
        try {
            while (true) {
                T state;
                synchronized (monitor) {
                    while (running && pending == null) {
                        try {
                            monitor.wait();
                        } catch (InterruptedException e) {
                            interrupted = true;
                        }
                    }
                    if (!running) {
                        break;
                    }
                    state = pending;
                    pending = null;
                    active = state;
                    workerBusy = true;
                }

                boolean succeeded = false;
                try {
                    task.run(state);
                    succeeded = true;
                } catch (Throwable throwable) {
                    // A failed traversal must not kill the worker or prevent a
                    // later request for the same state from being retried.
                    failure = throwable;
                } finally {
                    synchronized (monitor) {
                        active = null;
                        workerBusy = false;
                        lastCompleted = succeeded ? state : null;
                        completedCount++;
                        if (!running) {
                            monitor.notifyAll();
                            break;
                        }
                    }
                }
            }
        } finally {
            synchronized (monitor) {
                running = false;
                pending = null;
                active = null;
                workerBusy = false;
                monitor.notifyAll();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Stops scheduling, wakes the worker, and waits for an active traversal. */
    void close() {
        synchronized (monitor) {
            running = false;
            pending = null;
            monitor.notifyAll();
        }
        if (Thread.currentThread() == thread) {
            return;
        }
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    Counters counters() {
        synchronized (monitor) {
            return new Counters(completedCount, coalescedCount, skippedCount,
                    workerBusy, pending != null);
        }
    }

    Throwable failure() {
        return failure;
    }
}
