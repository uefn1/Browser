package com.uefn1.browser.engine.platform;

import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.LayoutEngine;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Initial block-flow layout backend. Flexbox, grid, fragmentation and full CSS sizing remain unsupported. */
public final class BasicLayoutEngine implements LayoutEngine {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean ready;
    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("basic-layout", "Browser Block Layout", "0.1",
                EngineDomain.LAYOUT, Collections.singleton(new EngineCapability("layout.block-flow",1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready=true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use LayoutEngine.layout()", 0));
    }
    @Override public CompletionStage<LayoutResult> layout(String treeJson, float viewportWidth,
            float viewportHeight, long generation) {
        if (!ready) return failed(new IllegalStateException("Layout engine not initialized"));
        if (treeJson == null || viewportWidth <= 0 || viewportHeight <= 0)
            return failed(new IllegalArgumentException("Invalid layout input"));
        return CompletableFuture.supplyAsync(() -> {
            try {
                JSONObject root = new JSONObject(treeJson);
                JSONArray boxes = new JSONArray();
                float bottom = layoutNode(root, 0, 0, viewportWidth, boxes, 0);
                return new LayoutResult(generation, new JSONObject().put("boxes",boxes)
                        .put("contentHeight",bottom).put("viewportWidth",viewportWidth).toString());
            } catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
        }, worker);
    }
    private static float layoutNode(JSONObject node, float x, float y, float width,
            JSONArray boxes, int depth) throws Exception {
        if (depth > 128 || boxes.length() > 100000) throw new IllegalStateException("Layout limits exceeded");
        JSONObject style = node.optJSONObject("style");
        if (style != null && "none".equals(style.optString("display"))) return y;
        float marginTop = px(style,"margin-top",0), marginBottom = px(style,"margin-bottom",0);
        float marginLeft = px(style,"margin-left",0), marginRight = px(style,"margin-right",0);
        float paddingTop = px(style,"padding-top",0), paddingBottom = px(style,"padding-bottom",0);
        float paddingLeft = px(style,"padding-left",0), paddingRight = px(style,"padding-right",0);
        float ownWidth = Math.max(0, px(style,"width",width-marginLeft-marginRight));
        ownWidth = Math.min(ownWidth, Math.max(0,width-marginLeft-marginRight));
        float cursor = y + marginTop + paddingTop;
        JSONArray children = node.optJSONArray("children");
        StringBuilder textContent = new StringBuilder();
        if (children != null) {
            for (int i=0;i<children.length();i++) {
                JSONObject child=children.optJSONObject(i);
                if (child == null) continue;
                if (child.has("text")) {
                    String text=child.optString("text").trim();
                    if (!text.isEmpty()) {
                        float font=style==null?16:px(style,"font-size",16);
                        float lineHeight=style==null?font*1.2f:px(style,"line-height",font*1.2f);
                        int charsPerLine=Math.max(1,(int)(ownWidth/Math.max(1,font*0.5f)));
                        int lines=Math.max(1,(int)Math.ceil((double)text.length()/charsPerLine));
                        cursor += lines*lineHeight;
                        if (textContent.length() > 0) textContent.append(" ");
                        textContent.append(text);
                    }
                } else {
                    cursor=layoutNode(child,x+marginLeft+paddingLeft,cursor,
                            Math.max(0,ownWidth-paddingLeft-paddingRight),boxes,depth+1);
                }
            }
        }
        float explicitHeight=px(style,"height",-1);
        float contentHeight=Math.max(0,cursor-(y+marginTop+paddingTop));
        float height=explicitHeight>=0?explicitHeight:contentHeight+paddingTop+paddingBottom;
        float top=y+marginTop;
        boxes.put(new JSONObject().put("tag",node.optString("tag"))
                .put("x",x+marginLeft).put("y",top).put("width",ownWidth).put("height",height)
                .put("text",textContent.toString())
                .put("style",style == null ? new JSONObject() : new JSONObject(style.toString())));
        return top+height+marginBottom;
    }
    private static float px(JSONObject style,String key,float fallback) {
        if (style==null) return fallback;
        String value=style.optString(key,"").trim().toLowerCase(java.util.Locale.ROOT);
        if (value.endsWith("px")) value=value.substring(0,value.length()-2).trim();
        try { return Float.parseFloat(value); } catch (Exception ignored) { return fallback; }
    }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f=new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready=false; worker.shutdownNow(); }
}
