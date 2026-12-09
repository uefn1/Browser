package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;

public interface ImageDecoderEngine extends EngineAdapter {
    CompletionStage<DecodedImage> decode(ByteBuffer encoded, String mimeType, int maxWidth,
            int maxHeight, long maxDecodedBytes);
    final class DecodedImage {
        public final int width, height;
        public final ByteBuffer pixels;
        public DecodedImage(int width, int height, ByteBuffer pixels) {
            this.width = width; this.height = height; this.pixels = pixels.asReadOnlyBuffer();
        }
    }
}
