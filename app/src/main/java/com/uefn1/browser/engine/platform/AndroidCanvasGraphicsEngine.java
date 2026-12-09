package com.uefn1.browser.engine.platform;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Surface;
import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.GraphicsEngine;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * CPU Canvas compositor for the first display-list protocol.
 * Commands: {"clear":"#RRGGBB"}, {"rect":{"x":0,"y":0,"width":10,"height":10,"color":"#RRGGBB"}},
 * {"text":{"value":"hello","x":0,"y":12,"size":14,"color":"#RRGGBB"}}.
 */
public final class AndroidCanvasGraphicsEngine implements GraphicsEngine {
    private final ExecutorService renderQueue = Executors.newSingleThreadExecutor();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private volatile boolean ready;
    private volatile boolean surfaceLost;

    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("android-canvas", "Android Canvas Compositor", "platform-api-26+",
                EngineDomain.GRAPHICS, Collections.singleton(new EngineCapability("graphics.canvas.2d", 1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; surfaceLost = false; }
    @Override public boolean isReady() { return ready && !surfaceLost; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use GraphicsEngine.renderFrame()", 0));
    }
    @Override public CompletionStage<Void> renderFrame(String displayListJson, Surface surface, long frameId) {
        if (!isReady()) return failed(new IllegalStateException("Graphics engine unavailable"));
        if (surface == null || !surface.isValid()) return failed(new IllegalStateException("SURFACE_LOST"));
        return CompletableFuture.runAsync(() -> {
            Canvas canvas = null;
            try {
                JSONArray commands = new JSONArray(displayListJson);
                canvas = surface.lockCanvas(null);
                if (canvas == null) throw new IllegalStateException("SURFACE_LOST");
                for (int i = 0; i < commands.length(); i++) {
                    JSONObject command = commands.getJSONObject(i);
                    if (command.has("clear")) {
                        canvas.drawColor(Color.parseColor(command.getString("clear")));
                    } else if (command.has("rect")) {
                        JSONObject r = command.getJSONObject("rect");
                        paint.setColor(Color.parseColor(r.optString("color", "#000000")));
                        paint.setStyle(Paint.Style.FILL);
                        canvas.drawRect(new RectF((float)r.optDouble("x"), (float)r.optDouble("y"),
                                (float)(r.optDouble("x")+r.optDouble("width")),
                                (float)(r.optDouble("y")+r.optDouble("height"))), paint);
                    } else if (command.has("text")) {
                        JSONObject t = command.getJSONObject("text");
                        paint.setColor(Color.parseColor(t.optString("color", "#000000")));
                        paint.setTextSize((float)t.optDouble("size", 14));
                        canvas.drawText(t.optString("value"), (float)t.optDouble("x"),
                                (float)t.optDouble("y"), paint);
                    }
                }
            } catch (Exception e) {
                throw new java.util.concurrent.CompletionException(e);
            } finally {
                if (canvas != null) {
                    try { surface.unlockCanvasAndPost(canvas); }
                    catch (RuntimeException ignored) { surfaceLost = true; }
                }
            }
        }, renderQueue);
    }
    @Override public void onSurfaceLost() { surfaceLost = true; }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready = false; surfaceLost = true; renderQueue.shutdownNow(); }
}
