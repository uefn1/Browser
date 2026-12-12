package com.uefn1.browser.core;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Origin-partitioned local key/value storage with a strict per-origin byte quota. */
public final class OriginStorage {
    private static final long DEFAULT_QUOTA_BYTES = 5L * 1024L * 1024L;
    private final SharedPreferences preferences;
    private final long quotaBytes;

    public OriginStorage(Context context) { this(context, DEFAULT_QUOTA_BYTES); }

    public OriginStorage(Context context, long quotaBytes) {
        if (context == null || quotaBytes <= 0) throw new IllegalArgumentException("context and positive quota required");
        this.preferences = context.getApplicationContext().getSharedPreferences("browser-origin-storage-v1", Context.MODE_PRIVATE);
        this.quotaBytes = quotaBytes;
    }

    private String key(SecurityOrigin origin, String name) {
        if (origin == null || origin.isOpaque()) throw new SecurityException("Opaque origins cannot access persistent storage");
        if (name == null || name.isEmpty()) throw new IllegalArgumentException("Storage key required");
        return origin.serialized() + "\u0000" + name;
    }

    private static String prefix(SecurityOrigin origin) {\n        String encoded = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(\n                origin.serialized().getBytes(StandardCharsets.UTF_8));\n        return encoded + ":";\n    }\n\n    public synchronized String getItem(SecurityOrigin origin, String name) {
        return preferences.getString(key(origin, name), null);
    }

    public synchronized void setItem(SecurityOrigin origin, String name, String value) {
        String fullKey = key(origin, name);
        if (value == null) { removeItem(origin, name); return; }
        long usage = 0;
        String prefix = origin.serialized() + "\u0000";
        Map<String, ?> all = preferences.getAll();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                String existing = String.valueOf(entry.getValue());
                usage += entry.getKey().substring(prefix.length()).getBytes(StandardCharsets.UTF_8).length;
                usage += existing.getBytes(StandardCharsets.UTF_8).length;
            }
        }
        String old = preferences.getString(fullKey, null);
        if (old != null) usage -= old.getBytes(StandardCharsets.UTF_8).length;
        long newUsage = usage + name.getBytes(StandardCharsets.UTF_8).length +
                value.getBytes(StandardCharsets.UTF_8).length;
        if (newUsage > quotaBytes) throw new IllegalStateException("Origin storage quota exceeded");
        preferences.edit().putString(fullKey, value).apply();
    }

    public synchronized void removeItem(SecurityOrigin origin, String name) {
        preferences.edit().remove(key(origin, name)).apply();
    }

    public synchronized void clear(SecurityOrigin origin) {
        if (origin == null || origin.isOpaque()) throw new SecurityException("Opaque origins cannot access persistent storage");
        String prefix = origin.serialized() + "\u0000";
        SharedPreferences.Editor editor = preferences.edit();
        for (String existing : preferences.getAll().keySet())
            if (existing.startsWith(prefix)) editor.remove(existing);
        editor.apply();
    }

    public synchronized List<String> keys(SecurityOrigin origin) {
        if (origin == null || origin.isOpaque()) throw new SecurityException("Opaque origins cannot access persistent storage");
        String prefix = origin.serialized() + "\u0000";
        List<String> result = new ArrayList<>();
        for (String existing : preferences.getAll().keySet())
            if (existing.startsWith(prefix)) result.add(existing.substring(prefix.length()));
        Collections.sort(result);
        return Collections.unmodifiableList(result);
    }
}
