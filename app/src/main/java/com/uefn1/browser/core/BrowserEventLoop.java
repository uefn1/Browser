package com.uefn1.browser.core;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Browser task/microtask coordinator.
 * A task is serialized; its microtask checkpoint runs before the next task.
 * Rendering checkpoints are explicitly requested by the compositor.
 */
public final class BrowserEventLoop implements AutoCloseable {
    private final java.util.concurrent.ExecutorService tasks =
            Executors.newSingleThreadExecutor(r -> daemon(r, "browser-task-queue"));
    private final ScheduledExecutorService timers =
            Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "browser-timers"));
    private final ConcurrentLinkedQueue<Runnable> microtasks = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean draining = new AtomicBoolean();

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    public CompletableFuture<Void> postTask(Runnable task) {
        Objects.requireNonNull(task, "task");
        CompletableFuture<Void> result = new CompletableFuture<>();
        if (closed.get()) {
            result.completeExceptionally(new IllegalStateException("Event loop closed"));
            return result;
        }
        tasks.execute(() -> {
            try {
                task.run();
                performMicrotaskCheckpoint();
                result.complete(null);
            } catch (Throwable error) {
                result.completeExceptionally(error);
            }
        });
        return result;
    }

    public void queueMicrotask(Runnable microtask) {
        Objects.requireNonNull(microtask, "microtask");
        if (closed.get()) throw new IllegalStateException("Event loop closed");
        microtasks.add(microtask);
    }

    /** Runs after a task and before a rendering opportunity. */
    public void performMicrotaskCheckpoint() {
        if (!draining.compareAndSet(false, true)) return;
        try {
            int executed = 0;
            Runnable next;
            while ((next = microtasks.poll()) != null) {
                next.run();
                if (++executed >= 100_000)
                    throw new IllegalStateException("Microtask checkpoint limit exceeded");
            }
        } finally {
            draining.set(false);
        }
    }

    public ScheduledFuture<?> setTimeout(Runnable callback, long delayMillis) {
        if (closed.get()) throw new IllegalStateException("Event loop closed");
        return timers.schedule(() -> postTask(callback), Math.max(0, delayMillis), TimeUnit.MILLISECONDS);
    }

    public ScheduledFuture<?> setInterval(Runnable callback, long intervalMillis) {
        if (closed.get()) throw new IllegalStateException("Event loop closed");
        long period = Math.max(1, intervalMillis);
        return timers.scheduleAtFixedRate(() -> postTask(callback), period, period, TimeUnit.MILLISECONDS);
    }

    /** Compositor calls this at a frame boundary after style/layout updates. */
    public CompletableFuture<Void> renderingOpportunity(Runnable updateRendering) {
        return postTask(() -> {
            performMicrotaskCheckpoint();
            if (updateRendering != null) updateRendering.run();
            performMicrotaskCheckpoint();
        });
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        timers.shutdownNow();
        tasks.shutdownNow();
        microtasks.clear();
    }
}
