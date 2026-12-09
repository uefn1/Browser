package com.uefn1.browser.engine;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Persists only measured synthetic-suite latency, keyed by ABI/API and engine version. */
public final class EnginePerformanceStore {
    private static final String PREFS = "browser_engine_benchmarks";
    private static final String KEY_PROFILES = "profiles";
    private final SharedPreferences preferences;
    public EnginePerformanceStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static String profileKey(String abi, int api) {
        return "v1|" + abi + "|api" + api;
    }
    public synchronized void save(String abi, int api, Map<String, Long> mediansNanos) {
        try {
            JSONObject root = new JSONObject(preferences.getString(KEY_PROFILES, "{}"));
            JSONObject profile = new JSONObject();
            for (Map.Entry<String, Long> entry : mediansNanos.entrySet()) {
                if (entry.getValue() != null && entry.getValue() > 0)
                    profile.put(entry.getKey(), entry.getValue());
            }
            root.put(profileKey(abi, api), profile);
            preferences.edit().putString(KEY_PROFILES, root.toString()).apply();
        } catch (Exception ignored) { }
    }
    public synchronized Map<String, Long> load(String abi, int api) {
        try {
            JSONObject root = new JSONObject(preferences.getString(KEY_PROFILES, "{}"));
            JSONObject profile = root.optJSONObject(profileKey(abi, api));
            if (profile == null) return Collections.emptyMap();
            Map<String, Long> result = new HashMap<>();
            Iterator<String> keys = profile.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                long value = profile.optLong(id, 0);
                if (value > 0) result.put(id, value);
            }
            return Collections.unmodifiableMap(result);
        } catch (Exception ignored) { return Collections.emptyMap(); }
    }
}
