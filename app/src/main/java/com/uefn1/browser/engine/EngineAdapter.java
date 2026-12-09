package com.uefn1.browser.engine;

import java.util.concurrent.CompletionStage;

/** Adapter boundary for V8, JavaScriptCore, SpiderMonkey and future processing engines. */
public interface EngineAdapter extends AutoCloseable {
    EngineDescriptor describe();
    void initialize() throws Exception;
    boolean isReady();

    /** Implementations must enforce request timeouts and must not leak runtime-owned objects. */
    CompletionStage<EngineResult> execute(EngineRequest request);

    @Override void close();
}
