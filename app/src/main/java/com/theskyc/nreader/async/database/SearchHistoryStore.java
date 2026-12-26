package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.components.classes.SearchHistoryEntry;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.utility.LogUtility;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SearchHistoryStore {
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    public static final String TABLE_NAME = "SearchHistory";
    public static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS SearchHistory ("
        + "id INTEGER PRIMARY KEY AUTOINCREMENT, spec TEXT NOT NULL UNIQUE,"
        + "query TEXT NOT NULL, last_used INTEGER NOT NULL);";
    private static final int MAX_ENTRIES = 50;
    private static final String MIGRATION_PREFERENCES = "SearchHistoryMigration";
    private static final String MIGRATION_COMPLETE = "legacy_history_imported";

    private SearchHistoryStore() {}

    public interface LoadCallback {
        void onLoaded(List<SearchHistoryEntry> entries);
    }

    public static void load(Context context, LoadCallback callback) {
        executor.execute(() -> {
            try {
                migrateLegacy(context);
                callback.onLoaded(list());
            } catch (RuntimeException error) {
                LogUtility.w("Unable to load search history", error);
                callback.onLoaded(new ArrayList<>());
            }
        });
    }

    public static void record(SearchHistoryEntry entry) {
        executor.execute(() -> {
            SQLiteDatabase db = database();
            long now = System.currentTimeMillis();
            ContentValues values = new ContentValues(3);
            values.put("spec", entry.toJson());
            values.put("query", entry.getQuery());
            values.put("last_used", now);
            db.beginTransaction();
            try {
                removeMatchingSearches(db, entry);
                db.insertWithOnConflict(TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_REPLACE);
                db.execSQL("DELETE FROM " + TABLE_NAME + " WHERE id NOT IN (SELECT id FROM " + TABLE_NAME
                    + " ORDER BY last_used DESC, id DESC LIMIT " + MAX_ENTRIES + ")");
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        });
    }

    private static void removeMatchingSearches(SQLiteDatabase db, SearchHistoryEntry entry) {
        String key = entry.deduplicationKey();
        List<String> matchingIds = new ArrayList<>();
        try (Cursor cursor = db.query(TABLE_NAME, new String[]{"id", "spec"}, "query=?",
            new String[]{entry.getQuery()}, null, null, null)) {
            while (cursor.moveToNext()) {
                SearchHistoryEntry existing = SearchHistoryEntry.fromJson(cursor.getLong(0), cursor.getString(1), 0);
                if (existing != null && key.equals(existing.deduplicationKey())) {
                    matchingIds.add(cursor.getString(0));
                }
            }
        }
        for (String id : matchingIds) db.delete(TABLE_NAME, "id=?", new String[]{id});
    }

    public static void delete(long id) {
        executor.execute(() -> database().delete(TABLE_NAME, "id=?", new String[]{Long.toString(id)}));
    }

    public static void clear() {
        executor.execute(() -> database().delete(TABLE_NAME, null, null));
    }

    public static void clear(Context context) {
        executor.execute(() -> {
            database().delete(TABLE_NAME, null, null);
            context.getSharedPreferences("History", Context.MODE_PRIVATE).edit().clear().apply();
            context.getSharedPreferences(MIGRATION_PREFERENCES, Context.MODE_PRIVATE)
                .edit().putBoolean(MIGRATION_COMPLETE, true).apply();
        });
    }

    public static boolean isValid(ContentValues values) {
        Long id = values.getAsLong("id");
        String spec = values.getAsString("spec");
        String query = values.getAsString("query");
        Long lastUsed = values.getAsLong("last_used");
        SearchHistoryEntry entry = spec == null ? null : SearchHistoryEntry.fromJson(id == null ? 0 : id, spec,
            lastUsed == null ? 0 : lastUsed);
        return id != null && id > 0 && spec != null && spec.length() <= 65536
            && query != null && query.length() <= 8192 && lastUsed != null && lastUsed > 0
            && entry != null && query.equals(entry.getQuery());
    }

    private static List<SearchHistoryEntry> list() {
        ArrayList<SearchHistoryEntry> entries = new ArrayList<>();
        try (Cursor cursor = database().query(TABLE_NAME, null, null, null, null, null,
            "last_used DESC, id DESC", Integer.toString(MAX_ENTRIES))) {
            while (cursor.moveToNext()) {
                SearchHistoryEntry entry = SearchHistoryEntry.fromJson(cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    cursor.getString(cursor.getColumnIndexOrThrow("spec")),
                    cursor.getLong(cursor.getColumnIndexOrThrow("last_used")));
                if (entry != null) entries.add(entry);
            }
        }
        return entries;
    }

    private static void migrateLegacy(Context context) {
        SharedPreferences migration = context.getSharedPreferences(MIGRATION_PREFERENCES, Context.MODE_PRIVATE);
        if (migration.getBoolean(MIGRATION_COMPLETE, false)) return;
        SharedPreferences legacy = context.getSharedPreferences("History", Context.MODE_PRIVATE);
        Set<String> values = legacy.getStringSet("history", null);
        if (values != null) {
            SQLiteDatabase db = database();
            db.beginTransaction();
            try {
                for (String value : values) {
                    int separator = value.indexOf('|');
                    if (separator <= 0) continue;
                    try {
                        long timestamp = Long.parseLong(value.substring(0, separator));
                        String query = value.substring(separator + 1).trim();
                        if (timestamp <= 0 || query.isEmpty()) continue;
                        SearchHistoryEntry entry = SearchHistoryEntry.legacy(query, timestamp);
                        ContentValues row = new ContentValues(3);
                        row.put("spec", entry.toJson());
                        row.put("query", query);
                        row.put("last_used", timestamp);
                        db.insertWithOnConflict(TABLE_NAME, null, row, SQLiteDatabase.CONFLICT_IGNORE);
                    } catch (NumberFormatException ignored) {
                        // Skip malformed legacy rows while preserving the rest of the history.
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        migration.edit().putBoolean(MIGRATION_COMPLETE, true).apply();
    }

    private static SQLiteDatabase database() {
        SQLiteDatabase db = Database.getDatabase();
        if (db == null || !db.isOpen()) throw new IllegalStateException("Search history database is unavailable");
        return db;
    }
}
