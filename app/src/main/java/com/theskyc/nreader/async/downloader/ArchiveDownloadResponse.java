// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import okhttp3.HttpUrl;

/** Parses an archive response; the resulting URL still requires transport authorization. */
final class ArchiveDownloadResponse {
    private static final int MAX_RESPONSE_BYTES = 16 * 1024;
    private static final long MAX_LIFETIME_SECONDS = 7L * 24 * 60 * 60;

    final HttpUrl url;
    final long expiresAtSeconds;

    private ArchiveDownloadResponse(HttpUrl url, long expiresAtSeconds) {
        this.url = url;
        this.expiresAtSeconds = expiresAtSeconds;
    }

    static ArchiveDownloadResponse read(InputStream input, long nowSeconds) throws IOException {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > MAX_RESPONSE_BYTES - bytes.size()) throw invalid();
                bytes.write(buffer, 0, count);
            }
            try (JsonReader reader = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(bytes.toByteArray()), StandardCharsets.UTF_8.newDecoder()))) {
                reader.setLenient(false);
                reader.beginObject();
                String rawUrl = null;
                Long expiry = null;
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if ("url".equals(name)) {
                        if (rawUrl != null || reader.peek() != JsonToken.STRING) throw invalid();
                        rawUrl = reader.nextString();
                    } else if ("expires_at".equals(name)) {
                        if (expiry != null || reader.peek() != JsonToken.NUMBER) throw invalid();
                        String value = reader.nextString();
                        if (!value.matches("[1-9][0-9]{0,18}")) throw invalid();
                        expiry = Long.parseLong(value);
                    } else reader.skipValue();
                }
                reader.endObject();
                if (reader.peek() != JsonToken.END_DOCUMENT || rawUrl == null || expiry == null
                    || nowSeconds < 0 || expiry <= nowSeconds || expiry - nowSeconds > MAX_LIFETIME_SECONDS)
                    throw invalid();
                HttpUrl url = HttpUrl.parse(rawUrl);
                if (url == null || !"https".equals(url.scheme()) || url.port() != 443
                    || !url.username().isEmpty() || !url.password().isEmpty() || url.fragment() != null)
                    throw invalid();
                return new ArchiveDownloadResponse(url, expiry);
            }
        } catch (IOException | RuntimeException error) {
            // Parser and I/O errors can contain the signed URL; do not retain their messages or causes.
            throw invalid();
        }
    }

    static IOException describeError(InputStream input, int statusCode) {
        if (input == null) return new IOException("Archive request failed with HTTP " + statusCode);
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > MAX_RESPONSE_BYTES - bytes.size()) return new IOException("Archive request failed with HTTP " + statusCode);
                bytes.write(buffer, 0, count);
            }
            try (JsonReader reader = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(bytes.toByteArray()), StandardCharsets.UTF_8.newDecoder()))) {
                reader.setLenient(false);
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if ("error".equals(name) && reader.peek() == JsonToken.STRING) {
                        String error = reader.nextString();
                        if (!error.isEmpty()) return new IOException("Archive request rejected: " + sanitizeError(error));
                    } else reader.skipValue();
                }
                reader.endObject();
            }
        } catch (IOException | RuntimeException ignored) {
            return new IOException("Archive request failed with HTTP " + statusCode);
        }
        return new IOException("Archive request failed with HTTP " + statusCode);
    }

    private static String sanitizeError(String error) {
        String sanitized = error.replaceAll("(?i)https?://\\S+", "[url]")
            .replaceAll("[\\r\\n\\t]", " ").trim();
        return sanitized.length() > 240 ? sanitized.substring(0, 240) : sanitized;
    }

    private static IOException invalid() {
        return new IOException("Invalid archive download response");
    }
}
