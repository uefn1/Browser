package com.uefn1.browser.engine;

import android.content.Context;
import android.content.SharedPreferences;

/** Persistent AUTO/PINNED selection settings. A pin never implies that the runtime is available. */
public final class EngineSelectionPreferences {
    private static final String PREFS = "browser_engine_selection";
    private static final String KEY_MODE = "mode";
    private static final String KEY_PINNED = "pinned_engine";
    private static final String KEY_FALLBACK = "allow_fallback";
    private final SharedPreferences preferences;

    public EngineSelectionPreferences(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    public EngineSelector.Mode getMode() {
        try { return EngineSelector.Mode.valueOf(preferences.getString(KEY_MODE, "AUTO")); }
        catch (IllegalArgumentException ignored) { return EngineSelector.Mode.AUTO; }
    }
    public String getPinnedEngineId() { return preferences.getString(KEY_PINNED, "v8"); }
    public boolean isFallbackAllowed() { return preferences.getBoolean(KEY_FALLBACK, false); }
    public void selectAuto() {
        preferences.edit().putString(KEY_MODE, "AUTO").remove(KEY_PINNED)
                .putBoolean(KEY_FALLBACK, false).apply();
    }
    public void pin(String engineId, boolean allowFallback) {
        if (engineId == null || !engineId.matches("[a-z0-9][a-z0-9-]*"))
            throw new IllegalArgumentException("Invalid engine ID");
        preferences.edit().putString(KEY_MODE, "MANUAL").putString(KEY_PINNED, engineId)
                .putBoolean(KEY_FALLBACK, allowFallback).apply();
    }
}
