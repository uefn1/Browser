package com.uefn1.browser;

import com.uefn1.browser.engine.EngineDomain;
import com.uefn1.browser.engine.EngineManager;
import com.uefn1.browser.engine.EngineRequest;
import com.uefn1.browser.engine.EngineResult;
import com.uefn1.browser.engine.EngineSelector;
import com.uefn1.browser.engine.EngineSelectionPreferences;
import android.os.Build;
import com.uefn1.browser.engine.domain.*;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Browser-core facade that connects transport -> HTML parser -> CSS -> cascade -> layout.
 * It exchanges immutable snapshots and generation IDs, never engine-owned DOM pointers.
 */
public final class BrowserEnginePipeline {
    public static final class PageSnapshot {
        public final long navigationId;
        public final int statusCode;
        public final java.util.Map<String,String> responseHeaders;
        public final String documentJson;
        public final int nodeCount;
        PageSnapshot(long id, int status, java.util.Map<String,String> headers,
                String json, int nodes) {
            navigationId=id; statusCode=status;
            responseHeaders=Collections.unmodifiableMap(new java.util.HashMap<>(headers));
            documentJson=json; nodeCount=nodes;
        }
    }
    public static final class RenderSnapshot {
        public final long generation;
        public final String computedStylesJson;
        public final String layoutJson;
        RenderSnapshot(long generation, String styles, String layout) {
            this.generation=generation; computedStylesJson=styles; layoutJson=layout;
        }
    }

    private final EngineManager manager;
    private final CompletionStage<List<String>> initialization;
    private final EngineSelectionPreferences selectionPreferences;
    public BrowserEnginePipeline(EngineManager manager, CompletionStage<List<String>> initialization,
            EngineSelectionPreferences selectionPreferences) {
        if (manager == null || initialization == null || selectionPreferences == null)
            throw new IllegalArgumentException("Engine services and selection settings required");
        this.manager=manager; this.initialization=initialization; this.selectionPreferences=selectionPreferences;
    }

    /** Execute source through the selected JS runtime. This does not intercept WebView scripts. */
    public CompletionStage<EngineResult> evaluateJavaScript(String source, long timeoutMillis) {
        return initialization.thenCompose(failures -> {
            String[] supportedAbis = Build.SUPPORTED_ABIS;
            String abi = supportedAbis.length == 0 ? "unknown" : supportedAbis[0];
            EngineRequest request = new EngineRequest(source, timeoutMillis, Collections.emptySet());
            return manager.execute(EngineDomain.JAVASCRIPT, request, abi, Build.VERSION.SDK_INT,
                    selectionPreferences.getMode(), selectionPreferences.getPinnedEngineId(),
                    selectionPreferences.isFallbackAllowed());
        });
    }

    public CompletionStage<PageSnapshot> loadDocument(String url, long navigationId) {
        return initialization.thenCompose(failures -> {
            NetworkEngine network=manager.getReadyEngine(NetworkEngine.class, EngineDomain.NETWORK);
            HtmlParserEngine parser=manager.getReadyEngine(HtmlParserEngine.class, EngineDomain.HTML_PARSER);
            NetworkEngine.NetworkRequest request = new NetworkEngine.NetworkRequest(
                    url, "GET", Collections.emptyMap(), navigationId);
            return network.fetch(request).thenCompose(response ->
                    parser.feed(navigationId, java.nio.ByteBuffer.wrap(response.body))
                            .thenCompose(ignored -> parser.finish(navigationId))
                            .thenApply(parsed -> new PageSnapshot(navigationId, response.statusCode,
                                    response.headers, parsed.documentJson, parsed.nodeCount)));
        });
    }

    public CompletionStage<String> parseStylesheet(String css, long stylesheetVersion) {
        return initialization.thenCompose(failures ->
                manager.getReadyEngine(CssParserEngine.class, EngineDomain.CSS_PARSER)
                        .parse(css, stylesheetVersion).thenApply(result -> result.normalizedAstJson));
    }

    public CompletionStage<RenderSnapshot> resolveAndLayout(PageSnapshot page, String stylesheetAstJson,
            float viewportWidth, float viewportHeight, long generation) {
        if (page == null || page.navigationId < 0) {
            CompletableFuture<RenderSnapshot> failed = new CompletableFuture<>();
            failed.completeExceptionally(new IllegalArgumentException("Valid page snapshot required"));
            return failed;
        }
        return initialization.thenCompose(failures -> {
            StyleResolverEngine resolver=manager.getReadyEngine(StyleResolverEngine.class, EngineDomain.STYLE_RESOLVER);
            LayoutEngine layout=manager.getReadyEngine(LayoutEngine.class, EngineDomain.LAYOUT);
            return resolver.resolve(page.documentJson, stylesheetAstJson, generation)
                    .thenCompose(styles -> layout.layout(styles.computedStyleJson, viewportWidth,
                            viewportHeight, generation).thenApply(boxes ->
                            new RenderSnapshot(generation, styles.computedStyleJson, boxes.boxesJson)));
        });
    }

    public void cancelNavigation(long navigationId) {
        try {
            manager.getReadyEngine(HtmlParserEngine.class, EngineDomain.HTML_PARSER).cancel(navigationId);
        } catch (IllegalStateException ignored) { }
    }
}
