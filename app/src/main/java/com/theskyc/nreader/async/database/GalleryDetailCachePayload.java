// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/** Bounds and selects the fields needed to reconstruct an online gallery detail. */
final class GalleryDetailCachePayload {
    static final int SCHEMA_VERSION = 1;
    static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_INPUT_CHARS = 4 * 1024 * 1024;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_PAGES = 10000;
    private static final int MAX_TAGS = 256;
    private static final int MAX_TITLE_LENGTH = 8192;
    private static final int MAX_TAG_LENGTH = 256;

    private GalleryDetailCachePayload() {}

    @Nullable
    static String create(@Nullable String response, int expectedId) {
        if (response == null || response.length() > MAX_INPUT_CHARS || expectedId <= 0
            || !withinDepthLimit(response)) return null;
        try {
            JSONObject source = new JSONObject(response);
            int id = integer(source.opt("id"), 1, Integer.MAX_VALUE);
            int mediaId = mediaId(source.opt("media_id"));
            int count = integer(source.opt("num_pages"), 1, MAX_PAGES);
            JSONArray pages = source.optJSONArray("pages");
            JSONObject title = source.optJSONObject("title");
            JSONArray tags = source.optJSONArray("tags");
            if (id != expectedId || mediaId <= 0 || count <= 0 || pages == null || pages.length() != count
                || title == null || tags == null || tags.length() > MAX_TAGS) return null;

            JSONObject result = new JSONObject();
            result.put("id", id);
            result.put("media_id", mediaId);
            result.put("num_pages", count);
            int favorites = optionalInteger(source.opt("num_favorites"), 0, Integer.MAX_VALUE);
            long upload = optionalLong(source.opt("upload_date"), 0, Long.MAX_VALUE / 1000);
            if (favorites < 0 || upload < 0) return null;
            result.put("num_favorites", favorites);
            result.put("upload_date", upload);
            JSONObject safeTitle = new JSONObject();
            for (String field : new String[]{"english", "japanese", "pretty"}) {
                Object value = title.opt(field);
                if (value == null || value == JSONObject.NULL) continue;
                if (!(value instanceof String) || ((String) value).length() > MAX_TITLE_LENGTH) return null;
                safeTitle.put(field, value);
            }
            result.put("title", safeTitle);
            JSONObject cover = image(source.optJSONObject("cover"), mediaId);
            JSONObject thumbnail = image(source.optJSONObject("thumbnail"), mediaId);
            if (cover == null || thumbnail == null) return null;
            result.put("cover", cover);
            result.put("thumbnail", thumbnail);
            JSONArray safePages = new JSONArray();
            for (int index = 0; index < count; index++) {
                JSONObject page = image(pages.optJSONObject(index), mediaId);
                if (page == null) return null;
                safePages.put(page);
            }
            result.put("pages", safePages);
            JSONArray safeTags = new JSONArray();
            for (int index = 0; index < tags.length(); index++) {
                JSONObject tag = tags.optJSONObject(index);
                if (tag == null) return null;
                int tagId = integer(tag.opt("id"), 1, Integer.MAX_VALUE);
                int tagCount = optionalInteger(tag.opt("count"), 0, Integer.MAX_VALUE);
                Object name = tag.opt("name"), type = tag.opt("type");
                if (tagId <= 0 || tagCount < 0 || !(name instanceof String) || !(type instanceof String)
                    || ((String) name).length() > MAX_TAG_LENGTH || ((String) type).length() > MAX_TAG_LENGTH)
                    return null;
                JSONObject safeTag = new JSONObject();
                safeTag.put("id", tagId);
                safeTag.put("count", tagCount);
                safeTag.put("name", name);
                safeTag.put("type", type);
                safeTags.put(safeTag);
            }
            result.put("tags", safeTags);
            String payload = result.toString();
            return payload.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES ? payload : null;
        } catch (JSONException | RuntimeException error) {
            return null;
        }
    }

    @Nullable
    private static JSONObject image(@Nullable JSONObject source, int mediaId) throws JSONException {
        if (source == null) return null;
        Object path = source.opt("path"), thumbnail = source.opt("thumbnail");
        if (!(path instanceof String) || !validPath((String) path, mediaId)) return null;
        if (thumbnail != null && thumbnail != JSONObject.NULL
            && (!(thumbnail instanceof String) || !validPath((String) thumbnail, mediaId))) return null;
        int width = optionalInteger(source.opt("width"), 0, 1000000);
        int height = optionalInteger(source.opt("height"), 0, 1000000);
        if (width < 0 || height < 0) return null;
        JSONObject result = new JSONObject();
        result.put("path", path);
        if (thumbnail instanceof String) result.put("thumbnail", thumbnail);
        result.put("width", width);
        result.put("height", height);
        return result;
    }

    private static boolean validPath(String path, int mediaId) {
        String prefix = "galleries/" + mediaId + "/";
        if (!path.startsWith(prefix) || path.length() <= prefix.length() || path.length() > 256) return false;
        String name = path.substring(prefix.length());
        return !name.equals(".") && !name.equals("..") && name.matches("[A-Za-z0-9._-]+");
    }

    private static boolean withinDepthLimit(String json) {
        int depth = 0;
        boolean quoted = false, escaped = false;
        for (int index = 0; index < json.length(); index++) {
            char character = json.charAt(index);
            if (quoted) {
                if (escaped) escaped = false;
                else if (character == '\\') escaped = true;
                else if (character == '"') quoted = false;
            } else if (character == '"') quoted = true;
            else if (character == '{' || character == '[') {
                if (++depth > MAX_DEPTH) return false;
            } else if (character == '}' || character == ']') {
                if (--depth < 0) return false;
            }
        }
        return !quoted && depth == 0;
    }

    private static int mediaId(@Nullable Object value) {
        if (value instanceof String) {
            try {
                return Integer.parseInt((String) value);
            } catch (NumberFormatException error) {
                return -1;
            }
        }
        return integer(value, 1, Integer.MAX_VALUE);
    }

    private static int optionalInteger(@Nullable Object value, int min, int max) {
        return value == null || value == JSONObject.NULL ? min : integer(value, min, max);
    }

    private static int integer(@Nullable Object value, int min, int max) {
        if (value == null || value == JSONObject.NULL) return -1;
        long number = optionalLong(value, min, max);
        return number < min ? -1 : (int) number;
    }

    private static long optionalLong(@Nullable Object value, long min, long max) {
        if (value == null || value == JSONObject.NULL) return min;
        if (!(value instanceof Integer) && !(value instanceof Long)) return -1;
        long number = ((Number) value).longValue();
        return number >= min && number <= max ? number : -1;
    }
}
