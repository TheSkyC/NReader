// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database.export;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.util.JsonReader;
import android.util.JsonToken;

import androidx.annotation.NonNull;

import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.utility.JsonStringGuard;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.async.database.SearchPlanStore;
import com.theskyc.nreader.async.database.TagViewStore;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import org.json.JSONException;
import org.json.JSONObject;

public class Importer {
    private static final long SNAPSHOT_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000;
    private static final String SNAPSHOT_NAME = "last-restore-snapshot.zip";
    private static final String LEGACY_SNAPSHOT_NAME = "last-restore-snapshot.json";
    private static final String PREVIOUS_SNAPSHOT_NAME = "previous-restore-snapshot.json";
    private static final String SETTINGS_SNAPSHOT_NAME = "last-restore-settings.json";
    private static final String TAGS_SNAPSHOT_NAME = "last-restore-tags.json";
    private static final String PREVIOUS_SETTINGS_SNAPSHOT_NAME = "previous-restore-settings.json";
    private static final String PREVIOUS_TAGS_SNAPSHOT_NAME = "previous-restore-tags.json";
    private static final String SNAPSHOT_META_NAME = "last-restore-snapshot.json.meta";
    private static SharedPreferences.Editor importSharedPreferences(Context context, String sharedName, InputStream stream) throws IOException {
        return importSharedPreferences(context, sharedName, stream, false);
    }

