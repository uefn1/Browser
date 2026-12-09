package com.uefn1.browser.engine.platform;

import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.HtmlParserEngine;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Streaming HTML5-style parser adapter backed by jsoup; exports data, never live DOM nodes. */
public final class JsoupHtmlParserEngine implements HtmlParserEngine {
    private static final int MAX_DOCUMENT_BYTES = 8 * 1024 * 1024;
    private static final int MAX_NODES = 100000;
    private final ConcurrentHashMap<Long, ByteArrayOutputStream> inputs = new ConcurrentHashMap<>();
    private final ExecutorService parser = Executors.newSingleThreadExecutor();
    private volatile boolean ready;

    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("jsoup-html", "jsoup HTML Parser", "1.18.3",
                EngineDomain.HTML_PARSER, Collections.singleton(new EngineCapability("html.parser.html5", 1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use HtmlParserEngine.feed/finish()", 0));
    }
    @Override public CompletionStage<Void> feed(long navigationId, ByteBuffer bytes) {
        if (!ready) return failed(new IllegalStateException("HTML parser not initialized"));
        if (bytes == null) return failed(new IllegalArgumentException("HTML bytes required"));
        ByteBuffer copy = bytes.asReadOnlyBuffer();
        byte[] chunk = new byte[copy.remaining()]; copy.get(chunk);
        return CompletableFuture.runAsync(() -> {
            ByteArrayOutputStream stream = inputs.computeIfAbsent(navigationId, id -> new ByteArrayOutputStream());
            synchronized (stream) {
                if ((long)stream.size() + chunk.length > MAX_DOCUMENT_BYTES) {
                    inputs.remove(navigationId, stream);
                    throw new IllegalStateException("HTML document size limit exceeded");
                }
                stream.write(chunk, 0, chunk.length);
            }
        }, parser);
    }
    @Override public CompletionStage<HtmlParseResult> finish(long navigationId) {
        if (!ready) return failed(new IllegalStateException("HTML parser not initialized"));
        return CompletableFuture.supplyAsync(() -> {
            ByteArrayOutputStream stream = inputs.remove(navigationId);
            if (stream == null) throw new IllegalStateException("No HTML input for navigation " + navigationId);
            byte[] bytes;
            synchronized (stream) { bytes = stream.toByteArray(); }
            try {
                Document document = Jsoup.parse(new ByteArrayInputStream(bytes), null, "");
                Counter counter = new Counter();
                JSONObject root = serializeElement(document, 0, counter);
                return new HtmlParseResult(navigationId, root.toString(), counter.value);
            } catch (Exception error) {
                throw new java.util.concurrent.CompletionException(error);
            }
        }, parser);
    }
    private static JSONObject serializeElement(Element element, int depth, Counter counter) throws JSONException {
        if (depth > 128 || ++counter.value > MAX_NODES) throw new IllegalStateException("DOM snapshot limits exceeded");
        JSONObject result = new JSONObject();
        result.put("tag", element.tagName());
        JSONObject attrs = new JSONObject();
        for (Attribute attribute : element.attributes())
            attrs.put(attribute.getKey(), attribute.getValue());
        result.put("attrs", attrs);
        JSONArray children = new JSONArray();
        for (Node child : element.childNodes()) {
            if (child instanceof Element) children.put(serializeElement((Element) child, depth + 1, counter));
            else if (child instanceof TextNode) {
                String text = ((TextNode) child).getWholeText();
                if (!text.isEmpty()) {
                    if (++counter.value > MAX_NODES) throw new IllegalStateException("DOM snapshot limits exceeded");
                    children.put(new JSONObject().put("text", text));
                }
            }
        }
        result.put("children", children);
        return result;
    }
    private static final class Counter { int value; }
    private static <T> CompletionStage<T> failed(Throwable error) {
        CompletableFuture<T> result = new CompletableFuture<>(); result.completeExceptionally(error); return result;
    }
    @Override public void cancel(long navigationId) { inputs.remove(navigationId); }
    @Override public void close() { ready = false; inputs.clear(); parser.shutdownNow(); }
}
