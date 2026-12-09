package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.util.concurrent.CompletionStage;

public interface StyleResolverEngine extends EngineAdapter {
    CompletionStage<StyleResult> resolve(String domSnapshotJson, String stylesheetSnapshotJson,
            long domGeneration);
    final class StyleResult {
        public final long domGeneration;
        public final String computedStyleJson;
        public StyleResult(long generation, String styles) {
            domGeneration = generation; computedStyleJson = styles;
        }
    }
}
