package com.uefn1.browser.engine.domain;

import com.uefn1.browser.engine.EngineAdapter;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;

public interface WebAssemblyEngine extends EngineAdapter {
    CompletionStage<WasmInstance> instantiate(ByteBuffer moduleBytes, long memoryLimitBytes);
    final class WasmInstance {
        public final long instanceId;
        public WasmInstance(long instanceId) { this.instanceId = instanceId; }
    }
}
