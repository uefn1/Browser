package com.uefn1.browser.engine.platform;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.ImageDecoderEngine;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded Android BitmapFactory decoder. Output pixels are owned by the returned result. */
public final class AndroidImageDecoderEngine implements ImageDecoderEngine {
    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private volatile boolean ready;
    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("android-image", "Android Bitmap Decoder", "platform-api-26+",
                EngineDomain.IMAGE_DECODER, Collections.singleton(new EngineCapability("image.bitmap.decode",1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use ImageDecoderEngine.decode()", 0));
    }
    @Override public CompletionStage<DecodedImage> decode(ByteBuffer encoded, String mimeType,
            int maxWidth, int maxHeight, long maxDecodedBytes) {
        if (!ready) return failed(new IllegalStateException("Image decoder not initialized"));
        if (encoded == null || maxWidth < 1 || maxHeight < 1 || maxDecodedBytes < 4)
            return failed(new IllegalArgumentException("Invalid image decode limits"));
        ByteBuffer copy = encoded.asReadOnlyBuffer();
        byte[] bytes = new byte[copy.remaining()]; copy.get(bytes);
        return CompletableFuture.supplyAsync(() -> {
            BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IllegalArgumentException("Unsupported image");
            int sample = 1;
            while ((bounds.outWidth / sample > maxWidth || bounds.outHeight / sample > maxHeight ||
                    ((long) Math.max(1,bounds.outWidth/sample) * Math.max(1,bounds.outHeight/sample) * 4L) > maxDecodedBytes)
                    && sample <= (1 << 29)) sample <<= 1;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample; opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bitmap == null) throw new IllegalArgumentException("Image decode failed");
            long size = (long) bitmap.getWidth() * bitmap.getHeight() * 4L;
            if (size > maxDecodedBytes || size > Integer.MAX_VALUE) { bitmap.recycle(); throw new IllegalStateException("Decoded image exceeds memory budget"); }
            ByteBuffer pixels = ByteBuffer.allocateDirect((int) size);
            bitmap.copyPixelsToBuffer(pixels); pixels.flip();
            int w = bitmap.getWidth(), h = bitmap.getHeight(); bitmap.recycle();
            return new DecodedImage(w, h, pixels);
        }, worker);
    }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready = false; worker.shutdownNow(); }
}
