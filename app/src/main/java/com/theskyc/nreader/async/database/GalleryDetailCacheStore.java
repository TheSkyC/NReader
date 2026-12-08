// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.components.cache.CacheDirectories;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;

/** Stores bounded, regenerable detail records independently of the user database. */
public final class GalleryDetailCacheStore implements AutoCloseable {
    static final String TABLE = "GalleryDetails";
    static final String METRICS_TABLE = "GalleryDetailCacheMetrics";
    private static final int DATABASE_VERSION = 3;
    private static final Object LOCK = new Object();
    // Keep states alive while a queued delivery can still reference its request.
    private static final Map<String, StateReference> requests = new HashMap<>();
    private static final ReferenceQueue<RequestState> staleStates = new ReferenceQueue<>();
    private static long nextToken;
    private static long generation;
    private static int pendingClears;

    private final SQLiteDatabase database;
    private final boolean ownsDatabase;
    @Nullable private final Context applicationContext;
    private int maxEntries;
    private long maxBytes;

    GalleryDetailCacheStore(SQLiteDatabase database, int maxEntries, long maxBytes) {
        this(database, maxEntries, maxBytes, false, null);
    }

    GalleryDetailCacheStore(SQLiteDatabase database, Context context) {
        this(database, 250, 32L * 1024 * 1024, false, context.getApplicationContext());
    }

    private GalleryDetailCacheStore(SQLiteDatabase database, int maxEntries, long maxBytes, boolean ownsDatabase,
                                    @Nullable Context applicationContext) {
        if (maxEntries < 1 || maxBytes < 1) throw new IllegalArgumentException("Invalid detail cache limits");
        this.database = database;
        this.maxEntries = maxEntries;
        this.maxBytes = maxBytes;
        this.ownsDatabase = ownsDatabase;
        this.applicationContext = applicationContext;
    }

    public static GalleryDetailCacheStore open(@NonNull Context context) {
        File directory = CacheDirectories.galleryDetailCache(context);
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IllegalStateException("Unable to create gallery detail cache directory");
        SQLiteDatabase database = SQLiteDatabase.openDatabase(new File(directory, "details.db").getAbsolutePath(),
            null, SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY);
        boolean initialized = false;
        try {
            initializeDatabase(database);
            initialized = true;
            return new GalleryDetailCacheStore(database, 250, 32L * 1024 * 1024, true,
                context.getApplicationContext());
        } finally {
            if (!initialized) database.close();
        }
    }

    static void createTable(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `" + TABLE + "` ("
            + "`source_hash` TEXT NOT NULL, `identity_hash` TEXT NOT NULL, `gallery_id` INTEGER NOT NULL,"
            + "`schema_version` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, `accessed_at` INTEGER NOT NULL,"
            + "`payload_bytes` INTEGER NOT NULL, `payload` TEXT NOT NULL,"
            + "PRIMARY KEY (`source_hash`, `identity_hash`, `gallery_id`))");
        database.execSQL("CREATE INDEX IF NOT EXISTS `GalleryDetailsAccess` ON `" + TABLE + "` (`accessed_at`)");
        createMetricsTable(database);
    }

