package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.settings.Login;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class BlockingRules {
    static final String ACTION_COLUMN = "blockingAction INTEGER NOT NULL DEFAULT 0 CHECK (blockingAction IN (0, 1, 2))";
    static final String KEYWORDS = "BlockingKeywords";
    private static final String OVERRIDES = "AccountBlockingOverrides";
    public static final int MAX_KEYWORD_LENGTH = 128;
    public static final int MAX_KEYWORDS = 1000;

    public enum Action {
        QUERY(0), HIDE(1), BLUR(2);

        public final int code;

        Action(int code) {
            this.code = code;
        }

        @Nullable
        public static Action fromCode(int code) {
            switch (code) {
                case 0: return QUERY;
                case 1: return HIDE;
                case 2: return BLUR;
                default: return null;
            }
        }
    }

    public static final class Rule {
        @Nullable public final Tag tag;
        @Nullable public final String keyword;
        @Nullable public final Action deviceAction;
        @Nullable public final Action accountAction;

        private Rule(@Nullable Tag tag, @Nullable String keyword,
                     @Nullable Action deviceAction, @Nullable Action accountAction) {
            this.tag = tag;
            this.keyword = keyword;
            this.deviceAction = deviceAction;
            this.accountAction = accountAction;
        }

        public Action action() {
            return deviceAction != null ? deviceAction : accountAction;
        }
    }

    private BlockingRules() { }

    static void createTables(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS " + KEYWORDS
            + " (keywordKey TEXT PRIMARY KEY NOT NULL, keyword TEXT NOT NULL,"
            + " action INTEGER NOT NULL CHECK (action IN (1, 2)))");
        database.execSQL("CREATE TABLE IF NOT EXISTS " + OVERRIDES
            + " (identity TEXT NOT NULL, idTag INTEGER NOT NULL CHECK (idTag > 0),"
            + " type INTEGER NOT NULL CHECK (type BETWEEN 1 AND 7),"
            + " action INTEGER NOT NULL CHECK (action IN (1, 2)), PRIMARY KEY (identity, idTag))");
    }

    @WorkerThread
    public static List<Rule> read(@Nullable String accountIdentity) {
        SQLiteDatabase database = Queries.db;
        if (database == null || !database.isOpen()) return Collections.emptyList();
        Map<Integer, Rule> tags = readDeviceTags(database);
        long revision = Login.currentOnlineTagsRevision();
        if (accountIdentity != null && accountIdentity.equals(Login.currentOnlineTagsIdentity())) {
            List<Tag> accountTags = Queries.TagTable.getAllOnlineBlacklisted();
            Map<Integer, Action> overrides = readTagActions(database, accountIdentity);
            if (revision == Login.currentOnlineTagsRevision()
                && accountIdentity.equals(Login.currentOnlineTagsIdentity())) {
                for (Tag tag : accountTags) {
                    Rule existing = tags.get(tag.getId());
                    Action device = existing != null && existing.tag.getType().equals(tag.getType())
                        ? existing.deviceAction : null;
                    tags.put(tag.getId(), new Rule(tag, null, device,
                        overrides.getOrDefault(tag.getId(), Action.QUERY)));
                }
            }
        }
        List<Rule> result = new ArrayList<>(tags.values());
        try (Cursor rows = database.rawQuery("SELECT keyword, action FROM " + KEYWORDS + " ORDER BY keywordKey", null)) {
            while (rows.moveToNext()) {
                result.add(new Rule(null, rows.getString(0), Action.fromCode(rows.getInt(1)), null));
            }
        }
        return Collections.unmodifiableList(result);
    }

    public static List<Tag> localQueryRules(List<Tag> rules) {
        if (rules.isEmpty()) return rules;
        Map<Integer, Rule> deviceTags = readDeviceTags(Queries.db);
        rules.removeIf(tag -> tag.getStatus() == TagStatus.AVOIDED
            && deviceAction(deviceTags, tag, Action.QUERY) != Action.QUERY);
        return rules;
    }

    public static List<Tag> accountQueryRules(List<Tag> rules) {
        if (rules.isEmpty()) return rules;
        String identity = Login.currentOnlineTagsIdentity();
        if (identity == null) return Collections.emptyList();
        Map<Integer, Rule> local = readDeviceTags(Queries.db);
        Map<Integer, Action> overrides = readTagActions(Queries.db, identity);
        List<Tag> filtered = new ArrayList<>(rules);
        filtered.removeIf(tag -> deviceAction(local, tag, overrides.getOrDefault(tag.getId(), Action.QUERY))
            != Action.QUERY);
        return filtered;
    }

    private static Map<Integer, Rule> readDeviceTags(SQLiteDatabase database) {
        Map<Integer, Rule> rules = new LinkedHashMap<>();
        try (Cursor rows = Queries.TagTable.openEffectiveBlockingTagCursor(database)) {
            int actionColumn = rows.getColumnIndexOrThrow("blockingAction");
            while (rows.moveToNext()) {
                Tag tag = Queries.TagTable.cursorToTag(rows);
                if (!TagCatalog.isCanonicalName(tag.getName())) continue;
                rules.put(tag.getId(), new Rule(tag, null, Action.fromCode(rows.getInt(actionColumn)), null));
            }
        }
        return rules;
    }

    private static Action deviceAction(Map<Integer, Rule> rules, Tag tag, Action fallback) {
        Rule rule = rules.get(tag.getId());
        return rule != null && rule.tag.getType().equals(tag.getType()) ? rule.deviceAction : fallback;
    }

    static Map<Integer, Action> readTagActions(SQLiteDatabase database, String identity) {
        String query = "SELECT o.idTag, o.action FROM " + OVERRIDES
            + " o JOIN Tags t ON t.idTag = o.idTag AND t.type = o.type WHERE o.identity = ?";
        Map<Integer, Action> result = new HashMap<>();
        try (Cursor rows = database.rawQuery(query, new String[]{identity})) {
            while (rows.moveToNext()) result.put(rows.getInt(0), Action.fromCode(rows.getInt(1)));
        }
        return result;
    }

    static Action deviceTagAction(SQLiteDatabase database, Tag tag) {
        try (Cursor row = database.rawQuery("SELECT blockingAction FROM TagRules WHERE idTag = ? AND type = ? AND status = 1",
            new String[]{Integer.toString(tag.getId()), Byte.toString(tag.getType().getId())})) {
            return row.moveToFirst() ? Action.fromCode(row.getInt(0)) : Action.QUERY;
        }
    }

    static void pruneAccountOverrides(SQLiteDatabase database, String identity) {
        database.delete(OVERRIDES, "identity = ? AND NOT EXISTS (SELECT 1 FROM AccountTagBlacklist b"
            + " JOIN Tags t ON t.idTag = b.idTag WHERE b.idTag = " + OVERRIDES + ".idTag"
            + " AND t.type = " + OVERRIDES + ".type)", new String[]{identity});
    }

    static boolean storeAccountOverride(SQLiteDatabase database, String identity, Tag tag, Action action) {
        if (!Queries.TagTable.isBlackListed(tag)) return false;
        if (action == Action.QUERY) {
            database.delete(OVERRIDES, "identity = ? AND idTag = ?",
                new String[]{identity, Integer.toString(tag.getId())});
            return true;
        }
        ContentValues values = new ContentValues(4);
        values.put("identity", identity);
        values.put("idTag", tag.getId());
        values.put("type", tag.getType().getId());
        values.put("action", action.code);
        return database.replace(OVERRIDES, null, values) != -1;
    }

    @Nullable
    public static String normalizeKeyword(@Nullable String value) {
        if (value == null) return null;
        String keyword = value.trim();
        if (keyword.isEmpty() || keyword.length() > MAX_KEYWORD_LENGTH
            || keyword.codePoints().anyMatch(codePoint -> Character.isISOControl(codePoint)
                || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE))) return null;
        return keyword;
    }

    static boolean storeKeyword(SQLiteDatabase database, @Nullable String previous, String value, Action action) {
        String keyword = normalizeKeyword(value);
        if (keyword == null || action == Action.QUERY) return false;
        String key = keywordKey(keyword);
        if (previous != null) removeKeyword(database, previous);
        if (DatabaseUtils.queryNumEntries(database, KEYWORDS) >= MAX_KEYWORDS) return false;
        if (DatabaseUtils.queryNumEntries(database, KEYWORDS, "keywordKey = ?", new String[]{key}) != 0) return false;
        putKeyword(database, keyword, action);
        return true;
    }

    static void putKeyword(SQLiteDatabase database, String keyword, Action action) {
        ContentValues values = new ContentValues(3);
        values.put("keywordKey", keywordKey(keyword));
        values.put("keyword", keyword);
        values.put("action", action.code);
        database.replaceOrThrow(KEYWORDS, null, values);
    }

    static String keywordKey(String keyword) {
        return keyword.toLowerCase(Locale.ROOT);
    }

    static int removeKeyword(SQLiteDatabase database, String value) {
        return database.delete(KEYWORDS, "keywordKey = ?", new String[]{keywordKey(value)});
    }
}
