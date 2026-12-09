package com.uefn1.browser.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Compatibility-first selection with explicit manual pinning and safe fallback. */
public final class EngineSelector {
    public enum Mode { AUTO, MANUAL }

    public static final class Selection {
        private final EngineAdapter adapter;
        private final String reason;
        Selection(EngineAdapter adapter, String reason) { this.adapter = adapter; this.reason = reason; }
        public EngineAdapter getAdapter() { return adapter; }
        public String getReason() { return reason; }
    }

    public Selection select(EngineRegistry registry, EngineDomain domain,
            EngineRequest request, String abi, int androidApi,
            Mode mode, String pinnedId, boolean allowFallback) {
        return select(registry, domain, request, abi, androidApi, mode, pinnedId, allowFallback,
                java.util.Collections.emptyMap());
    }

    public Selection select(EngineRegistry registry, EngineDomain domain,
            EngineRequest request, String abi, int androidApi,
            Mode mode, String pinnedId, boolean allowFallback, Map<String, Long> measuredNanos) {
        List<EngineAdapter> compatible = new ArrayList<>();
        for (EngineAdapter adapter : registry.all()) {
            EngineDescriptor d = adapter.describe();
            if (d.getDomain() != domain || !adapter.isReady()) continue;
            if (androidApi < d.getMinAndroidApi()) continue;
            if (!d.getSupportedAbis().isEmpty() && !d.getSupportedAbis().contains(abi)) continue;
            if (!d.getCapabilities().containsAll(request.getRequiredCapabilities())) continue;
            compatible.add(adapter);
        }
        if (mode == Mode.MANUAL) {
            EngineAdapter pinned = registry.get(pinnedId);
            if (pinned != null && compatible.contains(pinned)) {
                return new Selection(pinned, "manual pin: compatible and ready");
            }
            if (!allowFallback) return new Selection(null, "manual engine unavailable or incompatible");
        }
        boolean completeProfile = !compatible.isEmpty() && measuredNanos != null
                && compatible.stream().allMatch(a -> measuredNanos.containsKey(a.describe().getId())
                && measuredNanos.get(a.describe().getId()) > 0);
        if (completeProfile) {
            compatible.sort(Comparator.comparingLong(a -> measuredNanos.get(a.describe().getId())));
            return new Selection(compatible.get(0), "lowest median latency in " + EngineBenchmarkRunner.suiteId());
        }
        compatible.sort(Comparator.<EngineAdapter>comparingInt(a -> {
            String id = a.describe().getId();
            // V8 is the primary engine until measured profiles are available.
            if ("v8".equals(id)) return 0;
            if ("javascriptcore".equals(id)) return 1;
            if ("spidermonkey".equals(id)) return 2;
            return 10;
        }).thenComparing(a -> a.describe().getId()));
        if (compatible.isEmpty()) return new Selection(null, "no compatible ready engine");
        return new Selection(compatible.get(0),
                mode == Mode.MANUAL ? "manual pin unavailable; explicit fallback used" : "compatible ready engine; deterministic default");
    }
}
