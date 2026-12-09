package com.uefn1.browser;

import android.os.Build;
import android.view.Surface;
import com.uefn1.browser.engine.EngineDomain;
import com.uefn1.browser.engine.EngineManager;
import com.uefn1.browser.engine.EngineRequest;
import com.uefn1.browser.engine.EngineResult;
import com.uefn1.browser.engine.EngineSelectionPreferences;
import com.uefn1.browser.engine.domain.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Browser-core facade connecting network, HTML/CSS, style, layout and Canvas.
 * Snapshots are immutable JSON values tagged with navigation/tree generations.
 */
public final class BrowserEnginePipeline {
    public static final class PageSnapshot {
        public final long navigationId;
        public final int statusCode;
        public final Map<String,String> responseHeaders;
        public final String documentJson;
        public final String stylesheetAstJson;
        public final int nodeCount;
        PageSnapshot(long id, int status, Map<String,String> headers,
                String json, String cssAst, int nodes) {
            navigationId=id; statusCode=status;
            responseHeaders=Collections.unmodifiableMap(new java.util.HashMap<>(headers));
            documentJson=json; stylesheetAstJson=cssAst; nodeCount=nodes;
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
    private final Set<Long> cancelledNavigations = ConcurrentHashMap.newKeySet();
    private final Set<Long> activeNavigations = ConcurrentHashMap.newKeySet();

    public BrowserEnginePipeline(EngineManager manager, CompletionStage<List<String>> initialization,
            EngineSelectionPreferences selectionPreferences) {
        if (manager == null || initialization == null || selectionPreferences == null)
            throw new IllegalArgumentException("Engine services and selection settings required");
        this.manager=manager; this.initialization=initialization; this.selectionPreferences=selectionPreferences;
    }

    /** Executes isolated synthetic or caller-provided source; does not intercept WebView scripts. */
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

    /** Fetches HTML, parses it, retrieves linked stylesheets concurrently, then parses combined CSS. */
    public CompletionStage<PageSnapshot> loadDocument(String url, long navigationId) {
        cancelledNavigations.remove(navigationId);
        activeNavigations.add(navigationId);
        return initialization.thenCompose(failures -> {
            ensureNavigationActive(navigationId);
            NetworkEngine network=manager.getReadyEngine(NetworkEngine.class, EngineDomain.NETWORK);
            HtmlParserEngine parser=manager.getReadyEngine(HtmlParserEngine.class, EngineDomain.HTML_PARSER);
            CssParserEngine cssParser=manager.getReadyEngine(CssParserEngine.class, EngineDomain.CSS_PARSER);
            network.beginNavigation(navigationId);
            NetworkEngine.NetworkRequest request = new NetworkEngine.NetworkRequest(
                    url, "GET", Collections.emptyMap(), navigationId);
            CompletionStage<PageSnapshot> load = network.fetch(request).thenCompose(response -> {
                ensureNavigationActive(navigationId);
                return parser.feed(navigationId, ByteBuffer.wrap(response.body))
                        .thenCompose(ignored -> parser.finish(navigationId))
                        .thenCompose(parsed -> fetchStylesheets(network, url, navigationId, parsed.documentJson)
                                .thenCompose(css -> cssParser.parse(css, navigationId)
                                        .thenApply(ast -> {
                                            ensureNavigationActive(navigationId);
                                            return new PageSnapshot(navigationId, response.statusCode,
                                                    response.headers, parsed.documentJson,
                                                    ast.normalizedAstJson, parsed.nodeCount);
                                        })));
            });
            return load.whenComplete((page, error) -> network.endNavigation(navigationId));
        }).whenComplete((page, error) -> {
            activeNavigations.remove(navigationId);
            cancelledNavigations.remove(navigationId);
        });
    }

    private CompletionStage<String> fetchStylesheets(NetworkEngine network, String pageUrl,
            long navigationId, String domJson) {
        try {
            List<String> inline = new ArrayList<>();
            List<String> urls = new ArrayList<>();
            collectStyles(new JSONObject(domJson), inline, urls, 0);
            if (urls.size() > 32) urls = new ArrayList<>(urls.subList(0, 32));
            List<CompletableFuture<NetworkEngine.NetworkResponse>> requests = new ArrayList<>();
            for (String href : urls) {
                try {
                    URI resolved = new URI(pageUrl).resolve(href);
                    String scheme = resolved.getScheme();
                    if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) continue;
                    requests.add(network.fetch(new NetworkEngine.NetworkRequest(
                            resolved.toString(), "GET", Collections.emptyMap(), navigationId)).toCompletableFuture());
                } catch (Exception ignored) { }
            }
            CompletableFuture<?>[] all = requests.toArray(new CompletableFuture<?>[0]);
            return CompletableFuture.allOf(all).thenApply(ignored -> {
                ensureNavigationActive(navigationId);
                StringBuilder combined = new StringBuilder();
                for (String css : inline) appendBounded(combined, css);
                for (CompletableFuture<NetworkEngine.NetworkResponse> request : requests) {
                    NetworkEngine.NetworkResponse response = request.join();
                    if (response.statusCode >= 200 && response.statusCode < 300)
                        appendBounded(combined, new String(response.body, java.nio.charset.StandardCharsets.UTF_8));
                }
                return combined.toString();
            });
        } catch (Exception error) {
            CompletableFuture<String> failed = new CompletableFuture<>();
            failed.completeExceptionally(error); return failed;
        }
    }

