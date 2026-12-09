package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.util.concurrent.CompletionStage;

public interface FontEngine extends EngineAdapter {
    CompletionStage<GlyphRun> shape(String text, String fontFamily, float fontSize,
            String localeTag, boolean rightToLeft);
    final class GlyphRun {
        public final int[] glyphIds;
        public final float[] advances;
        public GlyphRun(int[] glyphIds, float[] advances) {
            this.glyphIds = glyphIds.clone(); this.advances = advances.clone();
        }
    }
}
