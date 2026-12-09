package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;

/** Streaming HTML tokenizer/tree-builder contract. DOM ownership stays outside the parser. */
public interface HtmlParserEngine extends EngineAdapter {
    CompletionStage<Void> feed(long navigationId, ByteBuffer bytes);
    CompletionStage<Void> finish(long navigationId);
    void cancel(long navigationId);
}
