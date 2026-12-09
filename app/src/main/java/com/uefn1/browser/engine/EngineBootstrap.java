package com.uefn1.browser.engine;

import com.uefn1.browser.engine.platform.AndroidFontEngine;
import com.uefn1.browser.engine.platform.AndroidImageDecoderEngine;
import com.uefn1.browser.engine.platform.AndroidMediaEngine;
import com.uefn1.browser.engine.platform.PlatformNetworkEngine;\nimport com.uefn1.browser.engine.platform.AndroidCanvasGraphicsEngine;\nimport com.uefn1.browser.engine.platform.JsoupHtmlParserEngine;\nimport com.uefn1.browser.engine.platform.BasicCssParserEngine;\nimport com.uefn1.browser.engine.platform.BasicStyleResolverEngine;\nimport com.uefn1.browser.engine.platform.BasicLayoutEngine;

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
        registry.register(new AndroidFontEngine());\n        registry.register(new AndroidCanvasGraphicsEngine());\n        registry.register(new JsoupHtmlParserEngine());\n        registry.register(new BasicCssParserEngine());\n        registry.register(new BasicStyleResolverEngine());\n        registry.register(new BasicLayoutEngine());
        return registry;
    }

    public static EngineManager createManager() {
        EngineManager manager = new EngineManager(createRegistry());
        manager.initializeAll();
        return manager;
    }
}
