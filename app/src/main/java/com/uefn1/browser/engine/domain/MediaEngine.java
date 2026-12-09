package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;

public interface MediaEngine extends EngineAdapter {
    CompletionStage<MediaInfo> inspect(ByteBuffer mediaData, String mimeType);
    final class MediaInfo {
        public final String container, codec;
        public final long durationMillis;
        public MediaInfo(String container, String codec, long durationMillis) {
            this.container = container; this.codec = codec; this.durationMillis = durationMillis;
        }
    }
}
