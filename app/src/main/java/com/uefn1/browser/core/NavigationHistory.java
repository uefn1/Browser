package com.uefn1.browser.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Per-tab session history. Redirects replace the current entry rather than adding entries. */
public final class NavigationHistory {
    public static final class Entry {
        public final String url;
        public final String title;
        public final long navigationId;
        Entry(String url, String title, long id) { this.url=url; this.title=title; this.navigationId=id; }
    }

    private final List<Entry> entries = new ArrayList<>();
    private int index = -1;
    private final int capacity;

    public NavigationHistory() { this(100); }
    public NavigationHistory(int capacity) {
        if (capacity < 2) throw new IllegalArgumentException("capacity must be >= 2");
        this.capacity=capacity;
    }

    public synchronized void commit(String url, String title, long navigationId) {
        if (url == null || url.trim().isEmpty()) throw new IllegalArgumentException("URL required");
        while (entries.size() > index + 1) entries.remove(entries.size()-1);
        entries.add(new Entry(url, title == null ? "" : title, navigationId));
        if (entries.size() > capacity) entries.remove(0);
        index = entries.size()-1;
    }

    public synchronized void replaceCurrent(String url, String title, long navigationId) {
        if (index < 0) { commit(url, title, navigationId); return; }
        entries.set(index, new Entry(url, title == null ? "" : title, navigationId));
    }

    public synchronized Entry back() { if (index <= 0) return null; return entries.get(--index); }
    public synchronized Entry forward() { if (index + 1 >= entries.size()) return null; return entries.get(++index); }
    public synchronized Entry current() { return index < 0 ? null : entries.get(index); }
    public synchronized boolean canGoBack() { return index > 0; }
    public synchronized boolean canGoForward() { return index >= 0 && index + 1 < entries.size(); }
    public synchronized List<Entry> snapshot() { return Collections.unmodifiableList(new ArrayList<>(entries)); }
}
