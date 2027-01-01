package com.theskyc.nreader.settings.search;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class SettingsSearchHistory {
    public static final int MAX_ENTRIES = 5;
    private static final int MAX_QUERIES = 8;
    private static final String FILE = "settings_search";
    private static final String RECENT = "recent";
    private static final String PINNED = "pinned";
    private static final String QUERIES = "queries";
    private static final Object LOCK = new Object();
    private final SharedPreferences preferences;

    public static final class ClearedHistory {
        private final List<String> queries;
        private final List<String> recent;

        private ClearedHistory(List<String> queries, List<String> recent) {
            this.queries = queries;
            this.recent = recent;
        }
    }

    public SettingsSearchHistory(Context context) {
        preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        // Wait for the initial read on the index worker before the UI can use this store.
        preferences.contains(RECENT);
    }

    public List<String> recent() {
        synchronized (LOCK) {
            return read(RECENT);
        }
    }

    public List<String> pinned() {
        synchronized (LOCK) {
            return read(PINNED);
        }
    }

    public List<String> queries() {
        synchronized (LOCK) {
            return read(QUERIES);
        }
    }

    public void record(String id) {
        recordSearch(null, id);
    }

    public void recordSearch(@Nullable String query, @Nullable String id) {
        synchronized (LOCK) {
            SharedPreferences.Editor editor = preferences.edit();
            if (id != null && !id.isEmpty()) {
                editor.putString(RECENT, encode(moveToFront(RECENT, id)));
            }
            if (query != null && query.length() <= SettingsSearchIndex.MAX_QUERY_LENGTH) {
                String text = query.trim();
                if (!queryKey(text).isEmpty()) {
                    editor.putString(QUERIES, encode(moveToFront(QUERIES, text)));
                }
            }
            editor.apply();
        }
    }

    public boolean pin(String id) {
        synchronized (LOCK) {
            List<String> pinned = read(PINNED);
            if (pinned.contains(id)) return true;
            if (pinned.size() >= MAX_ENTRIES) return false;
            pinned.add(id);
            write(PINNED, pinned);
            return true;
        }
    }

    public void unpin(String id) {
        remove(PINNED, id);
    }

    public void removeRecent(String id) {
        remove(RECENT, id);
    }

    public void removeQuery(String query) {
        remove(QUERIES, query);
    }

    public void clearRecent() {
        synchronized (LOCK) {
            preferences.edit().remove(RECENT).apply();
        }
    }

    public ClearedHistory clearHistory() {
        synchronized (LOCK) {
            ClearedHistory cleared = new ClearedHistory(read(QUERIES), read(RECENT));
            preferences.edit().remove(QUERIES).remove(RECENT).apply();
            return cleared;
        }
    }

    public void restoreHistory(ClearedHistory cleared) {
        synchronized (LOCK) {
            preferences.edit()
                .putString(QUERIES, encode(merge(QUERIES, cleared.queries)))
                .putString(RECENT, encode(merge(RECENT, cleared.recent)))
                .apply();
        }
    }

    public void prune(Predicate<String> visible) {
        synchronized (LOCK) {
            List<String> recent = read(RECENT);
            if (recent.removeIf(visible.negate())) write(RECENT, recent);
            List<String> pinned = read(PINNED);
            if (pinned.removeIf(visible.negate())) write(PINNED, pinned);
        }
    }

    private void remove(String key, String id) {
        synchronized (LOCK) {
            List<String> ids = read(key);
            String identity = identity(key, id);
            if (ids.removeIf(value -> identity(key, value).equals(identity))) write(key, ids);
        }
    }

    private List<String> moveToFront(String key, String value) {
        List<String> values = new ArrayList<>();
        values.add(value);
        appendDistinct(key, values, read(key));
        return values;
    }

    private List<String> merge(String key, List<String> older) {
        List<String> values = read(key);
        appendDistinct(key, values, older);
        return values;
    }

    private static void appendDistinct(String key, List<String> values, List<String> candidates) {
        int limit = limit(key);
        for (String candidate : candidates) {
            if (values.size() >= limit) break;
            addDistinct(key, values, candidate);
        }
    }

    private static void addDistinct(String key, List<String> values, String candidate) {
        String identity = identity(key, candidate);
        if (!identity.isEmpty() && values.stream().noneMatch(value -> identity(key, value).equals(identity))) {
            values.add(candidate);
        }
    }

    private static int limit(String key) {
        return QUERIES.equals(key) ? MAX_QUERIES : MAX_ENTRIES;
    }

    private static String identity(String key, String value) {
        return QUERIES.equals(key) ? queryKey(value) : value;
    }

    private static String queryKey(String query) {
        return SettingsSearchIndex.foldWidthAndCase(query).trim();
    }

    private List<String> read(String key) {
        int limit = limit(key);
        List<String> ids = new ArrayList<>(limit);
        try {
            JSONArray values = new JSONArray(preferences.getString(key, "[]"));
            for (int index = 0; index < values.length() && ids.size() < limit; index++) {
                Object item = values.opt(index);
                if (!(item instanceof String)) continue;
                String value = (String) item;
                if (!QUERIES.equals(key) || value.length() <= SettingsSearchIndex.MAX_QUERY_LENGTH) {
                    addDistinct(key, ids, value);
                }
            }
        } catch (JSONException | ClassCastException invalid) {
            preferences.edit().remove(key).apply();
        }
        return ids;
    }

    private void write(String key, List<String> ids) {
        preferences.edit().putString(key, encode(ids)).apply();
    }

    private static String encode(List<String> values) {
        return new JSONArray(values).toString();
    }
}
