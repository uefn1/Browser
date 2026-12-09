package com.uefn1.browser.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns adapter initialization, compatibility-based selection and shutdown. */
public final class EngineManager implements AutoCloseable {
    private final EngineRegistry registry;
    private final EngineSelector selector;
    private final ExecutorService lifecycleExecutor;
    private volatile boolean closed;
    private volatile Map<String, Long> performanceScores = Collections.emptyMap();

    public EngineManager(EngineRegistry registry) {
        if (registry == null) throw new IllegalArgumentException("registry required");
        this.registry = registry;
        this.selector = new EngineSelector();
        this.lifecycleExecutor = Executors.newCachedThreadPool(r -> {
            Thread thread = new Thread(r, "browser-engine-lifecycle");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Initialize independent adapters concurrently; failures are isolated per adapter. */
    public CompletionStage<List<String>> initializeAll() {
        if (closed) throw new IllegalStateException("EngineManager is closed");
        List<CompletableFuture<String>> tasks = new ArrayList<>();
        for (EngineAdapter adapter : registry.all()) {
            tasks.add(CompletableFuture.supplyAsync(() -> {
                try {
                    adapter.initialize();
                    return adapter.isReady() ? null :
                            adapter.describe().getId() + ": initialize returned but adapter is not ready";
                } catch (Exception error) {
                    return adapter.describe().getId() + ": " + error.getClass().getSimpleName() +
                            ": " + String.valueOf(error.getMessage());
                }
            }, lifecycleExecutor));
        }
        CompletableFuture<Void> all = CompletableFuture.allOf(tasks.toArray(new CompletableFuture<?>[0]));
        return all.thenApply(ignored -> {
            List<String> failures = new ArrayList<>();
            for (CompletableFuture<String> task : tasks) {
                String failure = task.join();
                if (failure != null) failures.add(failure);
            }
            return Collections.unmodifiableList(failures);
        });
    }

    public CompletionStage<EngineResult> execute(EngineDomain domain, EngineRequest request,
            String abi, int androidApi, EngineSelector.Mode mode, String pinnedId,
            boolean allowFallback) {
        if (closed) throw new IllegalStateException("EngineManager is closed");
        EngineSelector.Selection selection = selector.select(registry, domain, request,
                abi, androidApi, mode, pinnedId, allowFallback, performanceScores);
        if (selection.getAdapter() == null) {
            return CompletableFuture.completedFuture(EngineResult.failure(
                    EngineResult.Status.UNSUPPORTED, selection.getReason(), 0));
        }
        try {
            return selection.getAdapter().execute(request);
        } catch (RuntimeException error) {
            return CompletableFuture.completedFuture(EngineResult.failure(
                    EngineResult.Status.ERROR, error.toString(), 0));
        }
    }

    /** Replace the AUTO profile only with successfully measured positive latency samples. */
    public void setPerformanceScores(Map<String, Long> scores) {
        if (scores == null) { performanceScores = Collections.emptyMap(); return; }
        performanceScores = Collections.unmodifiableMap(new java.util.HashMap<>(scores));
    }

    /** Returns a ready typed adapter for a domain; never returns an uninitialized provider. */
    public <T extends EngineAdapter> T getReadyEngine(Class<T> type, EngineDomain domain) {
        if (closed) throw new IllegalStateException("EngineManager is closed");
        for (EngineAdapter adapter : registry.all()) {
            if (adapter.isReady() && adapter.describe().getDomain() == domain && type.isInstance(adapter))
                return type.cast(adapter);
        }
        throw new IllegalStateException("No ready engine for domain " + domain + " and type " + type.getSimpleName());
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (EngineAdapter adapter : registry.all()) {
            try { adapter.close(); } catch (RuntimeException ignored) { /* isolate shutdown failures */ }
        }
        lifecycleExecutor.shutdownNow();
    }
}