    private static void collectStyles(JSONObject node, List<String> inline, List<String> urls,
            int depth) throws Exception {
        if (depth > 128) return;
        String tag = node.optString("tag", "");
        JSONObject attrs = node.optJSONObject("attrs");
        if ("link".equalsIgnoreCase(tag) && attrs != null) {
            String rel = attrs.optString("rel", "").toLowerCase(java.util.Locale.ROOT);
            String href = attrs.optString("href", "");
            if (rel.contains("stylesheet") && !href.isEmpty() && urls.size() < 64) urls.add(href);
        }
        if ("style".equalsIgnoreCase(tag)) {
            JSONArray children = node.optJSONArray("children");
            if (children != null) for (int i=0;i<children.length();i++) {
                JSONObject child = children.optJSONObject(i);
                if (child != null && child.has("text")) inline.add(child.optString("text"));
            }
        }
        JSONArray children = node.optJSONArray("children");
        if (children != null) for (int i=0;i<children.length();i++) {
            JSONObject child = children.optJSONObject(i);
            if (child != null && !child.has("text")) collectStyles(child, inline, urls, depth+1);
        }
    }

    private static void appendBounded(StringBuilder target, String css) {
        if (target.length() >= 2 * 1024 * 1024) return;
        int remaining = 2 * 1024 * 1024 - target.length();
        target.append(css, 0, Math.min(css.length(), remaining)).append('\n');
    }

    private void ensureNavigationActive(long id) {
        if (cancelledNavigations.contains(id))
            throw new java.util.concurrent.CancellationException("Navigation " + id + " cancelled");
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
        String css = stylesheetAstJson == null ? page.stylesheetAstJson : stylesheetAstJson;
        return initialization.thenCompose(failures -> {
            StyleResolverEngine resolver=manager.getReadyEngine(StyleResolverEngine.class, EngineDomain.STYLE_RESOLVER);
            LayoutEngine layout=manager.getReadyEngine(LayoutEngine.class, EngineDomain.LAYOUT);
            return resolver.resolve(page.documentJson, css, generation)
                    .thenCompose(styles -> layout.layout(styles.computedStyleJson, viewportWidth,
                            viewportHeight, generation).thenApply(boxes ->
                            new RenderSnapshot(generation, styles.computedStyleJson, boxes.boxesJson)));
        });
    }

