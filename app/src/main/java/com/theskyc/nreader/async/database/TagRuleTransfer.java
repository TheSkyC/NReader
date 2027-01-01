// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;
import android.util.JsonToken;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagV2;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Portable transfer for device tag rules and title keywords. */
public final class TagRuleTransfer {
    public static final int SCHEMA_VERSION = 2;
    public static final int MAX_RULES = 10_000;
    public static final int MAX_BYTES = 2 * 1024 * 1024;

    public enum Mode { MERGE, REPLACE }

    public static final class Preview {
        public final int total;
        public final int additions;
        public final int updates;
        public final int unchanged;
        public final int conflicts;

        private Preview(int total, int additions, int updates, int unchanged, int conflicts) {
            this.total = total;
            this.additions = additions;
            this.updates = updates;
            this.unchanged = unchanged;
            this.conflicts = conflicts;
        }
    }

    public static final class Result {
        public final int affected;
        public final int additions;
        public final int updates;
        public final int unchanged;

        private Result(int affected, int additions, int updates, int unchanged) {
            this.affected = affected;
            this.additions = additions;
            this.updates = updates;
            this.unchanged = unchanged;
        }
    }

    private static final class Rule {
        final int id;
        final int type;
        final int status;
        final String name;
        final BlockingRules.Action action;

        Rule(int id, int type, int status, String name, BlockingRules.Action action) {
            this.id = id;
            this.type = type;
            this.status = status;
            this.name = name;
            this.action = action;
        }
    }

    private static final class Document {
        final List<Rule> tags = new ArrayList<>();
        List<BlockingKeywordTransfer.Keyword> keywords;
    }

    private TagRuleTransfer() {}

    @NonNull
    public static String exportJson(@NonNull SQLiteDatabase database) throws IOException {
        StringBuilder output = new StringBuilder("{\"schemaVersion\":").append(SCHEMA_VERSION).append(",\"rules\":[");
        boolean ownTransaction = !database.inTransaction();
        if (ownTransaction) database.beginTransactionNonExclusive();
        try (Cursor cursor = database.rawQuery("SELECT r.idTag, r.type, r.status,"
            + " COALESCE(t.name, r.name) AS name, r.blockingAction FROM TagRules r"
            + " LEFT JOIN Tags t ON t.idTag = r.idTag AND t.type = r.type ORDER BY r.idTag", null);
             Cursor keywords = BlockingKeywordTransfer.exportRows(database)) {
            if (cursor.getCount() > MAX_RULES) throw new IOException("Too many tag rules");
            boolean first = true;
            while (cursor.moveToNext()) {
                if (cursor.getInt(0) <= 0 || cursor.getInt(1) <= 0 || cursor.getInt(1) >= TagType.values.length
                    || cursor.getInt(2) < TagStatus.AVOIDED.ordinal()
                    || cursor.getInt(2) > TagStatus.ACCEPTED.ordinal()
                    || !TagCatalog.isPortableLabel(cursor.getString(3))
                    || BlockingRules.Action.fromCode(cursor.getInt(4)) == null
                    || (cursor.getInt(2) == TagStatus.ACCEPTED.ordinal() && cursor.getInt(4) != 0)) {
                    throw new IOException("Invalid stored tag rule");
                }
                if (!first) output.append(',');
                first = false;
                output.append("{\"idTag\":").append(cursor.getInt(0))
                    .append(",\"type\":").append(cursor.getInt(1))
                    .append(",\"status\":").append(cursor.getInt(2))
                    .append(",\"name\":").append(JSONObject.quote(cursor.getString(3)))
                    .append(",\"blockingAction\":").append(cursor.getInt(4))
                    .append('}');
                if (output.length() > MAX_BYTES) throw new IOException("Tag rule export is too large");
            }
            output.append("],\"keywords\":[");
            first = true;
            while (keywords.moveToNext()) {
                if (!first) output.append(',');
                first = false;
                output.append("{\"keyword\":").append(JSONObject.quote(keywords.getString(0)))
                    .append(",\"action\":").append(keywords.getInt(1)).append('}');
            }
            if (ownTransaction) database.setTransactionSuccessful();
        } finally {
            if (ownTransaction) database.endTransaction();
        }
        output.append("]}");
        String json = output.toString();
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IOException("Tag rule export is too large");
        return json;
    }

