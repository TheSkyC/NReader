package com.theskyc.nreader.settings.search;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class SettingsSearchHistory {
    public static final int MAX_ENTRIES = 5;
    private static final String FILE = "settings_search";
    private static final String RECENT = "recent";
    private static final String PINNED = "pinned";
    private static final Object LOCK = new Object();
    private final SharedPreferences preferences;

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

    public void record(String id) {
        synchronized (LOCK) {
            List<String> recent = read(RECENT);
            recent.remove(id);
            recent.add(0, id);
            if (recent.size() > MAX_ENTRIES) recent.remove(MAX_ENTRIES);
            write(RECENT, recent);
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

    public void clearRecent() {
        synchronized (LOCK) {
            preferences.edit().remove(RECENT).apply();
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
            if (ids.remove(id)) write(key, ids);
        }
    }

    private List<String> read(String key) {
        List<String> ids = new ArrayList<>(MAX_ENTRIES);
        try {
            JSONArray values = new JSONArray(preferences.getString(key, "[]"));
            for (int index = 0; index < values.length() && ids.size() < MAX_ENTRIES; index++) {
                String id = values.optString(index, "");
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
        } catch (JSONException | ClassCastException invalid) {
            preferences.edit().remove(key).apply();
        }
        return ids;
    }

    private void write(String key, List<String> ids) {
        preferences.edit().putString(key, new JSONArray(ids).toString()).apply();
    }
}
