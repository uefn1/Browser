package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import android.view.Surface;
import java.util.concurrent.CompletionStage;

public interface GraphicsEngine extends EngineAdapter {
    CompletionStage<Void> renderFrame(String displayListJson, Surface surface, long frameId);
    void onSurfaceLost();
}
