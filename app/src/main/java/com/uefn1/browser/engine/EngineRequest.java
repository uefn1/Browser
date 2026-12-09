package com.uefn1.browser.engine;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** One isolated engine operation. A request never transfers live objects between runtimes. */
public final class EngineRequest {
    private final String source;
    private final long timeoutMillis;
    private final Set<EngineCapability> requiredCapabilities;

    public EngineRequest(String source, long timeoutMillis, Set<EngineCapability> requiredCapabilities) {
        if (source == null) throw new IllegalArgumentException("source required");
        if (timeoutMillis < 1) throw new IllegalArgumentException("timeoutMillis must be positive");
        this.source = source;
        this.timeoutMillis = timeoutMillis;
        this.requiredCapabilities = Collections.unmodifiableSet(new HashSet<>(
                requiredCapabilities == null ? Collections.emptySet() : requiredCapabilities));
    }

    public String getSource() { return source; }
    public long getTimeoutMillis() { return timeoutMillis; }
    public Set<EngineCapability> getRequiredCapabilities() { return requiredCapabilities; }
}
