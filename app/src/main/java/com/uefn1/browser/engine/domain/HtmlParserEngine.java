package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;

/** Streaming HTML input; parser output is an immutable JSON DOM snapshot. */
public interface HtmlParserEngine extends EngineAdapter {
    CompletionStage<Void> feed(long navigationId, ByteBuffer bytes);
    CompletionStage<HtmlParseResult> finish(long navigationId);
    void cancel(long navigationId);

    final class HtmlParseResult {
        public final long navigationId;
        public final String documentJson;
        public final int nodeCount;
        public HtmlParseResult(long navigationId, String documentJson, int nodeCount) {
            this.navigationId = navigationId;
            this.documentJson = documentJson;
            this.nodeCount = nodeCount;
        }
    }
}
