// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Validates JM parent membership and ordered image filenames for a requested photo. */
public final class JmChapterDecoder {
    private static final int MAX_CHAPTERS = 2000;
    private static final int MAX_PAGES = 5000;
    private static final Pattern SAFE_IMAGE_NAME = Pattern.compile(
        "[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*\\.(?i:jpg|jpeg|png|webp|gif)");

    private JmChapterDecoder() { }

    @NonNull
    public static JmChapterManifest decode(@NonNull JSONObject payload,
                                           @NonNull String expectedWorkId,
                                           @NonNull String expectedPhotoId) {
        String photoId = JmAlbumDecoder.validatedId(payload.opt("id"));
        String workId = JmAlbumDecoder.validatedId(expectedWorkId);
        String expectedId = JmAlbumDecoder.validatedId(expectedPhotoId);
        if (!photoId.equals(expectedId)) throw malformed();

        String parentId = JmAlbumDecoder.validatedId(payload.opt("series_id"));
        JSONArray series = payload.optJSONArray("series");
        if (series == null || series.length() > MAX_CHAPTERS) throw malformed();
        if ("0".equals(parentId)) {
            if (!photoId.equals(workId) || series.length() != 0) throw malformed();
        } else {
            if (!parentId.equals(workId) || !containsPhoto(series, photoId)) throw malformed();
        }

        JSONArray images = payload.optJSONArray("images");
        if (images == null || images.length() == 0 || images.length() > MAX_PAGES) throw malformed();
        List<String> filenames = new ArrayList<>(images.length());
        for (int index = 0; index < images.length(); index++) {
            Object value = images.opt(index);
            if (!(value instanceof String)) throw malformed();
            filenames.add((String) value);
        }
        return fromFilenames(workId, photoId, filenames);
    }

    static JmChapterManifest fromFilenames(String workId, String photoId, List<String> filenames) {
        if (filenames.isEmpty() || filenames.size() > MAX_PAGES) throw malformed();
        WorkKey workKey = new WorkKey(SourceId.JMCOMIC, workId);
        UnitKey unitKey = UnitKey.nativeUnit(workKey, photoId);
        List<PageReference> pages = new ArrayList<>(filenames.size());
        Set<String> uniqueFilenames = new HashSet<>();
        for (int index = 0; index < filenames.size(); index++) {
            String filename = filenames.get(index);
            if (!SAFE_IMAGE_NAME.matcher(filename).matches() || !uniqueFilenames.add(filename)) throw malformed();
            pages.add(new PageReference(index + 1L, filename));
        }
        SourcePageManifest manifest = new SourcePageManifest(unitKey, SourcePageManifest.Coverage.COMPLETE, pages);
        return new JmChapterManifest(unitKey, manifest);
    }

    private static boolean containsPhoto(JSONArray rows, String photoId) {
        Set<String> ids = new HashSet<>();
        boolean found = false;
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) throw malformed();
            String id = JmAlbumDecoder.validatedId(row.opt("id"));
            if (!ids.add(id)) throw malformed();
            found |= photoId.equals(id);
        }
        return found;
    }

    private static IllegalArgumentException malformed() {
        return new IllegalArgumentException("Malformed JM chapter response");
    }
}
