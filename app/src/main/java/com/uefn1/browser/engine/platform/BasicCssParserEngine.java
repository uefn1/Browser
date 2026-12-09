package com.uefn1.browser.engine.platform;

import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.CssParserEngine;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded CSS rule parser for the initial supported subset; unsupported at-rules are skipped. */
public final class BasicCssParserEngine implements CssParserEngine {
    private static final Pattern RULE = Pattern.compile("([^{}]+)\\{([^{}]*)\\}");
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean ready;
    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("basic-css", "Browser CSS Rule Parser", "0.1",
                EngineDomain.CSS_PARSER, Collections.singleton(new EngineCapability("css.parser.rules",1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use CssParserEngine.parse()", 0));
    }
    @Override public CompletionStage<CssParseResult> parse(String css, long version) {
        if (!ready) return failed(new IllegalStateException("CSS parser not initialized"));
        if (css == null || css.length() > 2 * 1024 * 1024) return failed(new IllegalArgumentException("CSS input limit exceeded"));
        return CompletableFuture.supplyAsync(() -> {
            try {
            String source = css.replaceAll("(?s)/\\*.*?\\*/", "");
            JSONArray rules = new JSONArray(); Matcher matcher = RULE.matcher(source); int count = 0;
            while (matcher.find()) {
                String selectorText = matcher.group(1).trim();
                if (selectorText.startsWith("@")) continue;
                JSONObject declarations = new JSONObject();
                for (String declaration : matcher.group(2).split(";")) {
                    int colon = declaration.indexOf(':');
                    if (colon <= 0) continue;
                    String name = declaration.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT);
                    String value = declaration.substring(colon + 1).trim();
                    if (name.matches("[a-z-]{1,64}") && value.length() <= 512)
                        declarations.put(name, value);
                }
                if (declarations.length() == 0) continue;
                for (String selector : selectorText.split(",")) {
                    selector = selector.trim();
                    if (selector.matches("[a-zA-Z][a-zA-Z0-9_-]*|[.#][a-zA-Z_][a-zA-Z0-9_-]*|[a-zA-Z][a-zA-Z0-9_-]*[.#][a-zA-Z_][a-zA-Z0-9_-]*")) {
                        rules.put(new JSONObject().put("selector", selector).put("declarations", declarations));
                        if (++count > 10000) throw new IllegalStateException("CSS rule limit exceeded");
                    }
                }
            }
            return new CssParseResult(version, new JSONObject().put("rules", rules).toString());
            } catch (org.json.JSONException error) {
                throw new java.util.concurrent.CompletionException(error);
            }
        }, worker);
    }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready = false; worker.shutdownNow(); }
}
