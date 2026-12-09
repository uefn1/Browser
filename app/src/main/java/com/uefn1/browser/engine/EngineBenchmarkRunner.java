package com.uefn1.browser.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Side-effect-free JS arithmetic benchmark. Never replays page/application scripts. */
public final class EngineBenchmarkRunner {
    private static final String SUITE = "browser-js-arithmetic-v1";
    private static final String SOURCE =
            "(()=>{let sum=0; for(let i=0;i<12000;i++){sum+=(i*17)%97;} return sum;})()";
    private static final int WARMUPS = 2;
    private static final int SAMPLES = 5;

    public CompletionStage<Map<String, Long>> benchmark(EngineRegistry registry) {
        Map<String, Long> medians = new HashMap<>();
        List<EngineAdapter> engines = new ArrayList<>();
        for (EngineAdapter adapter : registry.all()) {
            if (adapter.describe().getDomain() == EngineDomain.JAVASCRIPT && adapter.isReady())
                engines.add(adapter);
        }
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (EngineAdapter adapter : engines) {
            chain = chain.thenCompose(ignored -> measure(adapter).thenAccept(value -> {
                if (value > 0) medians.put(adapter.describe().getId(), value);
            }));
        }
        return chain.thenApply(ignored -> Collections.unmodifiableMap(new HashMap<>(medians)));
    }

    private CompletionStage<Long> measure(EngineAdapter adapter) {
        CompletableFuture<Long> result = new CompletableFuture<>();
        run(adapter, WARMUPS + SAMPLES, 0, new ArrayList<>(), result);
        return result;
    }
    private void run(EngineAdapter adapter, int total, int index, List<Long> samples,
            CompletableFuture<Long> result) {
        if (index >= total) {
            if (samples.isEmpty()) { result.complete(0L); return; }
            Collections.sort(samples);
            result.complete(samples.get(samples.size() / 2));
            return;
        }
        long start = System.nanoTime();
        EngineRequest request = new EngineRequest(SOURCE, 3000, Collections.emptySet());
        adapter.execute(request).whenComplete((value, error) -> {
            if (error != null || value == null || value.getStatus() != EngineResult.Status.SUCCESS) {
                result.complete(0L); return;
            }
            long elapsed = Math.max(1L, System.nanoTime() - start);
            if (index >= WARMUPS) samples.add(elapsed);
            run(adapter, total, index + 1, samples, result);
        });
    }
    public static String suiteId() { return SUITE; }
}
