package com.theskyc.nreader.async.database;

import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;
import android.util.JsonToken;

import androidx.annotation.Nullable;

import com.theskyc.nreader.utility.JsonStringGuard;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;

/** Integrity metadata for independently versioned locale packs. */
public final class TagTranslationManifest {
    public static final int MAX_BYTES = 32 * 1024;
    private static final int MAX_WIRE_STRING_UNITS = 384;
    private static final int MAX_LOCALES = 128;
    private static final String HOST_LABEL = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?";
    private static final Pattern HTTPS_URL = Pattern.compile(
        "https://((?:" + HOST_LABEL + "\\.)+[A-Za-z](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)"
            + "(?::([1-9][0-9]{0,4}))?(?:[/?#](?:[A-Za-z0-9._~!$&'()*+,;=:@/?#-]|%[0-9A-Fa-f]{2})*)?");
    private static final Pattern UNSAFE_TEXT = Pattern.compile(
        "[\\x00-\\x1f\\x7f-\\x9f\\u061c\\u200e\\u200f\\u2028-\\u202e\\u2066-\\u2069\\ud800-\\udfff]");

    private final Map<String, Pack> packs;

    private TagTranslationManifest(Map<String, Pack> packs) {
        this.packs = Collections.unmodifiableMap(packs);
    }

    public static HttpUrl manifestUrl(String configured) throws IOException {
        return TagFeedFiles.manifestUrl(configured);
    }

    public Map<String, Pack> getPacks() {
        return packs;
    }

