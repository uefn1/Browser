package com.uefn1.browser.engine;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** V8 adapter. It becomes usable only when libbrowser_v8 is packaged in the APK. */
public final class V8EngineAdapter extends NativeJavaScriptEngineAdapter {
    private static final Set<EngineCapability> CAPS;
    static {
        Set<EngineCapability> caps = new HashSet<>();
        caps.add(new EngineCapability("js.ecmascript.runtime", 1));
        caps.add(new EngineCapability("js.promise.runtime", 1));
        caps.add(new EngineCapability("js.isolate", 1));
        CAPS = Collections.unmodifiableSet(caps);
    }
    public V8EngineAdapter() {
        super(new EngineDescriptor("v8", "Google V8", "89da89877128f3f42d4d44cd40779e0973588448",
                EngineDomain.JAVASCRIPT, CAPS, Collections.singleton("arm64-v8a"),
                Collections.singleton(ExecutionMode.JIT), 26), "browser_v8");
    }
    @Override protected native long createRuntime();
    @Override protected native String evaluate(long runtime, String source, long timeoutMillis)
            throws NativeExecutionException;
    @Override protected native void destroyRuntime(long runtime);
}