    @NonNull
    public static Preview preview(@NonNull SQLiteDatabase database, @NonNull InputStream input) throws IOException {
        Document document = readDocument(input);
        int additions = 0;
        int updates = 0;
        int unchanged = 0;
        int conflicts = 0;
        for (Rule rule : document.tags) {
            Existing existing = existing(database, rule.id);
            if (existing.conflictType(rule.type)) {
                conflicts++;
            } else if (!existing.present) {
                additions++;
            } else if (existing.matches(rule)) {
                unchanged++;
            } else {
                updates++;
            }
        }
        for (BlockingKeywordTransfer.Keyword keyword : document.keywords) {
            BlockingKeywordTransfer.Keyword before = BlockingKeywordTransfer.find(database, keyword);
            if (before == null) additions++;
            else if (before.matches(keyword)) unchanged++;
            else updates++;
        }
        return new Preview(document.tags.size() + document.keywords.size(), additions, updates, unchanged, conflicts);
    }

    @NonNull
    public static Result apply(@NonNull SQLiteDatabase database, @NonNull InputStream input,
                               @NonNull Mode mode) throws IOException {
        Document document = readDocument(input);
        long generation = Login.onlineTagsRestoreGeneration();
        if (Login.isRestoringTagData()) throw new IOException("Tag data restore is active");
        Result result;
        database.beginTransactionNonExclusive();
        try {
            if (Login.isRestoringTagData() || generation != Login.onlineTagsRestoreGeneration())
                throw new IOException("Tag data changed during rule import");
            for (Rule rule : document.tags) {
                if (existing(database, rule.id).conflictType(rule.type))
                    throw new IOException("Tag rule identity conflicts with stored metadata");
            }
            if (mode == Mode.REPLACE) {
                database.delete(Queries.TagTable.RULES_TABLE, null, null);
                BlockingKeywordTransfer.clear(database);
            }
            int additions = 0;
            int updates = 0;
            int unchanged = 0;
            for (Rule rule : document.tags) {
                Existing before = existing(database, rule.id);
                Tag tag = new Tag(rule.name, 0, rule.id, TagType.values[rule.type], TagStatus.values()[rule.status]);
                if (!Queries.TagTable.storeRule(tag, TagStatus.values()[rule.status], rule.action))
                    throw new IOException("Unable to store tag rule");
                if (!before.present) additions++;
                else if (before.matches(rule)) unchanged++;
                else updates++;
            }
            for (BlockingKeywordTransfer.Keyword keyword : document.keywords) {
                BlockingKeywordTransfer.Keyword before = BlockingKeywordTransfer.find(database, keyword);
                if (before == null) additions++;
                else if (before.matches(keyword)) unchanged++;
                else updates++;
                BlockingKeywordTransfer.store(database, keyword);
            }
            BlockingKeywordTransfer.checkLimit(database);
            boolean countAvoided = Global.removeAvoidedGalleries();
            String where = countAvoided ? "status = 2 OR (status = 1 AND blockingAction = 0)" : "status = 2";
            try (Cursor count = database.rawQuery("SELECT COUNT(*) FROM TagRules WHERE " + where, null)) {
                if (count.moveToFirst() && count.getInt(0) > TagV2.MAXTAGS)
                    throw new IOException("Imported rules exceed the tag limit");
            }
            database.setTransactionSuccessful();
            result = new Result(additions + updates, additions, updates, unchanged);
        } finally {
            database.endTransaction();
        }
        TagRuleEdits.publishExternalChange();
        return result;
    }

