package com.uefn1.browser.engine.platform;

import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.StyleResolverEngine;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small deterministic cascade for tag, class and ID selectors; no script or live DOM access. */
public final class BasicStyleResolverEngine implements StyleResolverEngine {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean ready;
    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("basic-style", "Browser Style Resolver", "0.1",
                EngineDomain.STYLE_RESOLVER, Collections.singleton(new EngineCapability("css.cascade.basic",1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use StyleResolverEngine.resolve()", 0));
    }
    @Override public CompletionStage<StyleResult> resolve(String domJson, String cssJson, long generation) {
        if (!ready) return failed(new IllegalStateException("Style resolver not initialized"));
        if (domJson == null || cssJson == null) return failed(new IllegalArgumentException("DOM and CSS snapshots required"));
        return CompletableFuture.supplyAsync(() -> {
            try {
                JSONObject dom = new JSONObject(domJson), css = new JSONObject(cssJson);
                JSONArray rules = css.optJSONArray("rules");
                JSONObject resolved = resolveNode(dom, rules, new HashMap<>(), 0);
                return new StyleResult(generation, resolved.toString());
            } catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
        }, worker);
    }
    private static JSONObject resolveNode(JSONObject node, JSONArray rules, Map<String,String> inherited, int depth) throws Exception {
        if (depth > 128) throw new IllegalStateException("Style tree depth exceeded");
        String tag = node.optString("tag", "");
        JSONObject attrs = node.optJSONObject("attrs");
        Map<String,String> values = new HashMap<>();
        for (String key : new String[]{"color","font-size","font-family","font-weight","line-height","visibility"}) {
            if (inherited.containsKey(key)) values.put(key, inherited.get(key));
        }
        if (rules != null) {
            for (int i=0; i<rules.length(); i++) {
                JSONObject rule = rules.getJSONObject(i);
                if (matches(tag, attrs, rule.optString("selector"))) {
                    JSONObject declarations = rule.optJSONObject("declarations");
                    if (declarations != null) {
                        java.util.Iterator<String> keys = declarations.keys();
                        while (keys.hasNext()) {
                            String key = keys.next();
                            values.put(key, declarations.optString(key));
                        }
                    }
                }
            }
        }
        JSONObject inline = attrs == null ? null : parseInline(attrs.optString("style", ""));
        if (inline != null) {
            java.util.Iterator<String> keys = inline.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                values.put(key, inline.optString(key));
            }
        }
        JSONObject style = new JSONObject();
        for (Map.Entry<String,String> entry : values.entrySet()) style.put(entry.getKey(), entry.getValue());
        JSONObject result = new JSONObject().put("tag", tag).put("style", style);
        JSONArray children = node.optJSONArray("children"), output = new JSONArray();
        if (children != null) {
            for (int i=0; i<children.length(); i++) {
                JSONObject child = children.optJSONObject(i);
                if (child == null) continue;
                if (child.has("text")) output.put(new JSONObject().put("text", child.optString("text")));
                else output.put(resolveNode(child, rules, values, depth+1));
            }
        }
        result.put("children", output);
        return result;
    }
    private static JSONObject parseInline(String style) throws org.json.JSONException {
        JSONObject result = new JSONObject();
        for (String part : style.split(";")) {
            int colon = part.indexOf(':');
            if (colon > 0) {
                String key = part.substring(0,colon).trim().toLowerCase(java.util.Locale.ROOT);
                String value = part.substring(colon+1).trim();
                if (key.matches("[a-z-]{1,64}") && value.length() <= 512) result.put(key,value);
            }
        }
        return result;
    }
    private static boolean matches(String tag, JSONObject attrs, String selector) {
        if (selector.startsWith("#")) return attrs != null && selector.substring(1).equals(attrs.optString("id"));
        if (selector.startsWith(".")) return hasClass(attrs, selector.substring(1));
        int dot=selector.indexOf('.'), hash=selector.indexOf('#');
        int split=dot<0?hash:hash<0?dot:Math.min(dot,hash);
        if (split<0) return selector.equalsIgnoreCase(tag);
        String requiredTag=selector.substring(0,split);
        if (!requiredTag.equalsIgnoreCase(tag)) return false;
        String suffix=selector.substring(split);
        return suffix.startsWith(".") ? hasClass(attrs,suffix.substring(1)) :
                attrs != null && suffix.substring(1).equals(attrs.optString("id"));
    }
    private static boolean hasClass(JSONObject attrs, String name) {
        if (attrs == null) return false;
        for (String value : attrs.optString("class","").split("\\s+")) if (name.equals(value)) return true;
        return false;
    }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f=new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready=false; worker.shutdownNow(); }
}
