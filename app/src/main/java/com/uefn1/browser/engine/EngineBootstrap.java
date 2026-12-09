package com.uefn1.browser.engine;

import com.uefn1.browser.engine.platform.AndroidFontEngine;
import com.uefn1.browser.engine.platform.AndroidImageDecoderEngine;
import com.uefn1.browser.engine.platform.AndroidMediaEngine;
import com.uefn1.browser.engine.platform.PlatformNetworkEngine;\nimport com.uefn1.browser.engine.platform.AndroidCanvasGraphicsEngine;

/** Central provider registration. Native JS runtimes are optional until their .so files ship. */
public final class EngineBootstrap {
    private EngineBootstrap() { }

    public static EngineRegistry createRegistry() {
        EngineRegistry registry = new EngineRegistry();
        registry.register(new V8EngineAdapter());
        registry.register(new JavaScriptCoreEngineAdapter());
        registry.register(new SpiderMonkeyEngineAdapter());
        registry.register(new PlatformNetworkEngine());
        registry.register(new AndroidImageDecoderEngine());
        registry.register(new AndroidMediaEngine());
        registry.register(new AndroidFontEngine());\n        registry.register(new AndroidCanvasGraphicsEngine());
        return registry;
    }

    public static EngineManager createManager() {
        EngineManager manager = new EngineManager(createRegistry());
        manager.initializeAll();
        return manager;
    }
}
