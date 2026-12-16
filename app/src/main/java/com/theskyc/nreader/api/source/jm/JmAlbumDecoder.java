// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.ReadingUnit;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitAccess;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Collections;

/** Validates a decrypted JM album payload before exposing its work and reading units. */
public final class JmAlbumDecoder {
    private static final int MAX_CHAPTERS = 2000;

    private JmAlbumDecoder() { }

    @NonNull
    public static JmAlbumDetail decode(@NonNull JSONObject payload, @NonNull String expectedWorkId) {
        String workId = id(payload.opt("id"));
        if (!workId.equals(expectedWorkId)) throw malformed();
        String title = text(payload, "name");
        if (title.trim().isEmpty()) throw malformed();

        String seriesId = id(payload.opt("series_id"));
        JSONArray chapters = array(payload, "series");
        if (chapters.length() > MAX_CHAPTERS) throw malformed();
        WorkKey workKey = new WorkKey(SourceId.JMCOMIC, workId);
        DirectorySnapshot directory = directory(workKey, workId, seriesId, chapters);

        return new JmAlbumDetail(workKey, title,
            optionalCount(payload, "total_views"),
            optionalCount(payload, "likes"),
            optionalCount(payload, "comment_total"),
            optionalText(payload.opt("description")),
            optionalStrings(payload, "author"),
            optionalStrings(payload, "tags"),
            directory);
    }

    private static DirectorySnapshot directory(WorkKey workKey, String workId, String seriesId,
                                               JSONArray rows) {
        if (rows.length() == 0) {
            if (!"0".equals(seriesId)) throw malformed();
            ReadingUnit standalone = new ReadingUnit(UnitKey.nativeUnit(workKey, workId),
                ReadingUnit.Kind.PAGE_SET, null, 0L, UnitAccess.UNKNOWN, null);
            return new DirectorySnapshot(workKey, DirectorySnapshot.Coverage.COMPLETE,
                DirectorySnapshot.WorkShape.STANDALONE, java.util.Collections.singletonList(standalone));
        }

        List<ChapterRow> decoded = new ArrayList<>(rows.length());
        Set<String> ids = new HashSet<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) throw malformed();
            String chapterId = id(row.opt("id"));
            if (!ids.add(chapterId)) throw malformed();
            long sort = integerText(row.opt("sort"));
            String name = optionalText(row.opt("name"));
            decoded.add(new ChapterRow(chapterId, name, sort, index));
        }
        decoded.sort(Comparator.comparingLong((ChapterRow row) -> row.sort)
            .thenComparingInt(row -> row.encounterOrder));

        List<ReadingUnit> units = new ArrayList<>(decoded.size());
        for (ChapterRow row : decoded) {
            units.add(new ReadingUnit(UnitKey.nativeUnit(workKey, row.id), ReadingUnit.Kind.CHAPTER,
                row.name, row.sort, UnitAccess.UNKNOWN, null));
        }
        return new DirectorySnapshot(workKey, DirectorySnapshot.Coverage.COMPLETE,
            DirectorySnapshot.WorkShape.SERIALIZED, units);
    }

    private static Long optionalCount(JSONObject payload, String field) {
        if (!payload.has(field) || payload.isNull(field)) return null;
        Object value = payload.opt(field);
        if (value instanceof String && ((String) value).matches("[0-9]{1,18}")) {
            return Long.parseLong((String) value);
        }
        if (value instanceof Integer || value instanceof Long) {
            long count = ((Number) value).longValue();
            if (count >= 0) return count;
        }
        if (value instanceof Number) {
            double count = ((Number) value).doubleValue();
            if (count >= 0 && count <= Long.MAX_VALUE && count == Math.rint(count)) return (long) count;
        }
        throw malformed();
    }

    private static String id(Object value) {
        String id;
        if (value instanceof String) id = (String) value;
        else if (value instanceof Integer || value instanceof Long) id = value.toString();
        else throw malformed();
        if (!id.matches("[0-9]{1,64}")) throw malformed();
        return id;
    }

    static String validatedId(Object value) {
        return id(value);
    }

    private static long integerText(Object value) {
        if (!(value instanceof String) || !((String) value).matches("-?[0-9]{1,18}")) throw malformed();
        try {
            return Long.parseLong((String) value);
        } catch (NumberFormatException ignored) {
            throw malformed();
        }
    }

    private static String optionalText(Object value) {
        if (value == null || value == JSONObject.NULL) return null;
        if (!(value instanceof String)) throw malformed();
        String text = ((String) value).trim();
        if (text.length() > 12000) throw malformed();
        return text.isEmpty() ? null : text;
    }

    private static List<String> optionalStrings(JSONObject payload, String field) {
        if (!payload.has(field) || payload.isNull(field)) return Collections.emptyList();
        JSONArray values = payload.optJSONArray(field);
        if (values == null || values.length() > 512) throw malformed();
        List<String> result = new ArrayList<>(values.length());
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < values.length(); index++) {
            Object value = values.opt(index);
            if (!(value instanceof String)) throw malformed();
            String text = ((String) value).trim();
            if (text.length() > 512) throw malformed();
            if (!text.isEmpty() && seen.add(text)) result.add(text);
        }
        return result;
    }

    private static String text(JSONObject payload, String field) {
        Object value = payload.opt(field);
        if (!(value instanceof String)) throw malformed();
        return (String) value;
    }

    private static JSONArray array(JSONObject payload, String field) {
        JSONArray value = payload.optJSONArray(field);
        if (value == null) throw malformed();
        return value;
    }

    private static IllegalArgumentException malformed() {
        return new IllegalArgumentException("Malformed JM album response");
    }

    private static final class ChapterRow {
        final String id;
        final String name;
        final long sort;
        final int encounterOrder;

        ChapterRow(String id, String name, long sort, int encounterOrder) {
            this.id = id;
            this.name = name;
            this.sort = sort;
            this.encounterOrder = encounterOrder;
        }
    }
}