    static void initializeDatabase(SQLiteDatabase database) {
        synchronized (LOCK) {
            int version = database.getVersion();
            if (version == DATABASE_VERSION) return;
            if (version != 0 && version != 1 && version != 2)
                throw new IllegalStateException("Unsupported gallery detail cache version");
            if (version == 0) database.execSQL("PRAGMA auto_vacuum=INCREMENTAL");
            database.beginTransaction();
            try {
                if (version == 0) createTable(database);
                else if (version == 1) createMetricsTable(database);
                ensureColumn(database, METRICS_TABLE, "cached_fallbacks", "INTEGER NOT NULL DEFAULT 0");
                database.setVersion(DATABASE_VERSION);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
    }

    private static void createMetricsTable(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `" + METRICS_TABLE + "` ("
            + "`id` INTEGER PRIMARY KEY CHECK (`id`=1),"
            + "`cache_hits` INTEGER NOT NULL DEFAULT 0,"
            + "`cache_misses` INTEGER NOT NULL DEFAULT 0,"
            + "`refresh_successes` INTEGER NOT NULL DEFAULT 0,"
            + "`refresh_failures` INTEGER NOT NULL DEFAULT 0,"
            + "`cached_fallbacks` INTEGER NOT NULL DEFAULT 0,"
            + "`entry_evictions` INTEGER NOT NULL DEFAULT 0"
            + ")");
        database.execSQL("INSERT OR IGNORE INTO `" + METRICS_TABLE + "` (`id`) VALUES (1)");
    }

    private static void ensureColumn(SQLiteDatabase database, String table, String column, String definition) {
        boolean found = false;
        try (Cursor cursor = database.rawQuery("PRAGMA table_info(`" + table + "`)", null)) {
            while (cursor.moveToNext()) {
                if (column.equals(cursor.getString(1))) {
                    found = true;
                    break;
                }
            }
        }
        if (!found) database.execSQL("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + definition);
    }

    @NonNull
    public static Request beginRequest(@NonNull String source, @Nullable String identity, int galleryId) {
        return begin(source, identity, galleryId, true);
    }

    /** Reads a scoped cache entry without superseding an in-flight refresh. */
    @NonNull
    public static Request beginRead(@NonNull String source, @Nullable String identity, int galleryId) {
        return begin(source, identity, galleryId, false);
    }

    private static Request begin(String source, @Nullable String identity, int galleryId, boolean refresh) {
        if (source.isEmpty() || galleryId <= 0) throw new IllegalArgumentException("Invalid detail cache identity");
        String sourceHash = hash(source);
        String identityHash = hash(identity == null ? "guest" : "account:" + identity);
        String key = sourceHash + ':' + identityHash + ':' + galleryId;
        synchronized (LOCK) {
            StateReference stale;
            while ((stale = (StateReference) staleStates.poll()) != null) requests.remove(stale.key, stale);
            StateReference reference = requests.get(key);
            RequestState state = reference == null ? null : reference.get();
            if (state == null) {
                state = new RequestState();
                requests.put(key, new StateReference(key, state));
            }
            if (refresh) state.latestToken = ++nextToken;
            return new Request(state, sourceHash, identityHash, galleryId, state.latestToken, generation);
        }
    }

    public static boolean isCurrent(@NonNull Request request) {
        synchronized (LOCK) {
            return isCurrentLocked(request);
        }
    }

    /** Allows a queued cache result to be rejected even after its request has finished. */
    public static boolean canDeliverCached(@NonNull Request request) {
        synchronized (LOCK) {
            return pendingClears == 0 && request.generation == generation
                && request.state.latestToken == request.token;
        }
    }

    public static void finishRequest(@NonNull Request request) {
        synchronized (LOCK) {
            if (request.finished) return;
            request.finished = true;
        }
    }

    @Nullable
    public CachedDetail load(@NonNull Request request, long now) {
        synchronized (LOCK) {
            if (!isCurrentLocked(request)) return null;
            try (Cursor cursor = database.query(TABLE,
                new String[]{"schema_version", "synced_at", "payload_bytes",
                    "CASE WHEN length(CAST(payload AS BLOB)) <= " + GalleryDetailCachePayload.MAX_BYTES
                        + " THEN payload ELSE NULL END"},
                "source_hash=? AND identity_hash=? AND gallery_id=?", args(request), null, null, null, "1")) {
                if (!cursor.moveToFirst()) {
                    incrementMetric("cache_misses");
                    return null;
                }
                String payload = cursor.getString(3);
                long bytes = cursor.getLong(2);
                if (cursor.getLong(0) != GalleryDetailCachePayload.SCHEMA_VERSION || payload == null
                    || bytes <= 0 || bytes > GalleryDetailCachePayload.MAX_BYTES
                    || payload.getBytes(StandardCharsets.UTF_8).length != bytes) {
                    deleteLocked(request);
                    incrementMetric("cache_misses");
                    return null;
                }
                String sanitized = GalleryDetailCachePayload.create(payload, request.galleryId);
                if (sanitized == null) {
                    deleteLocked(request);
                    incrementMetric("cache_misses");
                    return null;
                }
                ContentValues values = new ContentValues();
                values.put("accessed_at", now);
                database.update(TABLE, values, "source_hash=? AND identity_hash=? AND gallery_id=?", args(request));
                return new CachedDetail(sanitized, cursor.getLong(1));
            } catch (RuntimeException error) {
                LogUtility.w("Unable to read gallery detail cache", error);
                return null;
            }
        }
    }

    public boolean save(@NonNull Request request, @NonNull String response, long now) {
        String payload = GalleryDetailCachePayload.create(response, request.galleryId);
        if (payload == null) return false;
        int bytes = payload.getBytes(StandardCharsets.UTF_8).length;
        synchronized (LOCK) {
            refreshLimitsLocked();
            if (bytes > maxBytes || !isCurrentLocked(request)) return false;
            try {
                database.beginTransaction();
                try {
                    ContentValues values = new ContentValues();
                    values.put("source_hash", request.sourceHash);
                    values.put("identity_hash", request.identityHash);
                    values.put("gallery_id", request.galleryId);
                    values.put("schema_version", GalleryDetailCachePayload.SCHEMA_VERSION);
                    values.put("synced_at", now);
                    values.put("accessed_at", now);
                    values.put("payload_bytes", bytes);
                    values.put("payload", payload);
                    if (database.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE) < 0)
                        return false;
                    trimLocked();
                    database.setTransactionSuccessful();
                    return true;
                } finally {
                    database.endTransaction();
                }
            } catch (RuntimeException error) {
                LogUtility.w("Unable to save gallery detail cache", error);
                return false;
            }
        }
    }

    public void delete(@NonNull Request request) {
        synchronized (LOCK) {
            if (!isCurrentLocked(request)) return;
            try {
                deleteLocked(request);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to remove invalid gallery detail cache entry", error);
            }
        }
    }

    public void trimToLimits() {
        synchronized (LOCK) {
            refreshLimitsLocked();
            database.beginTransaction();
            try {
                trimLocked();
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
            compactLocked();
        }
    }

    @NonNull
    public Stats stats() {
        synchronized (LOCK) {
            try (Cursor cursor = database.rawQuery("SELECT COUNT(*), COALESCE(SUM(payload_bytes),0), "
                + "COALESCE(MAX(accessed_at),0) FROM `" + TABLE + "`", null)) {
                if (!cursor.moveToFirst()) throw new IllegalStateException("Unable to measure gallery detail cache");
                return new Stats(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2));
            }
        }
    }

    @NonNull
    public CacheMetrics cacheMetrics() {
        synchronized (LOCK) {
            try (Cursor cursor = database.rawQuery("SELECT cache_hits, cache_misses, refresh_successes, "
                + "refresh_failures, cached_fallbacks, entry_evictions FROM `" + METRICS_TABLE + "` WHERE id=1", null)) {
                if (!cursor.moveToFirst()) return CacheMetrics.EMPTY;
                return new CacheMetrics(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2),
                    cursor.getLong(3), cursor.getLong(4), cursor.getLong(5));
            }
        }
    }

    public boolean recordCacheHit(@NonNull Request request) {
        return recordRequestMetric(request, "cache_hits");
    }

    public boolean recordCacheMiss(@NonNull Request request) {
        return recordRequestMetric(request, "cache_misses");
    }

    public boolean recordRefreshSuccess(@NonNull Request request) {
        return recordRequestMetric(request, "refresh_successes");
    }

    public boolean recordRefreshFailure(@NonNull Request request) {
        return recordRequestMetric(request, "refresh_failures");
    }

    public boolean recordCachedFallback(@NonNull Request request) {
        return recordRequestMetric(request, "cached_fallbacks");
    }

    private void refreshLimitsLocked() {
        if (applicationContext == null) return;
        SharedPreferences preferences = applicationContext.getSharedPreferences("Settings", Context.MODE_PRIVATE);
        String entries;
        String megabytes;
        try {
            entries = preferences.getString(applicationContext.getString(R.string.preference_key_gallery_detail_limit), "250");
        } catch (ClassCastException error) {
            entries = "250";
        }
        try {
            megabytes = preferences.getString(applicationContext.getString(R.string.preference_key_gallery_detail_quota), "32");
        } catch (ClassCastException error) {
            megabytes = "32";
        }
        maxEntries = "500".equals(entries) ? 500 : "1000".equals(entries) ? 1000 : 250;
        maxBytes = ("16".equals(megabytes) ? 16L : "64".equals(megabytes) ? 64L : 32L) * 1024 * 1024;
    }

    private void trimLocked() {
        long count, bytes;
        try (Cursor cursor = database.rawQuery("SELECT COUNT(*), COALESCE(SUM(payload_bytes),0) FROM `" + TABLE + "`", null)) {
            if (!cursor.moveToFirst()) throw new IllegalStateException("Unable to measure gallery detail cache");
            count = cursor.getLong(0);
            bytes = cursor.getLong(1);
        }
        long evictedCount = 0;
        try (Cursor cursor = database.rawQuery("SELECT rowid, payload_bytes FROM `" + TABLE
            + "` ORDER BY accessed_at ASC, synced_at ASC, rowid ASC", null)) {
            while ((count > maxEntries || bytes > maxBytes) && cursor.moveToNext()) {
                long entryBytes = cursor.getLong(1);
                evictedCount++;
                count--;
                bytes -= entryBytes;
            }
        }
        if (evictedCount > 0) {
            int deleted = database.delete(TABLE, "rowid IN (SELECT rowid FROM `" + TABLE
                + "` ORDER BY accessed_at ASC, synced_at ASC, rowid ASC LIMIT ?)",
                new String[]{Long.toString(evictedCount)});
            if (deleted != evictedCount)
                throw new IllegalStateException("Unable to evict gallery detail cache entries");
        }
        incrementMetric("entry_evictions", evictedCount);
    }

    /** Immediately prevents old requests from reading or restoring entries while a clear is queued. */
    @NonNull
    public static ClearToken markClearPending() {
        synchronized (LOCK) {
            pendingClears++;
            generation++;
            return new ClearToken();
        }
    }

    public static void cancelPendingClear(@NonNull ClearToken token) {
        synchronized (LOCK) {
            finishClearLocked(token);
        }
    }

    public void clearAccount(@NonNull String identity) {
        if (identity.isEmpty()) throw new IllegalArgumentException("Missing cache identity");
        String identityHash = hash("account:" + identity);
        synchronized (LOCK) {
            String segment = ':' + identityHash + ':';
            for (Map.Entry<String, StateReference> entry : requests.entrySet()) {
                if (!entry.getKey().contains(segment)) continue;
                RequestState state = entry.getValue().get();
                if (state != null) state.latestToken = ++nextToken;
            }
            if (database.inTransaction()) throw new IllegalStateException("Cannot clear gallery details in an outer transaction");
            database.delete(TABLE, "identity_hash=?", new String[]{identityHash});
            compactLocked();
        }
    }

    public void clearAll(@NonNull ClearToken token) {
        synchronized (LOCK) {
            if (!token.pending) throw new IllegalStateException("Gallery detail cache clear already finished");
            generation++;
            try {
                database.delete(TABLE, null, null);
                compactLocked();
            } finally {
                finishClearLocked(token);
            }
        }
    }

    private void compactLocked() {
        try {
            try (Cursor cursor = database.rawQuery("PRAGMA freelist_count", null)) {
                if (!cursor.moveToFirst() || cursor.getLong(0) <= 0) return;
            }
            try (Cursor cursor = database.rawQuery("PRAGMA incremental_vacuum", null)) {
                cursor.moveToFirst();
            }
        } catch (RuntimeException error) {
            LogUtility.w("Unable to compact gallery detail cache", error);
        }
    }

    private static void finishClearLocked(ClearToken token) {
        if (!token.pending) return;
        token.pending = false;
        pendingClears--;
    }

    private void deleteLocked(Request request) {
        database.delete(TABLE, "source_hash=? AND identity_hash=? AND gallery_id=?", args(request));
    }

    private boolean recordRequestMetric(Request request, String column) {
        synchronized (LOCK) {
            if (!isCurrentLocked(request)) return false;
            incrementMetric(column);
            return true;
        }
    }

    private void incrementMetric(String column) {
        incrementMetric(column, 1);
    }

    private void incrementMetric(String column, long amount) {
        if (amount <= 0) return;
        try {
            database.execSQL("UPDATE `" + METRICS_TABLE + "` SET `" + column + "`="
                + "CASE WHEN `" + column + "` <= ? THEN `" + column + "` + ? ELSE ? END "
                + "WHERE `id`=1", new Object[]{Long.MAX_VALUE - amount, amount, Long.MAX_VALUE});
        } catch (RuntimeException error) {
            LogUtility.w("Unable to update gallery detail cache metrics", error);
        }
    }

    private static boolean isCurrentLocked(Request request) {
        return !request.finished && pendingClears == 0 && request.generation == generation
            && request.state.latestToken == request.token;
    }

    private static String[] args(Request request) {
        return new String[]{request.sourceHash, request.identityHash, Integer.toString(request.galleryId)};
    }

    private static String hash(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            char[] hex = new char[bytes.length * 2];
            char[] digits = "0123456789abcdef".toCharArray();
            for (int index = 0; index < bytes.length; index++) {
                hex[index * 2] = digits[(bytes[index] & 0xff) >>> 4];
                hex[index * 2 + 1] = digits[bytes[index] & 15];
            }
            return new String(hex);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    @Override public void close() {
        if (ownsDatabase && database.isOpen()) database.close();
    }

    private static final class RequestState {
        long latestToken;
    }

    private static final class StateReference extends WeakReference<RequestState> {
        final String key;

        StateReference(String key, RequestState state) {
            super(state, staleStates);
            this.key = key;
        }
    }

    public static final class ClearToken {
        private boolean pending = true;

        private ClearToken() {}
    }

    public static final class Request {
        private final RequestState state;
        private final String sourceHash, identityHash;
        private final int galleryId;
        private final long token, generation;
        private boolean finished;

        private Request(RequestState state, String sourceHash, String identityHash, int galleryId, long token, long generation) {
            this.state = state;
            this.sourceHash = sourceHash;
            this.identityHash = identityHash;
            this.galleryId = galleryId;
            this.token = token;
            this.generation = generation;
        }
    }

    public static final class CachedDetail {
        @NonNull public final String payload;
        public final long syncedAt;

        CachedDetail(@NonNull String payload, long syncedAt) {
            this.payload = payload;
            this.syncedAt = syncedAt;
        }
    }

    public static final class Stats {
        public final long entries, bytes, lastAccessedAt;

        Stats(long entries, long bytes, long lastAccessedAt) {
            this.entries = entries;
            this.bytes = bytes;
            this.lastAccessedAt = lastAccessedAt;
        }
    }

    public static final class CacheMetrics {
        private static final CacheMetrics EMPTY = new CacheMetrics(0, 0, 0, 0, 0, 0);
        public final long cacheHits;
        public final long cacheMisses;
        public final long refreshSuccesses;
        public final long refreshFailures;
        public final long cachedFallbacks;
        public final long entryEvictions;

        CacheMetrics(long cacheHits, long cacheMisses, long refreshSuccesses,
                     long refreshFailures, long cachedFallbacks, long entryEvictions) {
            this.cacheHits = cacheHits;
            this.cacheMisses = cacheMisses;
            this.refreshSuccesses = refreshSuccesses;
            this.refreshFailures = refreshFailures;
            this.cachedFallbacks = cachedFallbacks;
            this.entryEvictions = entryEvictions;
        }
    }
}
