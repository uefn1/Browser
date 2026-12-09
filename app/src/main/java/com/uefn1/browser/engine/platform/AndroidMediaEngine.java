package com.uefn1.browser.engine.platform;

import android.media.MediaMetadataRetriever;
import com.uefn1.browser.engine.*;
import com.uefn1.browser.engine.domain.MediaEngine;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Uses Android's codec metadata stack; playback remains owned by the media pipeline. */
public final class AndroidMediaEngine implements MediaEngine {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean ready;
    @Override public EngineDescriptor describe() {
        return new EngineDescriptor("android-media", "Android Media Framework", "platform-api-26+",
                EngineDomain.MEDIA, Collections.singleton(new EngineCapability("media.metadata.inspect",1)),
                Collections.emptySet(), Collections.singleton(ExecutionMode.NATIVE), 26);
    }
    @Override public void initialize() { ready = true; }
    @Override public boolean isReady() { return ready; }
    @Override public CompletionStage<EngineResult> execute(EngineRequest request) {
        return CompletableFuture.completedFuture(EngineResult.failure(EngineResult.Status.UNSUPPORTED,
                "Use MediaEngine.inspect()", 0));
    }
    @Override public CompletionStage<MediaInfo> inspect(ByteBuffer data, String mimeType) {
        if (!ready) return failed(new IllegalStateException("Media engine not initialized"));
        if (data == null) return failed(new IllegalArgumentException("media data required"));
        ByteBuffer src = data.asReadOnlyBuffer(); byte[] bytes = new byte[src.remaining()]; src.get(bytes);
        return CompletableFuture.supplyAsync(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(new android.media.MediaDataSource() {
                    @Override public int readAt(long position, byte[] buffer, int offset, int size) {
                        if (position >= bytes.length) return -1;
                        int count = (int)Math.min(size, bytes.length - position);
                        System.arraycopy(bytes, (int)position, buffer, offset, count); return count;
                    }
                    @Override public long getSize() { return bytes.length; }
                    @Override public void close() { }
                });
                String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                String mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
                return new MediaInfo(mimeType == null ? "unknown" : mimeType,
                        mime == null ? "unknown" : mime,
                        duration == null ? 0 : Long.parseLong(duration));
            } catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
            finally { try { retriever.release(); } catch (Exception ignored) { } }
        }, worker);
    }
    private static <T> CompletionStage<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>(); f.completeExceptionally(t); return f;
    }
    @Override public void close() { ready = false; worker.shutdownNow(); }
}