    public static TagTranslationManifest parse(byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new IOException("Invalid translation manifest size");
        if (bytes.length >= 3 && bytes[0] == (byte) 0xef && bytes[1] == (byte) 0xbb && bytes[2] == (byte) 0xbf) {
            throw new IOException("Translation manifest must not contain a byte order mark");
        }
        try (JsonReader reader = JsonStringGuard.open(new ByteArrayInputStream(bytes), MAX_WIRE_STRING_UNITS)) {
            Set<String> fields = new HashSet<>();
            int schemaVersion = 0;
            String source = null;
            String kind = null;
            Map<String, Pack> packs = new LinkedHashMap<>();
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if (!fields.add(name)) throw new IOException("Duplicate translation manifest field");
                switch (name) {
                    case "schemaVersion": schemaVersion = TagFeedFiles.positiveInteger(reader); break;
                    case "source": source = TagFeedFiles.string(reader); break;
                    case "kind": kind = TagFeedFiles.string(reader); break;
                    case "packs":
                        reader.beginArray();
                        while (reader.hasNext()) {
                            if (packs.size() == MAX_LOCALES) throw new IOException("Too many translation locales");
                            Pack pack = readPack(reader);
                            if (packs.put(pack.locale, pack) != null) throw new IOException("Duplicate translation locale");
                        }
                        reader.endArray();
                        break;
                    default: throw new IOException("Unknown translation manifest field");
                }
            }
            reader.endObject();
            if (schemaVersion != 2 || !"nreader-translations".equals(source) || !"translations".equals(kind)
                || packs.isEmpty() || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IOException("Unsupported tag translation manifest");
            }
            return new TagTranslationManifest(packs);
        } catch (IllegalStateException | NumberFormatException error) {
            throw new IOException("Invalid tag translation manifest", error);
        }
    }

    private static Pack readPack(JsonReader reader) throws IOException {
        Set<String> fields = new HashSet<>();
        String locale = null;
        int revision = 0;
        int sizeBytes = 0;
        String sha256 = null;
        Attribution attribution = null;
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            if (!fields.add(name)) throw new IOException("Duplicate translation descriptor field");
            switch (name) {
                case "locale": locale = TagFeedFiles.string(reader); break;
                case "revision": revision = TagFeedFiles.positiveInteger(reader); break;
                case "sizeBytes": sizeBytes = TagFeedFiles.positiveInteger(reader); break;
                case "sha256": sha256 = TagFeedFiles.string(reader); break;
                case "attribution": attribution = readAttribution(reader); break;
                default: throw new IOException("Unknown translation descriptor field");
            }
        }
        reader.endObject();
        if (!TagTranslationCatalog.isSupportedLocale(locale) || revision == 0 || sizeBytes == 0
            || sizeBytes > TagTranslationCatalog.MAX_PACK_BYTES || !TagFeedFiles.isSha256(sha256)
            || attribution == null) {
            throw new IOException("Invalid translation descriptor");
        }
        return new Pack(locale, revision, sizeBytes, sha256, attribution);
    }

    private static Attribution readAttribution(JsonReader reader) throws IOException {
        Set<String> fields = new HashSet<>();
        String copyrightHolder = null;
        String workTitle = null;
        String sourceName = null;
        String sourceUrl = null;
        String licenseId = null;
        String licenseName = null;
        String licenseUrl = null;
        String changes = null;
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            if (!fields.add(name)) throw new IOException("Duplicate translation attribution field");
            switch (name) {
                case "copyrightHolder": copyrightHolder = attributionText(reader, name); break;
                case "workTitle": workTitle = attributionText(reader, name); break;
                case "sourceName": sourceName = attributionText(reader, name); break;
                case "sourceUrl": sourceUrl = attributionUrl(reader, name); break;
                case "licenseId": licenseId = attributionText(reader, name); break;
                case "licenseName": licenseName = attributionText(reader, name); break;
                case "licenseUrl": licenseUrl = attributionUrl(reader, name); break;
                case "changes": changes = attributionText(reader, name); break;
                default: throw new IOException("Unknown translation attribution field");
            }
        }
        reader.endObject();
        if (copyrightHolder == null || workTitle == null || sourceName == null || sourceUrl == null
            || licenseId == null || !licenseId.matches("[A-Z0-9][A-Z0-9.-]{1,63}")
            || licenseName == null || licenseUrl == null) {
            throw new IOException("Invalid translation attribution");
        }
        return new Attribution(copyrightHolder, workTitle, sourceName, sourceUrl, licenseId, licenseName,
            licenseUrl, changes);
    }

    private static String attributionText(JsonReader reader, String field) throws IOException {
        String value = TagFeedFiles.string(reader);
        if (value.isEmpty() || value.length() > 256 || value.startsWith(" ") || value.endsWith(" ")
            || UNSAFE_TEXT.matcher(value).find()) {
            throw new IOException("Invalid translation attribution " + field);
        }
        return value;
    }

    private static String attributionUrl(JsonReader reader, String field) throws IOException {
        String value = TagFeedFiles.string(reader);
        Matcher match = HTTPS_URL.matcher(value);
        if (!match.matches() || match.group(1).length() > 253
            || (match.group(2) != null && Integer.parseInt(match.group(2)) > 65535)) {
            throw new IOException("Invalid translation attribution " + field);
        }
        return value;
    }

    public static final class Pack {
        public final String locale;
        public final int revision;
        public final int sizeBytes;
        public final Attribution attribution;
        private final String sha256;

        private Pack(String locale, int revision, int sizeBytes, String sha256, Attribution attribution) {
            this.locale = locale;
            this.revision = revision;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.attribution = attribution;
        }

        public HttpUrl payloadUrl(HttpUrl manifestUrl) throws IOException {
            return manifestUrl(manifestUrl.toString()).resolve(locale + ".json");
        }

        /** The staged file must be app-private and unchanged during verification and import. */
        public boolean apply(SQLiteDatabase database, File staged, BooleanSupplier cancelled) throws IOException {
            return apply(database, staged, TagTranslationCatalog.generationSnapshot(database), cancelled);
        }

        public boolean apply(SQLiteDatabase database, File staged, long generation, BooleanSupplier cancelled) throws IOException {
            if (generation < 0) throw new IllegalArgumentException("Invalid translation generation");
            if (revision <= TagTranslationCatalog.installedRevision(database, locale)) return false;
            try (FileInputStream input = new FileInputStream(staged)) {
                TagFeedFiles.verifyAndRewind(input, sizeBytes, sha256, cancelled);
                return TagTranslationCatalog.apply(database, input, staged.getAbsoluteFile().getParentFile(),
                    locale, revision, generation, cancelled);
            }
        }
    }

    public static final class Attribution {
        public final String copyrightHolder;
        public final String workTitle;
        public final String sourceName;
        public final String sourceUrl;
        public final String licenseId;
        public final String licenseName;
        public final String licenseUrl;
        @Nullable public final String changes;

        private Attribution(String copyrightHolder, String workTitle, String sourceName, String sourceUrl,
                            String licenseId, String licenseName, String licenseUrl, @Nullable String changes) {
            this.copyrightHolder = copyrightHolder;
            this.workTitle = workTitle;
            this.sourceName = sourceName;
            this.sourceUrl = sourceUrl;
            this.licenseId = licenseId;
            this.licenseName = licenseName;
            this.licenseUrl = licenseUrl;
            this.changes = changes;
        }
    }
}
