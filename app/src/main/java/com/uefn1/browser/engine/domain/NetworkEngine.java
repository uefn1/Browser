package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.util.Map;
import java.util.concurrent.CompletionStage;

public interface NetworkEngine extends EngineAdapter {
    CompletionStage<NetworkResponse> fetch(NetworkRequest request);
    default void beginNavigation(long navigationId) { }
    default void cancel(long navigationId) { }
    default void endNavigation(long navigationId) { }
    final class NetworkRequest {
        public final String url, method;
        public final Map<String, String> headers;
        public final long navigationId;
        public NetworkRequest(String url, String method, Map<String, String> headers, long navigationId) {
            this.url = url; this.method = method;
            this.headers = headers == null ? java.util.Collections.emptyMap()
                    : java.util.Collections.unmodifiableMap(new java.util.HashMap<>(headers));
            this.navigationId = navigationId;
        }
    }
    final class NetworkResponse {
        public final int statusCode;
        public final Map<String, String> headers;
        public final byte[] body;
        public NetworkResponse(int statusCode, Map<String, String> headers, byte[] body) {
            this.statusCode = statusCode; this.headers = headers;
            this.body = body == null ? new byte[0] : body.clone();
        }
    }
}