    private static Document readDocument(InputStream input) throws IOException {
        byte[] bytes = readBounded(input);
        Document document = new Document();
        Set<Integer> ids = new HashSet<>();
        try (JsonReader reader = new JsonReader(new InputStreamReader(
            new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
            reader.beginObject();
            int schema = 0;
            boolean rulesSeen = false;
            boolean hasAction = false;
            boolean missingAction = false;
            while (reader.hasNext()) {
                String field = reader.nextName();
                if ("schemaVersion".equals(field)) {
                    if (schema != 0) throw new IOException("Duplicate tag rule schema");
                    schema = readInt(reader);
                    if (schema != 1 && schema != SCHEMA_VERSION) throw new IOException("Unsupported tag rule schema");
                } else if ("rules".equals(field)) {
                    if (rulesSeen) throw new IOException("Duplicate tag rule list");
                    rulesSeen = true;
                    reader.beginArray();
                    while (reader.hasNext()) {
                        if (document.tags.size() >= MAX_RULES) throw new IOException("Too many tag rules");
                        Rule rule = readRule(reader);
                        if (!ids.add(rule.id)) throw new IOException("Duplicate tag rule identity");
                        hasAction |= rule.action != null;
                        missingAction |= rule.action == null;
                        document.tags.add(rule.action == null
                            ? new Rule(rule.id, rule.type, rule.status, rule.name, BlockingRules.Action.QUERY) : rule);
                    }
                    reader.endArray();
                } else if ("keywords".equals(field) && document.keywords == null) {
                    document.keywords = BlockingKeywordTransfer.readRows(reader);
                } else {
                    throw new IOException("Unknown tag rule field");
                }
            }
            reader.endObject();
            if (schema == 0 || !rulesSeen || reader.peek() != JsonToken.END_DOCUMENT
                || (schema == 1 && (document.keywords != null || hasAction))
                || (schema == SCHEMA_VERSION && (document.keywords == null || missingAction))) {
                throw new IOException("Incomplete tag rule document");
            }
        } catch (NumberFormatException | IllegalStateException error) {
            throw new IOException("Invalid tag rule document", error);
        }
        if (document.keywords == null) document.keywords = java.util.Collections.emptyList();
        return document;
    }

    private static Rule readRule(JsonReader reader) throws IOException {
        int id = -1;
        int type = -1;
        int status = -1;
        String name = null;
        BlockingRules.Action action = null;
        Set<String> fields = new HashSet<>();
        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            if (!fields.add(field)) throw new IOException("Duplicate tag rule field");
            switch (field) {
                case "idTag": id = readInt(reader); break;
                case "type": type = readInt(reader); break;
                case "status": status = readInt(reader); break;
                case "blockingAction":
                    action = BlockingRules.Action.fromCode(readInt(reader));
                    if (action == null) throw new IOException("Invalid tag blocking action");
                    break;
                case "name":
                    if (reader.peek() != JsonToken.STRING) throw new IOException("Invalid tag rule name");
                    name = reader.nextString();
                    break;
                default: throw new IOException("Unknown tag rule field");
            }
        }
        reader.endObject();
        if (id <= 0 || type <= 0 || type >= TagType.values.length
            || status < TagStatus.AVOIDED.ordinal() || status > TagStatus.ACCEPTED.ordinal()
            || name == null || !TagCatalog.isPortableLabel(name)
            || (status == TagStatus.ACCEPTED.ordinal() && action != null && action != BlockingRules.Action.QUERY)) {
            throw new IOException("Invalid tag rule row");
        }
        return new Rule(id, type, status, name, action);
    }

    private static int readInt(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.NUMBER) throw new IOException("Expected tag rule integer");
        String value = reader.nextString();
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            throw new IOException("Invalid tag rule integer", error);
        }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > MAX_BYTES) throw new IOException("Tag rule document is too large");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static Existing existing(SQLiteDatabase database, int id) {
        try (Cursor row = database.rawQuery("SELECT type, status, blockingAction FROM TagRules WHERE idTag = ?",
            new String[]{Integer.toString(id)})) {
            if (!row.moveToFirst()) {
                try (Cursor catalog = database.rawQuery("SELECT type FROM Tags WHERE idTag = ?",
                    new String[]{Integer.toString(id)})) {
                    if (catalog.moveToFirst())
                        return new Existing(false, true, catalog.getInt(0), TagStatus.DEFAULT.ordinal(), 0);
                }
                return new Existing(false, false, -1, TagStatus.DEFAULT.ordinal(), 0);
            }
            return new Existing(true, true, row.getInt(0), row.getInt(1), row.getInt(2));
        }
    }

    private static final class Existing {
        final boolean present;
        final boolean known;
        final int type;
        final int status;
        final int action;

        Existing(boolean present, boolean known, int type, int status, int action) {
            this.present = present;
            this.known = known;
            this.type = type;
            this.status = status;
            this.action = action;
        }

        boolean matches(Rule rule) {
            return status == rule.status && action == rule.action.code;
        }

        boolean conflictType(int incomingType) {
            return known && type != incomingType;
        }
    }
}
