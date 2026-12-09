package com.uefn1.browser.engine;

import java.util.Arrays;

/** Single registration point for all engine providers shipped by the application. */
public final class EngineBootstrap {
    private EngineBootstrap() { }

    public static EngineRegistry createRegistry() {
        EngineRegistry registry = new EngineRegistry();
        registry.register(new V8EngineAdapter());
        registry.register(new JavaScriptCoreEngineAdapter());
        registry.register(new SpiderMonkeyEngineAdapter());
        return registry;
    }

    public static EngineManager createManager() {
        EngineManager manager = new EngineManager(createRegistry());
        manager.initializeAll();
        return manager;
    }
}
