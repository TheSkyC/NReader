// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;

/** Extracts a bounded, validated page plan from JM's chapter template response. */
public final class JmChapterTemplateParser {
    private static final int MAX_TEMPLATE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_PAGES = 5000;
    private static final Pattern SAFE_IMAGE_NAME = Pattern.compile(
        "[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*\\.(?i:jpg|jpeg|png|webp|gif)");
    private static final Pattern SAFE_CACHE_SUFFIX = Pattern.compile("(?:\\?[A-Za-z0-9_.~%&=+-]*)?");
    private static final Pattern TRUSTED_IMAGE_HOST = Pattern.compile(
        "cdn-msp[0-9]*\\.(?:jmapiproxy[0-9]+\\.cc|jmdanjonproxy\\.(?:xyz|vip))",
        Pattern.CASE_INSENSITIVE);

    private JmChapterTemplateParser() { }

    @NonNull
    public static JmChapterAccessPlan parse(@NonNull String html, @NonNull String expectedWorkId,
                                            @NonNull String expectedPhotoId) {
        if (html.length() > MAX_TEMPLATE_BYTES || html.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
            > MAX_TEMPLATE_BYTES) throw malformed("template size");
        String workId = JmAlbumDecoder.validatedId(expectedWorkId);
        String photoId = JmAlbumDecoder.validatedId(expectedPhotoId);
        JSONObject result = assignedObject(html, "result");
        JSONObject config = assignedObject(html, "config");
        JSONArray images = result.optJSONArray("images");
        if (images == null || images.length() == 0 || images.length() > MAX_PAGES) throw malformed("result.images");

        String chapterId = JmAlbumDecoder.validatedId(config.opt("jmid"));
        String albumId = JmAlbumDecoder.validatedId(assignedInteger(html, "aid"));
        int scrambleId = assignedInteger(html, "scramble_id");
        String cacheSuffix = requiredString(config, "cache");
        if (!chapterId.equals(photoId) || !albumId.equals(workId)
            || !SAFE_CACHE_SUFFIX.matcher(cacheSuffix).matches()) throw malformed("chapter identity or cache suffix");
        JSONObject imageSettings = new JSONObject();
        try {
            imageSettings.put("img_host", requiredString(config, "imghost"));
        } catch (org.json.JSONException error) {
            throw malformed("config.imghost");
        }
        final HttpUrl imageOrigin;
        try {
            imageOrigin = JmDomainResolver.parseImageOrigin(imageSettings);
        } catch (JmProtocolException error) {
            throw malformed("config.imghost URL");
        }
        if (!TRUSTED_IMAGE_HOST.matcher(imageOrigin.host()).matches()) {
            throw malformed("config.imghost domain " + imageOrigin.host());
        }

        List<String> filenames = new ArrayList<>(images.length());
        Set<String> uniqueFilenames = new HashSet<>();
        for (int index = 0; index < images.length(); index++) {
            Object value = images.opt(index);
            if (value == null || value == JSONObject.NULL) continue;
            if (!(value instanceof String)) throw malformed("result.images entry type "
                + (value == null ? "null" : value.getClass().getSimpleName()));
            String filename = (String) value;
            if (filename.trim().isEmpty()) continue;
            if (!SAFE_IMAGE_NAME.matcher(filename).matches() || !uniqueFilenames.add(filename)) {
                throw malformed("result.images filename");
            }
            filenames.add(filename);
        }
        if (filenames.isEmpty()) throw malformed("result.images filenames");
        JmChapterManifest manifest = JmChapterDecoder.fromFilenames(workId, photoId, filenames);
        return new JmChapterAccessPlan(manifest, imageOrigin, cacheSuffix, scrambleId);
    }

    private static JSONObject assignedObject(String html, String variable) {
        Matcher matcher = Pattern.compile("(?:^|[^\\w$])(?:const|let|var)\\s+" + variable + "\\b\\s*=")
            .matcher(html);
        if (!matcher.find()) throw malformed(variable + " assignment");
        int start = html.indexOf('{', matcher.end());
        if (start < 0) throw malformed(variable + " object");
        int depth = 0;
        char quote = 0;
        boolean escaped = false;
        for (int index = start; index < html.length(); index++) {
            char current = html.charAt(index);
            if (quote != 0) {
                if (escaped) escaped = false;
                else if (current == '\\') escaped = true;
                else if (current == quote) quote = 0;
            } else if (current == '"' || current == '\'') {
                quote = current;
            } else if (current == '{') {
                depth++;
            } else if (current == '}' && --depth == 0) {
                try {
                    return new JSONObject(html.substring(start, index + 1));
                } catch (org.json.JSONException error) {
                    throw malformed(variable + " object syntax");
                }
            }
        }
        throw malformed(variable + " object termination");
    }

    private static int assignedInteger(String html, String variable) {
        Matcher matcher = Pattern.compile("(?:^|[^\\w$])(?:const|let|var)\\s+" + variable
            + "\\b\\s*=\\s*([0-9]{1,10})\\s*;?").matcher(html);
        if (!matcher.find()) throw malformed(variable + " assignment");
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException error) {
            throw malformed(variable + " integer");
        }
    }

    private static String requiredString(JSONObject object, String name) {
        Object value = object.opt(name);
        if (!(value instanceof String)) throw malformed("config." + name);
        return (String) value;
    }

    private static IllegalArgumentException malformed(String field) {
        return new IllegalArgumentException("Malformed JM chapter template: " + field);
    }
}
