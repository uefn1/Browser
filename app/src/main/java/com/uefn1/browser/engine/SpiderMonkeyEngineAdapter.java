package com.uefn1.browser.engine;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** SpiderMonkey adapter; unavailable until its Android ARM64 native package is linked. */
public final class SpiderMonkeyEngineAdapter extends NativeJavaScriptEngineAdapter {
    private static final Set<EngineCapability> CAPS;
    static {
        Set<EngineCapability> caps = new HashSet<>();
        caps.add(new EngineCapability("js.ecmascript.runtime", 1));
        caps.add(new EngineCapability("js.promise.runtime", 1));
        CAPS = Collections.unmodifiableSet(caps);
    }
    public SpiderMonkeyEngineAdapter() {
        super(new EngineDescriptor("spidermonkey", "Mozilla SpiderMonkey", "79ef9b8f93e4522d4c0984b37e54ece74c0795d4",
                EngineDomain.JAVASCRIPT, CAPS, Collections.singleton("arm64-v8a"),
                Collections.singleton(ExecutionMode.JIT), 26), "browser_spidermonkey");
    }
    @Override protected native long createRuntime();
    @Override protected native String evaluate(long runtime, String source, long timeoutMillis)
            throws NativeExecutionException;
    @Override protected native void destroyRuntime(long runtime);
}
