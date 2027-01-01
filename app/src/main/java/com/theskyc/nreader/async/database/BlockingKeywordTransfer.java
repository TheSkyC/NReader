package com.theskyc.nreader.async.database;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;
import android.util.JsonToken;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Shared title-keyword encoding used by standalone rule files and full backups. */
public final class BlockingKeywordTransfer {
    public static final String BACKUP_SECTION = BlockingRules.KEYWORDS;

    static final class Keyword {
        final String text;
        final BlockingRules.Action action;

        Keyword(String text, BlockingRules.Action action) {
            this.text = text;
            this.action = action;
        }

        boolean matches(Keyword other) {
            return text.equals(other.text) && action == other.action;
        }
    }

    private BlockingKeywordTransfer() { }

    public static Cursor exportRows(SQLiteDatabase database) {
        return database.rawQuery("SELECT keyword, action FROM " + BlockingRules.KEYWORDS + " ORDER BY keywordKey", null);
    }

    public static void restore(SQLiteDatabase database, JsonReader reader) throws IOException {
        List<Keyword> rows = readRows(reader);
        clear(database);
        for (Keyword row : rows) store(database, row);
    }

    public static void clear(SQLiteDatabase database) {
        database.delete(BlockingRules.KEYWORDS, null, null);
    }

    static List<Keyword> readRows(JsonReader reader) throws IOException {
        List<Keyword> rows = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        reader.beginArray();
        while (reader.hasNext()) {
            if (rows.size() >= BlockingRules.MAX_KEYWORDS) throw new IOException("Too many title keywords");
            String keyword = null;
            BlockingRules.Action action = null;
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if ("keyword".equals(field) && keyword == null && reader.peek() == JsonToken.STRING) {
                    keyword = reader.nextString();
                } else if ("action".equals(field) && action == null && reader.peek() == JsonToken.NUMBER) {
                    try {
                        action = BlockingRules.Action.fromCode(Integer.parseInt(reader.nextString()));
                    } catch (NumberFormatException exception) {
                        throw new IOException("Invalid title keyword action", exception);
                    }
                    if (action == null || action == BlockingRules.Action.QUERY)
                        throw new IOException("Invalid title keyword action");
                } else {
                    throw new IOException("Invalid title keyword field");
                }
            }
            reader.endObject();
            keyword = BlockingRules.normalizeKeyword(keyword);
            if (keyword == null || action == null || !keys.add(BlockingRules.keywordKey(keyword)))
                throw new IOException("Invalid or duplicate title keyword");
            rows.add(new Keyword(keyword, action));
        }
        reader.endArray();
        return rows;
    }

    @Nullable
    static Keyword find(SQLiteDatabase database, Keyword incoming) {
        try (Cursor row = database.rawQuery("SELECT keyword, action FROM " + BlockingRules.KEYWORDS
            + " WHERE keywordKey = ?", new String[]{BlockingRules.keywordKey(incoming.text)})) {
            return row.moveToFirst() ? new Keyword(row.getString(0), BlockingRules.Action.fromCode(row.getInt(1))) : null;
        }
    }

    static void store(SQLiteDatabase database, Keyword row) {
        BlockingRules.putKeyword(database, row.text, row.action);
    }

    static void checkLimit(SQLiteDatabase database) throws IOException {
        if (DatabaseUtils.queryNumEntries(database, BlockingRules.KEYWORDS) > BlockingRules.MAX_KEYWORDS)
            throw new IOException("Imported rules exceed the title keyword limit");
    }
}
