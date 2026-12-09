package com.uefn1.browser.engine.platform;

import android.graphics.Paint;
import android.graphics.Typeface;
import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.FontEngine;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Android text measurement/shaping bridge. Typeface selection is restricted to installed families. */
public final class AndroidFontEngine implements FontEngine {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean ready;
    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("android-font", "Android Text Shaper", "platform-api-26+",
                EngineDomain.FONT, Collections.singleton(new EngineCapability("font.text.measure",1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use FontEngine.shape()", 0));
    }
    @Override public CompletionStage<GlyphRun> shape(String text, String family, float size,
            String localeTag, boolean rtl) {
        if (!ready) return failed(new IllegalStateException("Font engine not initialized"));
        if (text == null || size <= 0) return failed(new IllegalArgumentException("Invalid text/font size"));
        return CompletableFuture.supplyAsync(() -> {
            Typeface typeface = Typeface.create(family == null ? "sans-serif" : family, Typeface.NORMAL);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); paint.setTypeface(typeface); paint.setTextSize(size);
            int count = text.codePointCount(0, text.length());
            int[] glyphs = new int[count]; float[] advances = new float[count];
            int index = 0;
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset); int chars = Character.charCount(cp);
                glyphs[index] = cp;
                advances[index] = paint.measureText(text, offset, offset + chars);
                index++; offset += chars;
            }
            if (rtl) {
                for (int i=0,j=count-1;i<j;i++,j--) {
                    int g=glyphs[i]; glyphs[i]=glyphs[j]; glyphs[j]=g;
                    float a=advances[i]; advances[i]=advances[j]; advances[j]=a;
                }
            }
            return new GlyphRun(glyphs, advances);
        }, worker);
    }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready = false; worker.shutdownNow(); }
}