    /** Resolves and lays out using CSS collected automatically by loadDocument(). */
    public CompletionStage<RenderSnapshot> resolveAndLayout(PageSnapshot page,
            float viewportWidth, float viewportHeight, long generation) {
        return resolveAndLayout(page, null, viewportWidth, viewportHeight, generation);
    }

    /** Converts the layout snapshot into a bounded Canvas display list and presents one frame. */
    public CompletionStage<Void> renderLayout(RenderSnapshot snapshot, Surface surface, long frameId) {
        if (snapshot == null) return failed(new IllegalArgumentException("Render snapshot required"));
        return initialization.thenCompose(failures -> {
            GraphicsEngine graphics = manager.getReadyEngine(GraphicsEngine.class, EngineDomain.GRAPHICS);
            try {
                JSONObject layout = new JSONObject(snapshot.layoutJson);
                JSONArray boxes = layout.optJSONArray("boxes");
                JSONArray commands = new JSONArray().put(new JSONObject().put("clear", "#FFFFFF"));
                if (boxes != null) for (int i=0;i<boxes.length();i++) {
                    JSONObject box = boxes.getJSONObject(i);
                    JSONObject style = box.optJSONObject("style");
                    String background = style == null ? "" : style.optString("background-color", "");
                    if (!background.isEmpty() && !"transparent".equals(background)) {
                        commands.put(new JSONObject().put("rect", new JSONObject()
                                .put("x", box.optDouble("x")).put("y", box.optDouble("y"))
                                .put("width", box.optDouble("width")).put("height", box.optDouble("height"))
                                .put("color", background)));
                    }
                    String text = box.optString("text", "").trim();
                    if (!text.isEmpty()) {
                        float size = style == null ? 16f : (float) style.optDouble("font-size", 16f);
                        commands.put(new JSONObject().put("text", new JSONObject()
                                .put("value", text).put("x", box.optDouble("x"))
                                .put("y", box.optDouble("y") + size)
                                .put("size", size).put("color", style == null ? "#000000"
                                        : style.optString("color", "#000000"))));
                    }
                }
                return graphics.renderFrame(commands.toString(), surface, frameId);
            } catch (Exception error) { return failed(error); }
        });
    }

    public CompletionStage<ImageDecoderEngine.DecodedImage> decodeImage(ByteBuffer bytes,
            String mimeType, int maxWidth, int maxHeight, long maxDecodedBytes) {
        return initialization.thenCompose(failures -> manager
                .getReadyEngine(ImageDecoderEngine.class, EngineDomain.IMAGE_DECODER)
                .decode(bytes, mimeType, maxWidth, maxHeight, maxDecodedBytes));
    }

    public CompletionStage<FontEngine.GlyphRun> shapeText(String text, String family,
            float size, String localeTag, boolean rtl) {
        return initialization.thenCompose(failures -> manager
                .getReadyEngine(FontEngine.class, EngineDomain.FONT)
                .shape(text, family, size, localeTag, rtl));
    }

    public CompletionStage<MediaEngine.MediaInfo> inspectMedia(ByteBuffer bytes, String mimeType) {
        return initialization.thenCompose(failures -> manager
                .getReadyEngine(MediaEngine.class, EngineDomain.MEDIA).inspect(bytes, mimeType));
    }

    public void cancelNavigation(long navigationId) {
        if (!activeNavigations.contains(navigationId)) return;
        cancelledNavigations.add(navigationId);
        try { manager.getReadyEngine(NetworkEngine.class, EngineDomain.NETWORK).cancel(navigationId); }
        catch (IllegalStateException ignored) { }
        try { manager.getReadyEngine(HtmlParserEngine.class, EngineDomain.HTML_PARSER).cancel(navigationId); }
        catch (IllegalStateException ignored) { }
    }

    private static <T> CompletionStage<T> failed(Throwable error) {
        CompletableFuture<T> result = new CompletableFuture<>();
        result.completeExceptionally(error); return result;
    }
}
