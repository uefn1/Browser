package com.uefn1.browser.engine;

import java.util.Objects;

/** Versioned capability identifier; support must be explicitly declared by an adapter. */
public final class EngineCapability {
    private final String id;
    private final int version;

    public EngineCapability(String id, int version) {
        if (id == null || !id.matches("[a-z0-9][a-z0-9._-]*")) {
            throw new IllegalArgumentException("Invalid capability id");
        }
        if (version < 1) throw new IllegalArgumentException("Capability version must be positive");
        this.id = id;
        this.version = version;
    }

    public String getId() { return id; }
    public int getVersion() { return version; }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof EngineCapability)) return false;
        EngineCapability that = (EngineCapability) other;
        return version == that.version && id.equals(that.id);
    }

    @Override public int hashCode() { return Objects.hash(id, version); }
    @Override public String toString() { return id + "/" + version; }
}
