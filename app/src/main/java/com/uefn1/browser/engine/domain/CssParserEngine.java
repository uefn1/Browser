package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.util.concurrent.CompletionStage;

public interface CssParserEngine extends EngineAdapter {
    CompletionStage<CssParseResult> parse(String stylesheet, long stylesheetVersion);
    final class CssParseResult {
        public final long version;
        public final String normalizedAstJson;
        public CssParseResult(long version, String normalizedAstJson) {
            this.version = version; this.normalizedAstJson = normalizedAstJson;
        }
    }
}
