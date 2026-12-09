package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.util.concurrent.CompletionStage;

public interface LayoutEngine extends EngineAdapter {
    CompletionStage<LayoutResult> layout(String layoutTreeSnapshotJson, float viewportWidth,
            float viewportHeight, long treeGeneration);
    final class LayoutResult {
        public final long treeGeneration;
        public final String boxesJson;
        public LayoutResult(long generation, String boxes) {
            treeGeneration = generation; boxesJson = boxes;
        }
    }
}