    private static SharedPreferences.Editor importSharedPreferences(Context context, String sharedName, InputStream stream, boolean replace) throws IOException {
        JsonReader reader = new JsonReader(new InputStreamReader(stream));
        if (sharedName.contains("/")) {
            String[] names = sharedName.split("/");
            sharedName = names[names.length - 1];
        }
        SharedPreferences.Editor editor = context.getSharedPreferences(sharedName, 0).edit();
        if (replace) editor.clear();
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            reader.beginObject();
            Exporter.SharedType type = Exporter.SharedType.valueOf(reader.nextName());
            switch (type) {
                case STRING:
                    editor.putString(name, reader.nextString());
                    break;
                case INT:
                    editor.putInt(name, reader.nextInt());
                    break;
                case FLOAT:
                    editor.putFloat(name, (float) reader.nextDouble());
                    break;
                case LONG:
                    editor.putLong(name, reader.nextLong());
                    break;
                case BOOLEAN:
                    editor.putBoolean(name, reader.nextBoolean());
                    break;
                case STRING_SET:
                    Set<String> strings = new HashSet<>();
                    reader.beginArray();
                    while (reader.hasNext())
                        strings.add(reader.nextString());
                    reader.endArray();
                    editor.putStringSet(name, strings);
                    break;
            }
            reader.endObject();
        }
        reader.endObject();
        if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing backup preference data");
        return editor;
    }

    static void importDB(InputStream stream) throws IOException {
        com.theskyc.nreader.settings.Login.beginOnlineTagsRestore();
        try {
            DownloadTaskStore.restore(null, () -> ReadingProgress.restore(() -> {
                importDBLocked(stream, 0);
                Queries.StatusTable.initStatuses();
                com.theskyc.nreader.async.database.GalleryStateRepository.invalidate();
            }));
        } finally {
            com.theskyc.nreader.settings.Login.endOnlineTagsRestore();
        }
    }

    static void importDBLocked(InputStream stream, int formatVersion) throws IOException {
        SQLiteDatabase db = Database.getDatabase();
        if (db == null)
            throw new IOException("Can't import Database, don't have database connection yet");
        db.beginTransaction();
        try (JsonReader reader = JsonStringGuard.open(stream, BackupArchive.MAX_DATABASE_BYTES)) {
            try (Cursor pending = db.rawQuery("SELECT 1 FROM DownloadTasks WHERE download_mode='ARCHIVE_ZIP'"
                + " OR archive_state!='NONE' OR archive_attempt_id IS NOT NULL OR archive_binding IS NOT NULL LIMIT 1", null)) {
                if (pending.moveToFirst()) throw new IOException("Archive tasks cannot be replaced yet");
            }
            reader.beginObject();
            db.delete(Queries.ReadingProgressTable.TABLE_NAME, null, null);
            db.delete(DownloadTaskStore.TABLE_NAME, null, null);
            db.delete(SearchPlanStore.TABLE_NAME, null, null);
            db.delete(TagViewStore.TABLE_NAME, null, null);
            Set<String> seenTables = new HashSet<>();
            while (reader.hasNext()) {
                String tableName = reader.nextName();
                boolean tagSection = BackupTags.isTagSection(tableName);
                boolean legacyReadingProgress = tableName.equals(Queries.ReadingProgressTable.LEGACY_TABLE_NAME)
                    && formatVersion <= 4;
                boolean sourceReadingProgress = tableName.equals(Queries.ReadingProgressTable.TABLE_NAME);
                if (tableName.equals(Queries.ReadingProgressTable.LEGACY_TABLE_NAME) && !legacyReadingProgress)
                    throw new IOException("Unsupported legacy reading position section");
                if (sourceReadingProgress && formatVersion > 0 && formatVersion < 5) {
                    BackupJson.skipValue(reader);
                    continue;
                }
                if (!tagSection && !legacyReadingProgress && !Arrays.asList(Exporter.SCHEMAS).contains(tableName)) {
                    BackupJson.skipValue(reader);
                    continue;
                }
                if (!seenTables.add(tableName)) throw new IOException("Duplicate backup table");
                if (tagSection) {
                    BackupTags.readRows(db, tableName, reader);
                    continue;
                }
                String targetTable = legacyReadingProgress
                    ? Queries.ReadingProgressTable.TABLE_NAME : tableName;
                if (legacyReadingProgress && !seenTables.add(targetTable))
                    throw new IOException("Duplicate reading position section");
                db.delete(targetTable, null, null);
                reader.beginArray();
                while (reader.hasNext()) {
                    reader.beginObject();
                    ContentValues values = new ContentValues();
                    while (reader.hasNext()) {
                        String fieldName = reader.nextName();
                        boolean sourceIdentityField = fieldName.equals("source_id") || fieldName.equals("native_work_id")
                            || fieldName.equals("unit_kind") || fieldName.equals("unit_id");
                        if ((legacyReadingProgress || (sourceReadingProgress && !sourceIdentityField))
                            && reader.peek() != JsonToken.NUMBER)
                            throw new IOException("Invalid reading position field type");
                        if (sourceReadingProgress && sourceIdentityField && reader.peek() != JsonToken.STRING
                            && reader.peek() != JsonToken.NULL)
                            throw new IOException("Invalid reading position field type");
                        switch (reader.peek()) {
                            case NULL:
                                values.putNull(fieldName);
                                reader.nextNull();
                                break;
                            case NUMBER:
                                if ((legacyReadingProgress || sourceReadingProgress) && fieldName.equals("offset"))
                                    values.put(fieldName, reader.nextDouble());
                                else values.put(fieldName, reader.nextLong());
                                break;
                            case STRING:
                                values.put(fieldName, reader.nextString());
                                break;
                            default:
                                throw new IOException("Unsupported backup value");
                        }
                    }
                    if (legacyReadingProgress) {
                        validateReadingPosition(values);
                        Long id = values.getAsLong("id_gallery");
                        Long page = values.getAsLong("page");
                        Long updatedAt = values.getAsLong("updated_at");
                        Double offset = values.getAsDouble("offset");
                        values.clear();
                        values.put("source_id", SourceId.NHENTAI.value());
                        values.put("native_work_id", Long.toString(id));
                        values.put("unit_kind", "default");
                        values.put("unit_id", "");
                        values.put("page", page);
                        values.put("updated_at", updatedAt);
                        values.put("offset", offset == null ? 0d : offset);
                    } else if (sourceReadingProgress) {
                        validateSourceReadingPosition(values);
                    }
                    if (tableName.equals(Queries.ReaderBookmarkTable.TABLE_NAME)) validateReaderBookmark(values);
                    if (tableName.equals(DownloadTaskStore.TABLE_NAME)) {
                        if (values.containsKey("archive_state") || values.containsKey("archive_attempt_id")
                            || values.containsKey("archive_binding") || values.containsKey("archive_cancel_requested"))
                            throw new IOException("Unsupported archive task in backup");
                        values.remove("task_id");
                        values.remove("retry_duration");
                        values.remove("retry_elapsed_start");
                        values.remove("retry_elapsed_deadline");
                        values.remove("retry_boot");
                        values.remove("retry_installation");
                        values.remove("attempt_in_flight");
                        validateDownloadTask(values);
                    }
                    if (tableName.equals(SearchPlanStore.TABLE_NAME) && !SearchPlanStore.isValid(values, true))
                        throw new IOException("Invalid search plan");
                    if (tableName.equals(TagViewStore.TABLE_NAME) && !TagViewStore.isValid(values, true))
                        throw new IOException("Invalid tag view");
                    if (db.insertWithOnConflict(targetTable, null, values, SQLiteDatabase.CONFLICT_REPLACE) == -1)
                        throw new IOException("Unable to restore backup row");
                    reader.endObject();
                }
                reader.endArray();
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing database backup data");
            boolean legacyTags = seenTables.contains(BackupTags.LEGACY);
            boolean tagRules = seenTables.contains(BackupTags.RULES);
            boolean tagReferences = seenTables.contains(BackupTags.REFERENCES);
            if ((legacyTags && (tagRules || tagReferences || formatVersion >= 4))
                || (formatVersion == 3 && (tagRules || tagReferences))
                || tagRules != tagReferences
                || (formatVersion >= 4 && !tagRules)) {
                throw new IOException("Incompatible tag backup sections");
            }
            if (formatVersion >= 5 && !seenTables.contains(Queries.ReadingProgressTable.TABLE_NAME))
                throw new IOException("Missing source reading positions");
            if (legacyTags || tagReferences) BackupTags.mergeReferences(db);
            if (!seenTables.contains(DownloadTaskStore.TABLE_NAME)) DownloadTaskStore.migrateLegacy(db);
            db.setTransactionSuccessful();
        } catch (RuntimeException exception) {
            throw new IOException("Invalid database backup", exception);
        } finally {
            db.endTransaction();
        }
    }

    private static void validateReadingPosition(ContentValues values) throws IOException {
        Long id = values.getAsLong("id_gallery");
        Long page = values.getAsLong("page");
        Long updatedAt = values.getAsLong("updated_at");
        Double offset = values.getAsDouble("offset");
        if (id == null || id <= 0 || id > Integer.MAX_VALUE || page == null || page <= 0 || page > Integer.MAX_VALUE
            || updatedAt == null || updatedAt < 0 || (offset != null && (!Double.isFinite(offset) || offset < 0 || offset >= 1)))
            throw new IOException("Invalid reading position values");
    }

    private static void validateSourceReadingPosition(ContentValues values) throws IOException {
        String source = values.getAsString("source_id");
        String workId = values.getAsString("native_work_id");
        String unitKind = values.getAsString("unit_kind");
        String unitId = values.getAsString("unit_id");
        Long page = values.getAsLong("page");
        Long updatedAt = values.getAsLong("updated_at");
        Double offset = values.getAsDouble("offset");
        try {
            WorkKey workKey = new WorkKey(SourceId.of(source), workId);
            if ("default".equals(unitKind)) {
                if (unitId == null || !unitId.isEmpty()) throw new IllegalArgumentException();
                UnitKey.defaultUnit(workKey);
            } else if ("native".equals(unitKind)) {
                UnitKey.nativeUnit(workKey, unitId);
            } else {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException | NullPointerException failure) {
            throw new IOException("Invalid source reading position identity", failure);
        }
        if (page == null || page <= 0 || page > Integer.MAX_VALUE || updatedAt == null || updatedAt < 0
            || offset == null || !Double.isFinite(offset) || offset < 0 || offset >= 1)
            throw new IOException("Invalid source reading position values");
    }

    private static void validateReaderBookmark(ContentValues values) throws IOException {
        Long id = values.getAsLong("id");
        Long galleryId = values.getAsLong("id_gallery");
        Long page = values.getAsLong("page");
        String title = values.getAsString("title");
        String note = values.getAsString("note");
        Long createdAt = values.getAsLong("created_at");
        Long updatedAt = values.getAsLong("updated_at");
        if (id == null || id <= 0 || galleryId == null || galleryId <= 0 || galleryId > Integer.MAX_VALUE
            || page == null || page <= 0 || page > 10000 || title == null || title.trim().isEmpty()
            || title.length() > 200 || note == null || note.length() > 2000
            || createdAt == null || createdAt < 0 || updatedAt == null || updatedAt < 0)
            throw new IOException("Invalid reader bookmark values");
    }

    private static void validateDownloadTask(ContentValues values) throws IOException {
        Long id = values.getAsLong("id_gallery");
        Long start = values.getAsLong("range_start");
        Long end = values.getAsLong("range_end");
        String title = values.getAsString("title");
        String state = values.getAsString("state");
        String failure = values.getAsString("failure");
        Long order = values.getAsLong("queue_order");
        Long metadataAttempts = values.getAsLong("metadata_attempts");
        Long page = values.getAsLong("page_number");
        Long pageAttempts = values.getAsLong("page_attempts");
        Long retryAt = values.getAsLong("retry_at");
        String metadata = values.getAsString("metadata");
        String target = values.getAsString("target_path");
        String repairPages = values.getAsString("repair_pages");
        if (id == null || id <= 0 || id > Integer.MAX_VALUE || start == null || end == null
            || start < -1 || end < -1 || start >= 10000 || end >= 10000
            || (start >= 0 && end >= 0 && end < start) || title == null || state == null || failure == null
            || order == null || metadataAttempts == null || metadataAttempts < 0 || metadataAttempts > 4
            || page == null || page < -1 || page > 10000 || pageAttempts == null || pageAttempts < 0 || pageAttempts > 4
            || retryAt == null || retryAt < 0) throw new IOException("Invalid download task values");
        if (metadata != null) {
            validateDownloadMetadata(metadata, id.intValue());
        }
        if ((target == null) != (repairPages == null)) throw new IOException("Invalid repair task");
        if (target != null) {
            if (!new java.io.File(target).isAbsolute() || repairPages.isEmpty()) throw new IOException("Invalid repair target");
            Set<Integer> pages = new HashSet<>();
            try {
                for (String value : repairPages.split(",", -1)) {
                    int pageNumber = Integer.parseInt(value);
                    if (pageNumber < 1 || pageNumber > 10000 || !pages.add(pageNumber))
                        throw new IOException("Invalid repair page");
                }
            } catch (NumberFormatException exception) {
                throw new IOException("Invalid repair page", exception);
            }
        }
        try {
            com.theskyc.nreader.async.downloader.GalleryDownloaderV2.Status.valueOf(state);
            com.theskyc.nreader.async.downloader.DownloadFailure.valueOf(failure);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid download task state", exception);
        }
        if ("FINISHED".equals(state) || "CANCELED".equals(state))
            throw new IOException("Terminal download task cannot be restored");
    }

    private static void validateDownloadMetadata(String metadata, int expectedId) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(metadata))) {
            int id = -1;
            int pages = 0;
            reader.beginObject();
            while (reader.hasNext()) {
                switch (reader.nextName()) {
                    case "id": id = reader.nextInt(); break;
                    case "num_pages": pages = reader.nextInt(); break;
                    default: BackupJson.skipValue(reader, 1); break;
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || id != expectedId || pages <= 0 || pages > 10000)
                throw new IOException("Invalid download task metadata");
        } catch (IllegalStateException | NumberFormatException exception) {
            throw new IOException("Invalid download task metadata", exception);
        }
    }

    public static synchronized void importData(@NonNull Context context, Uri selectedFile) throws IOException {
        com.theskyc.nreader.settings.Login.beginOnlineTagsRestore();
        try {
            DownloadTaskStore.restore(context, () -> ReadingProgress.restore(() -> importDataLocked(context, selectedFile)));
        } finally {
            com.theskyc.nreader.settings.Login.endOnlineTagsRestore();
        }
    }

    private static void importDataLocked(Context context, Uri selectedFile) throws IOException {
        SQLiteDatabase database = Database.getDatabase();
        if (database == null) throw new IOException("Database is not available");
        database.beginTransaction();
        List<SharedPreferences.Editor> preferences = new ArrayList<>();
        try {
            BackupArchive archive = BackupArchive.read(context.getContentResolver().openInputStream(selectedFile),
                (name, source) -> preferences.add(importSharedPreferences(context,
                    name.substring(0, name.length() - 5), source)));
            BackupPreview.validateDatabaseBytes(archive.database);
            writeSnapshotCandidate(context);
            importDBLocked(new ByteArrayInputStream(archive.database), archive.formatVersion);
            promoteSnapshot(context);
            database.setTransactionSuccessful();
        } catch (RuntimeException exception) {
            throw new IOException("Invalid backup archive", exception);
        } finally {
            database.endTransaction();
        }
        clearLegacySnapshots(context);
        for (SharedPreferences.Editor editor : preferences) editor.apply();
        Queries.StatusTable.initStatuses();
        com.theskyc.nreader.async.database.GalleryStateRepository.invalidate();
    }

    public static File snapshotFile(Context context) {
        return new File(context.getCacheDir(), SNAPSHOT_NAME);
    }

    public static File previousSnapshotFile(Context context) {
        return new File(context.getCacheDir(), PREVIOUS_SNAPSHOT_NAME);
    }

    public static synchronized boolean hasUsableSnapshot(Context context) {
        File snapshot = activeSnapshotFile(context);
        boolean usable = isSnapshotSetValid(context)
            && System.currentTimeMillis() - snapshot.lastModified() <= SNAPSHOT_MAX_AGE_MS;
        if (!usable && snapshot.isFile()) clearSnapshots(context);
        return usable;
    }

    public static long snapshotAgeDays(Context context) {
        File snapshot = activeSnapshotFile(context);
        if (!snapshot.isFile()) return -1;
        return Math.max(0, (System.currentTimeMillis() - snapshot.lastModified()) / (24L * 60 * 60 * 1000));
    }

    private static File activeSnapshotFile(Context context) {
        File snapshot = snapshotFile(context);
        return snapshot.isFile() ? snapshot : new File(context.getCacheDir(), LEGACY_SNAPSHOT_NAME);
    }

    private static File settingsSnapshotFile(Context context) { return new File(context.getCacheDir(), SETTINGS_SNAPSHOT_NAME); }
    private static File tagsSnapshotFile(Context context) { return new File(context.getCacheDir(), TAGS_SNAPSHOT_NAME); }
    private static File previousSettingsSnapshotFile(Context context) { return new File(context.getCacheDir(), PREVIOUS_SETTINGS_SNAPSHOT_NAME); }
    private static File previousTagsSnapshotFile(Context context) { return new File(context.getCacheDir(), PREVIOUS_TAGS_SNAPSHOT_NAME); }

    private static void clearSnapshots(Context context) {
        File[] files = {snapshotFile(context), new File(context.getCacheDir(), LEGACY_SNAPSHOT_NAME), previousSnapshotFile(context), settingsSnapshotFile(context),
            tagsSnapshotFile(context), previousSettingsSnapshotFile(context), previousTagsSnapshotFile(context),
            new File(context.getCacheDir(), SNAPSHOT_META_NAME),
            new File(context.getCacheDir(), SNAPSHOT_NAME + ".part"), new File(context.getCacheDir(), LEGACY_SNAPSHOT_NAME + ".part"),
            new File(context.getCacheDir(), SETTINGS_SNAPSHOT_NAME + ".part"),
            new File(context.getCacheDir(), TAGS_SNAPSHOT_NAME + ".part"),
            new File(context.getCacheDir(), SNAPSHOT_META_NAME + ".part")};
        for (File file : files) if (file.exists() && !file.delete()) file.deleteOnExit();
    }

    private static void clearLegacySnapshots(Context context) {
        File[] files = {new File(context.getCacheDir(), LEGACY_SNAPSHOT_NAME), previousSnapshotFile(context),
            settingsSnapshotFile(context), tagsSnapshotFile(context), previousSettingsSnapshotFile(context),
            previousTagsSnapshotFile(context), new File(context.getCacheDir(), SNAPSHOT_META_NAME)};
        for (File file : files) if (file.exists() && !file.delete()) file.deleteOnExit();
    }

    private static void writeSnapshotCandidate(Context context) throws IOException {
        SnapshotSet set = new SnapshotSet(Exporter.currentDatabaseBytes(),
            Exporter.sharedPreferencesBytes(context, "Settings"), Exporter.sharedPreferencesBytes(context, "ScrapedTags"));
        if (set.database.length > 64 * 1024 * 1024 || set.settings.length > 16 * 1024 * 1024
            || set.tags.length > 16 * 1024 * 1024) throw new IOException("Restore snapshot exceeds size limit");
        JSONObject meta = new JSONObject();
        try {
            meta.put("database", Exporter.sha256(set.database));
            meta.put("settings", Exporter.sha256(set.settings));
            meta.put("tags", Exporter.sha256(set.tags));
        } catch (JSONException exception) {
            throw new IOException("Unable to prepare snapshot metadata", exception);
        }
        File temporary = new File(context.getCacheDir(), SNAPSHOT_NAME + ".part");
        try (FileOutputStream output = new FileOutputStream(temporary);
             ZipOutputStream zip = new ZipOutputStream(output)) {
            writeSnapshotEntry(zip, "Database.json", set.database);
            writeSnapshotEntry(zip, "Settings.json", set.settings);
            writeSnapshotEntry(zip, "ScrapedTags.json", set.tags);
            writeSnapshotEntry(zip, "Manifest.json", meta.toString().getBytes(StandardCharsets.UTF_8));
            zip.finish();
            zip.flush();
            output.getFD().sync();
        }
    }

    private static void writeSnapshotEntry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void promoteSnapshot(Context context) throws IOException {
        File target = snapshotFile(context);
        File temporary = new File(target.getPath() + ".part");
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public static synchronized void restoreLastSnapshot(Context context) throws IOException {
        if (!hasUsableSnapshot(context)) throw new IOException("No usable restore snapshot is available");
        SnapshotSet snapshot = readSnapshotSet(context);
        SharedPreferences.Editor settings;
        SharedPreferences.Editor tags;
        try {
            settings = importSharedPreferences(context, "Settings", new ByteArrayInputStream(snapshot.settings), true);
            tags = importSharedPreferences(context, "ScrapedTags", new ByteArrayInputStream(snapshot.tags), true);
        } catch (RuntimeException exception) {
            throw new IOException("Invalid restore snapshot preferences", exception);
        }
        com.theskyc.nreader.settings.Login.beginOnlineTagsRestore();
        try {
            DownloadTaskStore.restore(context, () -> ReadingProgress.restore(() -> {
                importDBLocked(new ByteArrayInputStream(snapshot.database), 0);
                settings.apply();
                tags.apply();
                Queries.StatusTable.initStatuses();
                com.theskyc.nreader.async.database.GalleryStateRepository.invalidate();
            }));
        } finally {
            com.theskyc.nreader.settings.Login.endOnlineTagsRestore();
        }
    }

    private static boolean isSnapshotSetValid(Context context) {
        try {
            readSnapshotSet(context);
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    private static SnapshotSet readSnapshotSet(Context context) throws IOException {
        File snapshot = activeSnapshotFile(context);
        if (snapshot.equals(snapshotFile(context))) return readSnapshotBundle(snapshot);
        File settings = settingsSnapshotFile(context);
        File tags = tagsSnapshotFile(context);
        File metadata = new File(context.getCacheDir(), SNAPSHOT_META_NAME);
        if (!snapshot.isFile() || snapshot.length() == 0 || !settings.isFile() || !tags.isFile() || !metadata.isFile())
            throw new IOException("Incomplete restore snapshot");
        try {
            JSONObject meta = new JSONObject(new String(Files.readAllBytes(metadata.toPath()), StandardCharsets.UTF_8));
            SnapshotSet set = new SnapshotSet(Files.readAllBytes(snapshot.toPath()), Files.readAllBytes(settings.toPath()), Files.readAllBytes(tags.toPath()));
            validateSnapshotSet(set, meta);
            return set;
        } catch (JSONException exception) {
            throw new IOException("Invalid restore snapshot metadata", exception);
        }
    }

    private static SnapshotSet readSnapshotBundle(File file) throws IOException {
        byte[] database = null, settings = null, tags = null, metadata = null;
        Set<String> seen = new HashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new java.io.FileInputStream(file))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (!seen.add(name)) throw new IOException("Duplicate restore snapshot entry");
                switch (name) {
                    case "Database.json": database = readEntry(zip, 64 * 1024 * 1024); break;
                    case "Settings.json": settings = readEntry(zip, 16 * 1024 * 1024); break;
                    case "ScrapedTags.json": tags = readEntry(zip, 16 * 1024 * 1024); break;
                    case "Manifest.json": metadata = readEntry(zip, 64 * 1024); break;
                    default: throw new IOException("Unexpected restore snapshot entry");
                }
                zip.closeEntry();
            }
        }
        if (database == null || settings == null || tags == null || metadata == null)
            throw new IOException("Incomplete restore snapshot");
        try {
            SnapshotSet set = new SnapshotSet(database, settings, tags);
            validateSnapshotSet(set, new JSONObject(new String(metadata, StandardCharsets.UTF_8)));
            return set;
        } catch (JSONException exception) {
            throw new IOException("Invalid restore snapshot metadata", exception);
        }
    }

    private static void validateSnapshotSet(SnapshotSet set, JSONObject meta) throws IOException {
        if (!Exporter.sha256(set.database).equalsIgnoreCase(meta.optString("database"))
            || !Exporter.sha256(set.settings).equalsIgnoreCase(meta.optString("settings"))
            || !Exporter.sha256(set.tags).equalsIgnoreCase(meta.optString("tags")))
            throw new IOException("Restore snapshot integrity check failed");
    }

    private static final class SnapshotSet {
        final byte[] database;
        final byte[] settings;
        final byte[] tags;

        SnapshotSet(byte[] database, byte[] settings, byte[] tags) {
            this.database = database;
            this.settings = settings;
            this.tags = tags;
        }
    }

    private static byte[] readEntry(InputStream stream, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = stream.read(buffer)) != -1) {
            if (count > limit - output.size()) throw new IOException("Backup entry exceeds size limit");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    static int validateManifest(byte[] manifestBytes, byte[] databaseBytes) throws IOException {
        try (JsonReader reader = JsonStringGuard.open(new ByteArrayInputStream(manifestBytes), BackupArchive.MAX_MANIFEST_BYTES)) {
            int version = -1;
            long length = -1;
            String hash = "";
            Set<String> fields = new HashSet<>();
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if (!fields.add(field)) throw new IOException("Duplicate backup manifest field");
                switch (field) {
                    case "format_version": version = reader.nextInt(); break;
                    case "database_length": length = reader.nextLong(); break;
                    case "database_sha256": hash = reader.nextString(); break;
                    default: BackupJson.skipValue(reader); break;
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || (version != 3 && version != 4 && version != Exporter.BACKUP_FORMAT_VERSION)
                || length != databaseBytes.length || !Exporter.sha256(databaseBytes).equalsIgnoreCase(hash))
                throw new IOException("Backup integrity or format check failed");
            return version;
        } catch (IllegalStateException | NumberFormatException exception) {
            throw new IOException("Invalid backup manifest", exception);
        }
    }
}
