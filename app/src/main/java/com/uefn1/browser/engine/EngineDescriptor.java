package com.uefn1.browser.engine;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Immutable metadata used for compatibility checks before performance ranking. */
public final class EngineDescriptor {
    private final String id, displayName, version;
    private final EngineDomain domain;
    private final Set<EngineCapability> capabilities;
    private final Set<String> supportedAbis;
    private final Set<ExecutionMode> executionModes;
    private final int minAndroidApi;

    public EngineDescriptor(String id, String displayName, String version, EngineDomain domain,
            Set<EngineCapability> capabilities, Set<String> supportedAbis,
            Set<ExecutionMode> executionModes, int minAndroidApi) {
        if (id == null || !id.matches("[a-z0-9][a-z0-9-]*")) throw new IllegalArgumentException("Invalid engine id");
        if (displayName == null || displayName.trim().isEmpty()) throw new IllegalArgumentException("displayName required");
        if (version == null || version.trim().isEmpty()) throw new IllegalArgumentException("version required");
        if (domain == null) throw new IllegalArgumentException("domain required");
        if (minAndroidApi < 1) throw new IllegalArgumentException("minAndroidApi must be positive");
        this.id = id;
        this.displayName = displayName;
        this.version = version;
        this.domain = domain;
        this.capabilities = immutableCopy(capabilities);
        this.supportedAbis = immutableCopy(supportedAbis);
        this.executionModes = immutableCopy(executionModes);
        this.minAndroidApi = minAndroidApi;
    }

    private static <T> Set<T> immutableCopy(Set<T> source) {
        return Collections.unmodifiableSet(new HashSet<>(source == null ? Collections.emptySet() : source));
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }
    public String getVersion() { return version; }
    public EngineDomain getDomain() { return domain; }
    public Set<EngineCapability> getCapabilities() { return capabilities; }
    public Set<String> getSupportedAbis() { return supportedAbis; }
    public Set<ExecutionMode> getExecutionModes() { return executionModes; }
    public int getMinAndroidApi() { return minAndroidApi; }
}
