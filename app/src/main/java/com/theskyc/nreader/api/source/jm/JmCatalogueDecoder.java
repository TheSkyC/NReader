// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import android.net.Uri;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePage;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.api.source.WorkKey;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import okhttp3.HttpUrl;

/** Validates a decrypted JM catalogue/search payload before it reaches shared cards. */
public final class JmCatalogueDecoder {
    private static final int PAGE_SIZE = 80;
    private static final int MAX_PAGE = 100_000;
    private static final long MAX_TOTAL = 10_000_000L;

    private JmCatalogueDecoder() { }

    @NonNull
    public static JmCataloguePage decode(@NonNull JSONObject payload, int page,
                                         @NonNull HttpUrl imageOrigin) {
        if (page < 1 || page > MAX_PAGE || !validOrigin(imageOrigin)) throw malformed();
        long total = requiredCount(payload.opt("total"));
        if (total > MAX_TOTAL) throw malformed();
        JSONArray rows = payload.optJSONArray("content");
        if (rows == null || rows.length() > PAGE_SIZE) throw malformed();

        WorkKey redirect = null;
        if (payload.has("redirect_aid")) {
            redirect = new WorkKey(SourceId.JMCOMIC, JmAlbumDecoder.validatedId(payload.opt("redirect_aid")));
            if (rows.length() != 0 || total != 1) throw malformed();
        }

        List<SourceWorkSummary> works = new ArrayList<>(rows.length());
        Set<String> ids = new HashSet<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) throw malformed();
            String id = JmAlbumDecoder.validatedId(row.opt("id"));
            if (!ids.add(id)) throw malformed();
            String title = displayText(requiredText(row.opt("name")));
            if (title.trim().isEmpty()) throw malformed();
            String author = optionalText(row.opt("author"));
            Uri cover = coverUri(id, imageOrigin);
            works.add(new SourceWorkSummary(new WorkKey(SourceId.JMCOMIC, id), title, author, cover));
        }

        String continuation = null;
        long consumed = (long) page * PAGE_SIZE;
        if (!works.isEmpty() && redirect == null && consumed < total) continuation = Integer.toString(page + 1);
        return new JmCataloguePage(new SourcePage<>(works, continuation, total), redirect);
    }

    @NonNull
    static Uri coverUri(@NonNull String nativeWorkId, @NonNull HttpUrl imageOrigin) {
        String id = JmAlbumDecoder.validatedId(nativeWorkId);
        if (!validOrigin(imageOrigin)) throw malformed();
        return Uri.parse(imageOrigin.newBuilder().addPathSegments("media/albums")
            .addPathSegment(id + "_3x4.jpg").build().toString());
    }

    private static boolean validOrigin(HttpUrl origin) {
        return origin.isHttps() && origin.encodedPath().equals("/") && origin.query() == null
            && origin.fragment() == null && origin.username().isEmpty() && origin.password().isEmpty();
    }

    private static long requiredCount(Object value) {
        if (value instanceof Integer || value instanceof Long) {
            long result = ((Number) value).longValue();
            if (result >= 0) return result;
        }
        if (value instanceof String && ((String) value).matches("[0-9]{1,18}")) {
            return Long.parseLong((String) value);
        }
        throw malformed();
    }

    private static String requiredText(Object value) {
        if (!(value instanceof String)) throw malformed();
        return (String) value;
    }

    private static String displayText(String value) {
        StringBuilder normalized = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            normalized.append(Character.isISOControl(character) ? ' ' : character);
        }
        return normalized.toString().trim();
    }

    private static String optionalText(Object value) {
        if (value == null || value == JSONObject.NULL) return null;
        if (!(value instanceof String)) throw malformed();
        String result = ((String) value).trim();
        return result.isEmpty() ? null : result;
    }

    private static IllegalArgumentException malformed() {
        return new IllegalArgumentException("Malformed JM catalogue response");
    }
}
