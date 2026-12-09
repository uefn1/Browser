package com.uefn1.browser.engine;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;

/**
 * JNI boundary shared by native JavaScript runtimes. Runtime handles never leave
 * this adapter and JavaScript values cross the boundary as serialized strings.
 */
public abstract class NativeJavaScriptEngineAdapter implements EngineAdapter {
    private final EngineDescriptor descriptor;
    private final String libraryName;
    private final ExecutorService executor;
    private volatile boolean ready;
    private volatile long runtimeHandle;

    protected NativeJavaScriptEngineAdapter(EngineDescriptor descriptor, String libraryName) {
        this.descriptor = descriptor;
        this.libraryName = libraryName;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "js-" + descriptor.getId());
            t.setDaemon(true);
            return t;
        });
    }

    @Override public final EngineDescriptor describe() { return descriptor; }

    @Override public synchronized void initialize() {
        if (ready) return;
        try {
            System.loadLibrary(libraryName);
            runtimeHandle = executor.submit(this::createRuntime).get();
            if (runtimeHandle == 0) throw new IllegalStateException("Native runtime creation returned null");
            ready = true;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Native runtime initialization interrupted", error);
        } catch (ExecutionException error) {
            Throwable cause = error.getCause() == null ? error : error.getCause();
            throw new IllegalStateException("Native runtime initialization failed: " + cause, cause);
        } catch (UnsatisfiedLinkError | SecurityException error) {
            ready = false;
            throw new IllegalStateException("Native library unavailable: " + libraryName, error);
        }
    }

    @Override public final boolean isReady() { return ready && runtimeHandle != 0; }

    @Override public final CompletionStage<EngineResult> execute(EngineRequest request) {
        if (!isReady()) return CompletableFuture.completedFuture(
                EngineResult.failure(EngineResult.Status.UNSUPPORTED, "Native runtime is not available", 0));
        if (request == null) throw new IllegalArgumentException("request required");
        final long handle = runtimeHandle;
        try {
            return CompletableFuture.supplyAsync(() -> {
            long started = System.nanoTime();
            try {
                String result = evaluate(handle, request.getSource(), request.getTimeoutMillis());
                if (result != null && result.startsWith("TIMEOUT:"))
                    throw new NativeExecutionException(result, true);
                if (result != null && result.startsWith("ERROR:"))
                    throw new NativeExecutionException(result, false);
                return EngineResult.success(result, System.nanoTime() - started);
            } catch (NativeExecutionException error) {
                EngineResult.Status status = error.isTimeout()
                        ? EngineResult.Status.TIMEOUT : EngineResult.Status.ERROR;
                return EngineResult.failure(status, error.getMessage(), System.nanoTime() - started);
            }
            }, executor);
        } catch (java.util.concurrent.RejectedExecutionException error) {
            return CompletableFuture.completedFuture(EngineResult.failure(
                    EngineResult.Status.CANCELLED, "Native runtime is shutting down", 0));
        }
    }

    protected abstract long createRuntime();
    protected abstract String evaluate(long runtime, String source, long timeoutMillis)
            throws NativeExecutionException;
    protected abstract void destroyRuntime(long runtime);

    @Override public final synchronized void close() {
        long handle = runtimeHandle;
        runtimeHandle = 0;
        ready = false;
        if (handle != 0) {
            try {
                executor.submit(() -> destroyRuntime(handle)).get(10, TimeUnit.SECONDS);
            } catch (Exception ignored) { /* process teardown must not block indefinitely */ }
        }
        executor.shutdownNow();
    }

    public static final class NativeExecutionException extends Exception {
        private final boolean timeout;
        public NativeExecutionException(String message, boolean timeout) {
            super(message);
            this.timeout = timeout;
        }
        public boolean isTimeout() { return timeout; }
    }
}
