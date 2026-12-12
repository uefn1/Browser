package com.uefn1.browser.engine;

import com.uefn1.browser.engine.platform.AndroidCanvasGraphicsEngine;
import com.uefn1.browser.engine.platform.AndroidFontEngine;
import com.uefn1.browser.engine.platform.AndroidImageDecoderEngine;
import com.uefn1.browser.engine.platform.AndroidMediaEngine;
import com.uefn1.browser.engine.platform.BasicCssParserEngine;
import com.uefn1.browser.engine.platform.BasicLayoutEngine;
import com.uefn1.browser.engine.platform.BasicStyleResolverEngine;
import com.uefn1.browser.engine.platform.JsoupHtmlParserEngine;
import com.uefn1.browser.engine.platform.PlatformNetworkEngine;

/** Central provider registration. Missing native JS runtimes fail independently. */
public final class EngineBootstrap {
    private EngineBootstrap() { }

    public static EngineRegistry createRegistry() {
        EngineRegistry registry = new EngineRegistry();
        registry.register(new V8EngineAdapter());
        registry.register(new JavaScriptCoreEngineAdapter());
        registry.register(new SpiderMonkeyEngineAdapter());
        registry.register(new WasmtimeEngineAdapter());
        registry.register(new JsoupHtmlParserEngine());
        registry.register(new BasicCssParserEngine());
        registry.register(new BasicStyleResolverEngine());
        registry.register(new BasicLayoutEngine());
        registry.register(new AndroidCanvasGraphicsEngine());
        registry.register(new PlatformNetworkEngine());
        registry.register(new AndroidImageDecoderEngine());
        registry.register(new AndroidMediaEngine());
        registry.register(new AndroidFontEngine());
        return registry;
    }

    public static EngineManager createManager() {
        EngineManager manager = new EngineManager(createRegistry());
        manager.initializeAll();
        return manager;
    }
}
