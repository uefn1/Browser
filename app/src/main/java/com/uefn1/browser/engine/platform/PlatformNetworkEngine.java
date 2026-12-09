package com.uefn1.browser.engine.platform;

import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.NetworkEngine;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Android/JVM HTTPS transport adapter. Browser cookie/cache policy remains above this layer. */
public final class PlatformNetworkEngine implements NetworkEngine {
    private static final int MAX_BODY_BYTES = 16 * 1024 * 1024;
    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private volatile boolean ready;
    @Override public EngineDescriptor describe() {
        HashSet<EngineCapability> caps = new HashSet<>();
        caps.add(new EngineCapability("network.http1.1", 1));
        caps.add(new EngineCapability("network.https.tls", 1));
        return new EngineDescriptor("android-network", "Android HTTP Transport", "platform-api-26+",
                EngineDomain.NETWORK, caps, Collections.emptySet(),
                Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(
                EngineResult.Status.UNSUPPORTED, "Use NetworkEngine.fetch()", 0));
    }
    @Override public CompletionStage<NetworkResponse> fetch(NetworkRequest request) {
        if (!ready) return failed(new IllegalStateException("Network engine not initialized"));
        return CompletableFuture.supplyAsync(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(request.url);
                String protocol = url.getProtocol();
                if (!"https".equalsIgnoreCase(protocol) && !"http".equalsIgnoreCase(protocol))
                    throw new IllegalArgumentException("Only HTTP(S) URLs are allowed");
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod(request.method == null ? "GET" : request.method);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(15000);
                connection.setInstanceFollowRedirects(true);
                connection.setUseCaches(false);
                for (Map.Entry<String,String> h : request.headers.entrySet()) {
                    if (!h.getKey().equalsIgnoreCase("Cookie") &&
                        !h.getKey().equalsIgnoreCase("Authorization"))
                        connection.setRequestProperty(h.getKey(), h.getValue());
                }
                int status = connection.getResponseCode();
                InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (in != null) {
                    try (InputStream stream = in) {
                        byte[] buffer = new byte[16384]; int n, total = 0;
                        while ((n = stream.read(buffer)) != -1) {
                            total += n;
                            if (total > MAX_BODY_BYTES) throw new IllegalStateException("Response body limit exceeded");
                            out.write(buffer, 0, n);
                        }
                    }
                }
                java.util.Map<String,String> responseHeaders = new java.util.HashMap<>();\n                for (Map.Entry<String, java.util.List<String>> entry : connection.getHeaderFields().entrySet()) {\n                    if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isEmpty())\n                        responseHeaders.put(entry.getKey(), String.join(", ", entry.getValue()));\n                }\n                return new NetworkResponse(status, responseHeaders, out.toByteArray());
            } catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
            finally { if (connection != null) connection.disconnect(); }
        }, io);
    }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready = false; io.shutdownNow(); }
}
