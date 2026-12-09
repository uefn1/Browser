package com.uefn1.browser.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe registry. Registration never implies that an engine is initialized or usable. */
public final class EngineRegistry {
    private final Map<String, EngineAdapter> adapters = new ConcurrentHashMap<>();

    public void register(EngineAdapter adapter) {
        if (adapter == null || adapter.describe() == null) throw new IllegalArgumentException("adapter/descriptor required");
        String id = adapter.describe().getId();
        if (adapters.putIfAbsent(id, adapter) != null) {
            throw new IllegalStateException("Engine already registered: " + id);
        }
    }

    public EngineAdapter get(String id) { return adapters.get(id); }

    public Collection<EngineAdapter> all() {
        return Collections.unmodifiableList(new ArrayList<>(adapters.values()));
    }

    public boolean unregister(String id) {
        EngineAdapter removed = adapters.remove(id);
        if (removed == null) return false;
        removed.close();
        return true;
    }
}
