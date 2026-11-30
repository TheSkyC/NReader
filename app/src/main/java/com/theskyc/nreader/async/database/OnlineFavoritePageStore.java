// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.theskyc.nreader.components.cache.CacheDirectories;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.io.File;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import okhttp3.HttpUrl;

/** Stores only successfully parsed favorite pages. The table is intentionally excluded from backups. */
public final class OnlineFavoritePageStore {
    public static final String TABLE_NAME = "OnlineFavoritePages";
    private static final String METRICS_TABLE_NAME = "OnlineFavoritePageCacheMetrics";
    private static final String LEGACY_INVALIDATIONS_TABLE_NAME = "OnlineFavoriteLegacyInvalidations";
    private static final int DATABASE_VERSION = 5;
    private static final int PAGE_SCHEMA_VERSION = GalleryPageCachePayload.SCHEMA_VERSION;
    private static final int MAX_ENTRY_BYTES = 256 * 1024;
    private static final int DEFAULT_ACCOUNT_PAGES = 50;
    private static final int MAX_TOTAL_PAGES = 1024;
    private static final int MAX_LEGACY_INVALIDATIONS_PER_ACCOUNT = 200;
    private static final long DEFAULT_TOTAL_BYTES = 16L * 1024 * 1024;
    public static final long FRESHNESS_WINDOW_MILLIS = 24L * 60 * 60 * 1000;
    private static final int MAX_TRACKED_REQUESTS = 256;
    private static final Object REQUEST_LOCK = new Object();
    private static final Object DATABASE_INIT_LOCK = new Object();
    private static final Map<String, RequestState> requests = new LinkedHashMap<>(32, 0.75f, true);
    private static final Set<String> accountsPendingInvalidation = new HashSet<>();
    private static final Map<String, MutationState> activeMutations = new LinkedHashMap<>();
    private static final Set<Runnable> invalidationObservers = new HashSet<>();
    private static long nextRequestToken;
    private static boolean journalUnavailable;

    private final SQLiteDatabase database;
    private Limits limits;
    private final boolean ownsDatabase;
    @Nullable private final Context applicationContext;

    public OnlineFavoritePageStore(SQLiteDatabase database) {
        this(database, Limits.DEFAULT, false, null);
    }

    OnlineFavoritePageStore(SQLiteDatabase database, Limits limits) {
        this(database, limits, false, null);
    }

    OnlineFavoritePageStore(SQLiteDatabase database, Context context) {
        this(database, Limits.fromPreferences(context), false, context.getApplicationContext());
    }

    private OnlineFavoritePageStore(SQLiteDatabase database, Limits limits, boolean ownsDatabase,
        @Nullable Context applicationContext) {
        this.database = database;
        this.limits = limits;
        this.ownsDatabase = ownsDatabase;
        this.applicationContext = applicationContext;
    }

    public static OnlineFavoritePageStore open(Context context) {
        return open(context, true);
    }

    public static void clearAccountCache(Context context, String identity) {
        synchronized (REQUEST_LOCK) {
            OnlineFavoritePageStore store = open(context, false);
            try {
                store.recoverInterruptedMutations(context.getApplicationContext(), sha256(identity));
                store.clearAccount(identity);
            } finally {
                store.close();
            }
        }
    }

    private static OnlineFavoritePageStore open(Context context, boolean recover) {
        Context application = context.getApplicationContext();
        File directory = CacheDirectories.favoritePageCache(application);
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IllegalStateException("Unable to create online favorite cache directory");
        File file = new File(directory, "pages.db");
        SQLiteDatabase database = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
            SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY);
        boolean initialized = false;
        try {
            initializeDatabase(database);
            OnlineFavoritePageStore store = new OnlineFavoritePageStore(
                database, Limits.fromPreferences(application), true, application);
            if (recover) store.recoverInterruptedMutations(application);
            initialized = true;
            return store;
        } finally {
            if (!initialized) database.close();
        }
    }

    public static void clearAllAndRepairMalformedJournal(Context context) {
        Context application = context.getApplicationContext();
        synchronized (REQUEST_LOCK) {
            if (!activeMutations.isEmpty())
                throw new IllegalStateException("Cannot repair favorite journal during active mutations");
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(application)) {
                try {
                    journal.pending();
                    throw new IllegalStateException("Favorite journal no longer needs repair");
                } catch (OnlineFavoriteMutationJournal.InvalidJournalException expected) {
                    blockUnavailableJournal();
                }
                OnlineFavoritePageStore store = open(application, false);
                try {
                    store.clearAll(true);
                    journal.clearAllForRepair();
                    accountsPendingInvalidation.clear();
                    releaseUnavailableJournal();
                } finally {
                    store.close();
                }
            }
        }
    }

    public void close() {
        if (!ownsDatabase || !database.isOpen()) return;
        database.close();
    }

    private void recoverInterruptedMutations(Context context) {
        recoverInterruptedMutations(context, null);
    }

    private void recoverInterruptedMutations(Context context, @Nullable String onlyIdentityHash) {
        synchronized (REQUEST_LOCK) {
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
                for (OnlineFavoriteMutationJournal.Intent intent : journal.pending()) {
                    if (activeMutations.containsKey(intent.identityHash)) continue;
                    invalidateRequests(intent.identityHash);
                    accountsPendingInvalidation.add(intent.identityHash);
                    notifyInvalidationObservers();
                    if (onlyIdentityHash != null && !onlyIdentityHash.equals(intent.identityHash)) continue;
                    try {
                        deleteAccountRows(intent.identityHash);
                        if (!journal.clear(intent))
                            throw new IllegalStateException("Favorite mutation intent changed during recovery");
                        accountsPendingInvalidation.remove(intent.identityHash);
                    } catch (RuntimeException error) {
                        LogUtility.w("Unable to recover online favorite mutation", error);
                    }
                }
                releaseUnavailableJournal();
            } catch (RuntimeException error) {
                blockUnavailableJournal();
                throw error;
            }
        }
    }

    private static void blockUnavailableJournal() {
        if (journalUnavailable) return;
        journalUnavailable = true;
        for (RequestState state : requests.values()) invalidateRequestState(state);
        notifyInvalidationObservers();
    }

    private static void releaseUnavailableJournal() {
        if (!journalUnavailable) return;
        for (RequestState state : requests.values()) invalidateRequestState(state);
        journalUnavailable = false;
        notifyInvalidationObservers();
    }

    public static boolean isFresh(long syncedAt, long nowMillis) {
        return syncedAt > 0 && syncedAt <= nowMillis
            && nowMillis - syncedAt < FRESHNESS_WINDOW_MILLIS;
    }

    public static void createTable(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `" + TABLE_NAME + "` ("
            + "`identity_hash` TEXT NOT NULL,"
            + "`request_hash` TEXT NOT NULL,"
            + "`schema_version` INTEGER NOT NULL,"
            + "`page_count` INTEGER NOT NULL,"
            + "`synced_at` INTEGER NOT NULL,"
            + "`accessed_at` INTEGER NOT NULL,"
            + "`payload_bytes` INTEGER NOT NULL,"
            + "`payload` TEXT NOT NULL,"
            + "`write_token` INTEGER NOT NULL,"
            + "`collection_hash` TEXT NOT NULL DEFAULT '',"
            + "`page_number` INTEGER NOT NULL DEFAULT 0,"
            + "PRIMARY KEY (`identity_hash`, `request_hash`)"
            + ")");
        ensureColumn(database, TABLE_NAME, "collection_hash", "TEXT NOT NULL DEFAULT ''");
        ensureColumn(database, TABLE_NAME, "page_number", "INTEGER NOT NULL DEFAULT 0");
        database.execSQL("CREATE INDEX IF NOT EXISTS `OnlineFavoritePagesAccess` ON `"
            + TABLE_NAME + "` (`accessed_at`)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `OnlineFavoritePagesIdentityAccess` ON `"
            + TABLE_NAME + "` (`identity_hash`, `accessed_at`)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `OnlineFavoritePagesCollection` ON `"
            + TABLE_NAME + "` (`identity_hash`, `collection_hash`, `page_number`)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `" + LEGACY_INVALIDATIONS_TABLE_NAME + "` ("
            + "`identity_hash` TEXT NOT NULL, `collection_hash` TEXT NOT NULL,"
            + "PRIMARY KEY (`identity_hash`, `collection_hash`))");
        createMetricsTable(database);
    }

    static void initializeDatabase(SQLiteDatabase database) {
        synchronized (DATABASE_INIT_LOCK) {
            int version = database.getVersion();
            if (version == DATABASE_VERSION) return;
            if (version == 0) database.execSQL("PRAGMA auto_vacuum=INCREMENTAL");
            database.beginTransaction();
            try {
                if (version != 1 && version != 2 && version != 3 && version != 4 && version != DATABASE_VERSION) {
                    database.execSQL("DROP TABLE IF EXISTS `" + TABLE_NAME + "`");
                    database.execSQL("DROP TABLE IF EXISTS `" + METRICS_TABLE_NAME + "`");
                    database.execSQL("DROP TABLE IF EXISTS `" + LEGACY_INVALIDATIONS_TABLE_NAME + "`");
                }
                createTable(database);
                ensureColumn(database, METRICS_TABLE_NAME, "cached_fallbacks", "INTEGER NOT NULL DEFAULT 0");
                if (version == 3) {
                    // Version 3 used a different query encoding for collection hashes.
                    database.execSQL("UPDATE `" + TABLE_NAME + "` SET `collection_hash`='', `page_number`=0");
                }
                database.setVersion(DATABASE_VERSION);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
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

    private static void createMetricsTable(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `" + METRICS_TABLE_NAME + "` ("
            + "`id` INTEGER PRIMARY KEY CHECK (`id`=1),"
            + "`cache_hits` INTEGER NOT NULL DEFAULT 0,"
            + "`cache_misses` INTEGER NOT NULL DEFAULT 0,"
            + "`refresh_successes` INTEGER NOT NULL DEFAULT 0,"
            + "`refresh_failures` INTEGER NOT NULL DEFAULT 0,"
            + "`cached_fallbacks` INTEGER NOT NULL DEFAULT 0,"
            + "`page_evictions` INTEGER NOT NULL DEFAULT 0"
            + ")");
        database.execSQL("INSERT OR IGNORE INTO `" + METRICS_TABLE_NAME + "` (`id`) VALUES (1)");
    }

    public Request beginRequest(String identity, String requestUrl) {
        String identityHash = sha256(identity);
        String requestHash = sha256(requestUrl);
        PageIdentity pageIdentity = PageIdentity.fromUrl(requestUrl);
        String requestKey = identityHash + ':' + requestHash;
        synchronized (REQUEST_LOCK) {
            return beginRequestLocked(identityHash, requestHash, requestKey, pageIdentity);
        }
    }

    /** Creates a delivery token when the disposable page database cannot be opened. */
    @Nullable
    public static Request beginNetworkOnlyRequest(Context context, String identity, String requestUrl) {
        String identityHash = sha256(identity);
        String requestHash = sha256(requestUrl);
        PageIdentity pageIdentity = PageIdentity.fromUrl(requestUrl);
        String requestKey = identityHash + ':' + requestHash;
        synchronized (REQUEST_LOCK) {
            if (isAccountBlocked(identityHash)) return null;
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
                for (OnlineFavoriteMutationJournal.Intent intent : journal.pending()) {
                    if (identityHash.equals(intent.identityHash)) {
                        accountsPendingInvalidation.add(identityHash);
                        invalidateRequests(identityHash);
                        notifyInvalidationObservers();
                        return null;
                    }
                }
            } catch (RuntimeException error) {
                blockUnavailableJournal();
                throw error;
            }
            return beginRequestLocked(identityHash, requestHash, requestKey, pageIdentity);
        }
    }

    public static void finishNetworkOnlyRequest(Request request) {
        synchronized (REQUEST_LOCK) {
            if (request.finished) return;
            request.finished = true;
            RequestState state = requests.get(request.key);
            if (state != null && state.activeRequests > 0) state.activeRequests--;
            trimRequestStates();
        }
    }

    private static Request beginRequestLocked(String identityHash, String requestHash, String requestKey,
                                              PageIdentity pageIdentity) {
        RequestState state = requests.get(requestKey);
        if (state == null) {
            state = new RequestState(identityHash, pageIdentity.collectionHash, pageIdentity.pageNumber);
            requests.put(requestKey, state);
        }
        state.latestToken = ++nextRequestToken;
        state.activeRequests++;
        trimRequestStates();
        Request request = new Request(requestKey, identityHash, requestHash, pageIdentity.collectionHash,
            pageIdentity.pageNumber, state.latestToken, state);
        request.invalidatedByMutation = activeMutations.containsKey(identityHash);
        state.deliveries.put(request, Boolean.TRUE);
        return request;
    }

    public boolean isCurrent(Request request) {
        synchronized (REQUEST_LOCK) {
            RequestState state = requests.get(request.key);
            return state != null && state.latestToken == request.token;
        }
    }

    public static boolean isDeliveryCurrent(Request request) {
        synchronized (REQUEST_LOCK) {
            return request.deliveryGeneration == request.state.deliveryGeneration
                && Boolean.TRUE.equals(request.state.deliveries.get(request))
                && !isAccountBlocked(request.identityHash);
        }
    }

    private static boolean isAccountBlocked(String identityHash) {
        return journalUnavailable || accountsPendingInvalidation.contains(identityHash)
            || activeMutations.containsKey(identityHash);
    }

    public static boolean isCachedDeliveryCurrent(Request request) {
        synchronized (REQUEST_LOCK) {
            return isDeliveryCurrent(request) && request.cachedDeliveryGeneration == request.state.cachedDeliveryGeneration;
        }
    }

    public enum MutationStatus { NONE, ACTIVE, BLOCKED, READY }

    public static MutationStatus mutationStatus(Request request) {
        synchronized (REQUEST_LOCK) {
            if (!request.invalidatedByMutation) return MutationStatus.NONE;
            if (activeMutations.containsKey(request.identityHash)) return MutationStatus.ACTIVE;
            return isAccountBlocked(request.identityHash) ? MutationStatus.BLOCKED : MutationStatus.READY;
        }
    }

    public static void observeInvalidations(Runnable observer) {
        synchronized (REQUEST_LOCK) {
            invalidationObservers.add(observer);
        }
    }

    public static void removeInvalidationObserver(Runnable observer) {
        synchronized (REQUEST_LOCK) {
            invalidationObservers.remove(observer);
        }
    }

    private static void notifyInvalidationObservers() {
        new Handler(Looper.getMainLooper()).post(() -> {
            List<Runnable> observers;
            synchronized (REQUEST_LOCK) {
                observers = new ArrayList<>(invalidationObservers);
            }
            for (Runnable observer : observers) observer.run();
        });
    }

    public void finishRequest(Request request) {
        synchronized (REQUEST_LOCK) {
            if (request.finished) return;
            request.finished = true;
            RequestState state = requests.get(request.key);
            if (state != null && state.activeRequests > 0) state.activeRequests--;
            trimRequestStates();
        }
    }

    @Nullable
    public CachedPage load(Request request, long nowMillis) {
        synchronized (REQUEST_LOCK) {
            if (!isCurrentLocked(request) || isAccountBlocked(request.identityHash)) return null;
            try (Cursor cursor = database.query(TABLE_NAME,
                new String[]{"schema_version", "page_count", "synced_at", "payload_bytes", "payload",
                    "collection_hash", "page_number"},
                "identity_hash=? AND request_hash=?",
                new String[]{request.identityHash, request.requestHash}, null, null, null, "1")) {
                if (!cursor.moveToFirst()) {
                    incrementMetric("cache_misses");
                    return null;
                }
                String payload = cursor.getString(4);
                int payloadBytes = cursor.getInt(3);
                if (cursor.getInt(0) != PAGE_SCHEMA_VERSION || payload == null
                    || payloadBytes <= 0 || payloadBytes > limits.maxEntryBytes
                    || payload.getBytes(StandardCharsets.UTF_8).length != payloadBytes
                    || !GalleryPageCachePayload.isValid(payload)) {
                    delete(request);
                    incrementMetric("cache_misses");
                    return null;
                }
                long syncedAt = cursor.getLong(2);
                String storedCollectionHash = cursor.getString(5);
                int storedPageNumber = cursor.getInt(6);
                boolean legacyPage = storedCollectionHash == null || storedCollectionHash.isEmpty()
                    || storedPageNumber <= 0;
                if (request.pageNumber > 1 && legacyPage && isLegacyInvalidated(request)) {
                    delete(request);
                    clearLegacyInvalidationsIfUnused(request.identityHash);
                    incrementMetric("cache_misses");
                    return null;
                }
                if (!legacyPage && (!request.collectionHash.equals(storedCollectionHash)
                    || request.pageNumber != storedPageNumber)) {
                    delete(request);
                    incrementMetric("cache_misses");
                    return null;
                }
                if (legacyPage) {
                    ContentValues grouping = new ContentValues();
                    grouping.put("collection_hash", request.collectionHash);
                    grouping.put("page_number", request.pageNumber);
                    database.update(TABLE_NAME, grouping, "identity_hash=? AND request_hash=?",
                        new String[]{request.identityHash, request.requestHash});
                    clearLegacyInvalidationsIfUnused(request.identityHash);
                }
                ContentValues access = new ContentValues();
                access.put("accessed_at", nowMillis);
                database.update(TABLE_NAME, access, "identity_hash=? AND request_hash=?",
                    new String[]{request.identityHash, request.requestHash});
                return new CachedPage(payload, cursor.getInt(1), syncedAt);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to read online favorite page cache", error);
                return null;
            }
        }
    }

    public boolean save(Request request, String responseJson, int pageCount, long nowMillis) {
        return saveInternal(request, responseJson, pageCount, nowMillis, false) == NetworkPageResult.SAVED;
    }

    public NetworkPageResult saveNetworkPage(Request request, String responseJson, int pageCount, long nowMillis) {
        return saveInternal(request, responseJson, pageCount, nowMillis, true);
    }

    private NetworkPageResult saveInternal(Request request, String responseJson, int pageCount,
        long nowMillis, boolean forDelivery) {
        String payload = GalleryPageCachePayload.create(responseJson, pageCount);
        byte[] bytes = payload == null ? null : payload.getBytes(StandardCharsets.UTF_8);

        synchronized (REQUEST_LOCK) {
            refreshLimits();
            if (!isDeliveryCurrent(request)) return NetworkPageResult.INVALIDATED;
            boolean current = isCurrentLocked(request);
            if (!current && (!forDelivery || request.pageNumber != 1)) return NetworkPageResult.NOT_CACHED;
            boolean cacheable = bytes != null && bytes.length > 0 && bytes.length <= limits.maxEntryBytes;
            if (!cacheable && request.pageNumber != 1) return NetworkPageResult.NOT_CACHED;
            if (database.inTransaction()) return NetworkPageResult.FAILED;
            boolean invalidateFollowing = false;
            boolean committed = false;
            boolean started = false;
            try {
                database.beginTransactionNonExclusive();
                started = true;
                if (request.pageNumber == 1) {
                    FirstPageSnapshot previousPage = cachedFirstPage(request);
                    if (previousPage == null || previousPage.pageCount != pageCount
                        || !hasSameGalleryOrder(previousPage.payload, responseJson)) {
                        database.delete(TABLE_NAME, "identity_hash=? AND collection_hash=? AND page_number>1",
                            new String[]{request.identityHash, request.collectionHash});
                        invalidateLegacyPages(request);
                        invalidateFollowing = true;
                        if (!cacheable || !current) delete(request);
                    } else {
                        database.delete(TABLE_NAME,
                            "identity_hash=? AND collection_hash=? AND page_number>?",
                            new String[]{request.identityHash, request.collectionHash,
                                Integer.toString(Math.max(0, pageCount))});
                    }
                }
                if (cacheable && current) {
                    ContentValues values = new ContentValues();
                    values.put("identity_hash", request.identityHash);
                    values.put("request_hash", request.requestHash);
                    values.put("schema_version", PAGE_SCHEMA_VERSION);
                    values.put("page_count", Math.max(0, pageCount));
                    values.put("synced_at", nowMillis);
                    values.put("accessed_at", nowMillis);
                    values.put("payload_bytes", bytes.length);
                    values.put("payload", payload);
                    values.put("write_token", request.token);
                    values.put("collection_hash", request.collectionHash);
                    values.put("page_number", request.pageNumber);
                    long rowId = database.insertWithOnConflict(TABLE_NAME, null, values,
                        SQLiteDatabase.CONFLICT_REPLACE);
                    if (rowId < 0) return NetworkPageResult.FAILED;
                    trimAccount(request.identityHash, nowMillis);
                    trimGlobal(nowMillis);
                    clearUnusedLegacyInvalidations();
                }
                clearLegacyInvalidationsIfUnused(request.identityHash);
                database.setTransactionSuccessful();
                committed = true;
            } catch (RuntimeException error) {
                LogUtility.w("Unable to save online favorite page cache", error);
            } finally {
                if (started) {
                    try {
                        database.endTransaction();
                    } catch (RuntimeException error) {
                        committed = false;
                        LogUtility.w("Unable to finish online favorite page cache transaction", error);
                    }
                }
            }
            if (!committed) return NetworkPageResult.FAILED;
            if (invalidateFollowing) {
                invalidateFollowingPageRequests(request);
                invalidateFirstPageCachedDeliveries(request);
            }
            if (forDelivery && current && request.pageNumber == 1) {
                for (Request delivery : request.state.deliveries.keySet()) {
                    if (delivery.token < request.token) request.state.deliveries.put(delivery, Boolean.FALSE);
                }
            }
            if (invalidateFollowing || (forDelivery && current && request.pageNumber == 1))
                notifyInvalidationObservers();
            return cacheable && current ? NetworkPageResult.SAVED : NetworkPageResult.NOT_CACHED;
        }
    }

    public enum NetworkPageResult { SAVED, NOT_CACHED, INVALIDATED, FAILED }

    public void delete(Request request) {
        synchronized (REQUEST_LOCK) {
            if (!isCurrentLocked(request)) return;
            database.delete(TABLE_NAME, "identity_hash=? AND request_hash=?",
                new String[]{request.identityHash, request.requestHash});
        }
    }

    public void clearAccount(String identity) {
        String identityHash = sha256(identity);
        synchronized (REQUEST_LOCK) {
            invalidateRequests(identityHash);
            accountsPendingInvalidation.add(identityHash);
            notifyInvalidationObservers();
            deleteAccountRows(identityHash);
            releaseAccountAfterPageClear(identityHash);
        }
    }

    public static void invalidateAccount(String identity) {
        String identityHash = sha256(identity);
        synchronized (REQUEST_LOCK) {
            invalidateRequests(identityHash);
            accountsPendingInvalidation.add(identityHash);
            notifyInvalidationObservers();
        }
    }

    public static Mutation beginMutation(Context context, String identity) {
        String identityHash = sha256(identity);
        synchronized (REQUEST_LOCK) {
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
                MutationState state = activeMutations.get(identityHash);
                boolean priorIntent = false;
                if (state == null) {
                    for (OnlineFavoriteMutationJournal.Intent intent : journal.pending()) {
                        if (identityHash.equals(intent.identityHash)) priorIntent = true;
                    }
                }
                OnlineFavoriteMutationJournal.Intent intent = journal.mark(identity);
                if (state == null) {
                    state = new MutationState(identityHash);
                    state.requiresClear = priorIntent;
                    activeMutations.put(identityHash, state);
                }
                state.latestIntent = intent;
                state.activeCount++;
                for (RequestState requestState : requests.values()) {
                    if (identityHash.equals(requestState.identityHash)) {
                        for (Request request : requestState.deliveries.keySet()) request.invalidatedByMutation = true;
                    }
                }
                invalidateRequests(identityHash);
                notifyInvalidationObservers();
                return new Mutation(state);
            } catch (RuntimeException error) {
                blockUnavailableJournal();
                throw error;
            }
        }
    }

    public static void finishMutation(Context context, Mutation mutation, boolean mayHaveChanged) {
        synchronized (REQUEST_LOCK) {
            MutationState state = mutation.state;
            if (mutation.finished || activeMutations.get(state.identityHash) != state)
                throw new IllegalStateException("Favorite mutation is not active");
            mutation.finished = true;
            state.requiresClear |= mayHaveChanged;
            state.activeCount--;
            if (state.activeCount > 0) return;
            invalidateRequests(state.identityHash);
            notifyInvalidationObservers();
            state.requiresClear |= accountsPendingInvalidation.contains(state.identityHash);
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
                if (state.requiresClear) {
                    OnlineFavoritePageStore store = OnlineFavoritePageStore.open(context);
                    try {
                        store.deleteAccountRows(state.identityHash);
                    } finally {
                        store.close();
                    }
                }
                if (!journal.clear(state.latestIntent))
                    throw new IllegalStateException("Favorite mutation intent changed before completion");
                if (state.requiresClear) accountsPendingInvalidation.remove(state.identityHash);
                activeMutations.remove(state.identityHash);
            } catch (RuntimeException error) {
                accountsPendingInvalidation.add(state.identityHash);
                activeMutations.remove(state.identityHash);
                throw error;
            }
        }
    }

    public static final class Mutation {
        private final MutationState state;
        private boolean finished;

        private Mutation(MutationState state) {
            this.state = state;
        }
    }

    private static final class MutationState {
        final String identityHash;
        OnlineFavoriteMutationJournal.Intent latestIntent;
        int activeCount;
        boolean requiresClear;

        MutationState(String identityHash) {
            this.identityHash = identityHash;
        }
    }

    public void clearInvalidatedAccount(String identity) {
        String identityHash = sha256(identity);
        synchronized (REQUEST_LOCK) {
            deleteAccountRows(identityHash);
            releaseAccountAfterPageClear(identityHash);
        }
    }

    private void releaseAccountAfterPageClear(String identityHash) {
        if (pendingJournalAccounts().contains(identityHash)) {
            accountsPendingInvalidation.add(identityHash);
            if (!activeMutations.containsKey(identityHash))
                throw new IllegalStateException("Favorite mutation recovery remains incomplete");
        } else {
            accountsPendingInvalidation.remove(identityHash);
        }
    }

    private Set<String> pendingJournalAccounts() {
        Set<String> identities = new HashSet<>();
        if (applicationContext == null) return identities;
        try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(applicationContext)) {
            for (OnlineFavoriteMutationJournal.Intent intent : journal.pending()) identities.add(intent.identityHash);
        } catch (RuntimeException error) {
            blockUnavailableJournal();
            throw error;
        }
        return identities;
    }

    private void deleteAccountRows(String identityHash) {
        if (database.inTransaction()) throw new IllegalStateException("Cannot clear favorite pages in an outer transaction");
        database.beginTransactionNonExclusive();
        try {
            database.delete(TABLE_NAME, "identity_hash=?", new String[]{identityHash});
            database.delete(LEGACY_INVALIDATIONS_TABLE_NAME, "identity_hash=?", new String[]{identityHash});
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    public void clearAll() {
        clearAll(false);
    }

    private void clearAll(boolean repairingJournal) {
        synchronized (REQUEST_LOCK) {
            for (RequestState state : requests.values()) invalidateRequestState(state);
            notifyInvalidationObservers();
            if (database.inTransaction()) throw new IllegalStateException("Cannot clear favorite pages in an outer transaction");
            database.beginTransactionNonExclusive();
            try {
                database.delete(TABLE_NAME, null, null);
                database.delete(LEGACY_INVALIDATIONS_TABLE_NAME, null, null);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
            if (!repairingJournal) {
                Set<String> pendingIntents = pendingJournalAccounts();
                accountsPendingInvalidation.retainAll(pendingIntents);
                boolean unresolved = false;
                for (String identityHash : pendingIntents) {
                    if (!activeMutations.containsKey(identityHash)) {
                        accountsPendingInvalidation.add(identityHash);
                        unresolved = true;
                    }
                }
                if (unresolved) throw new IllegalStateException("Favorite mutation recovery remains incomplete");
            }
        }
        compactAfterMaintenance();
    }

    public void trimToLimits() {
        synchronized (REQUEST_LOCK) {
            refreshLimits();
            long nowMillis = System.currentTimeMillis();
            boolean ownTransaction = !database.inTransaction();
            if (ownTransaction) database.beginTransactionNonExclusive();
            try {
                List<String> identities = new ArrayList<>();
                try (Cursor cursor = database.rawQuery("SELECT DISTINCT identity_hash FROM " + TABLE_NAME, null)) {
                    while (cursor.moveToNext()) identities.add(cursor.getString(0));
                }
                for (String identityHash : identities) trimAccount(identityHash, nowMillis);
                trimGlobal(nowMillis);
                clearUnusedLegacyInvalidations();
                if (ownTransaction) database.setTransactionSuccessful();
            } catch (RuntimeException error) {
                LogUtility.w("Unable to apply online favorite page cache limits", error);
                throw error;
            } finally {
                if (ownTransaction) database.endTransaction();
            }
        }
        compactAfterMaintenance();
    }

    public void compactAfterMaintenance() {
        synchronized (REQUEST_LOCK) {
            compact();
        }
    }

    public PageStats stats(String identity) {
        String identityHash = sha256(identity);
        try (Cursor cursor = database.rawQuery("SELECT COUNT(*), COALESCE(SUM(payload_bytes), 0), "
            + "COALESCE(MAX(synced_at), 0) FROM " + TABLE_NAME + " WHERE identity_hash=?",
            new String[]{identityHash})) {
            if (!cursor.moveToFirst()) return new PageStats(0, 0, 0);
            return new PageStats(cursor.getInt(0), cursor.getLong(1), cursor.getLong(2));
        }
    }

    public CacheMetrics cacheMetrics() {
        try (Cursor cursor = database.rawQuery("SELECT cache_hits, cache_misses, refresh_successes, "
            + "refresh_failures, cached_fallbacks, page_evictions FROM " + METRICS_TABLE_NAME + " WHERE id=1", null)) {
            if (!cursor.moveToFirst()) return CacheMetrics.EMPTY;
            return new CacheMetrics(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2),
                cursor.getLong(3), cursor.getLong(4), cursor.getLong(5));
        }
    }

    public boolean recordCacheHit(Request request) {
        return recordRequestMetric(request, "cache_hits");
    }

    public boolean recordCacheMiss(Request request) {
        return recordRequestMetric(request, "cache_misses");
    }

    public boolean recordRefreshSuccess(Request request) {
        return recordRequestMetric(request, "refresh_successes");
    }

    public boolean recordRefreshFailure(Request request) {
        return recordRequestMetric(request, "refresh_failures");
    }

    public boolean recordCachedFallback(Request request) {
        return recordRequestMetric(request, "cached_fallbacks");
    }

    static int cachedPageCount(SQLiteDatabase database) {
        return (int) DatabaseUtils.longForQuery(database, "SELECT COUNT(*) FROM " + TABLE_NAME, null);
    }

    static long cachedByteCount(SQLiteDatabase database) {
        return DatabaseUtils.longForQuery(database,
            "SELECT COALESCE(SUM(payload_bytes), 0) FROM " + TABLE_NAME, null);
    }

    private void trimAccount(String identityHash, long nowMillis) {
        List<String> excess = new ArrayList<>();
        try (Cursor cursor = database.rawQuery("SELECT request_hash FROM " + TABLE_NAME
            + " WHERE identity_hash=? ORDER BY CASE WHEN synced_at>? AND synced_at<=? THEN 0 ELSE 1 END, "
            + "accessed_at DESC, rowid DESC LIMIT -1 OFFSET ?",
            new String[]{identityHash, Long.toString(nowMillis - FRESHNESS_WINDOW_MILLIS),
                Long.toString(nowMillis), Integer.toString(limits.maxAccountPages)})) {
            while (cursor.moveToNext()) excess.add(cursor.getString(0));
        }
        long evictedCount = 0;
        for (String requestHash : excess) {
            if (deleteEvictedPage(identityHash, requestHash)) evictedCount++;
        }
        incrementMetric("page_evictions", evictedCount);
    }

    private void trimGlobal(long nowMillis) {
        long pageCount = cachedPageCount(database);
        long byteCount = cachedByteCount(database);
        if (pageCount <= limits.maxTotalPages && byteCount <= limits.maxTotalBytes) return;

        List<EvictedPage> evictions = new ArrayList<>();
        try (Cursor cursor = database.rawQuery("SELECT identity_hash, request_hash, payload_bytes FROM " + TABLE_NAME
            + " ORDER BY CASE WHEN synced_at>? AND synced_at<=? THEN 1 ELSE 0 END, "
            + "accessed_at ASC, rowid ASC",
            new String[]{Long.toString(nowMillis - FRESHNESS_WINDOW_MILLIS), Long.toString(nowMillis)})) {
            while ((pageCount > limits.maxTotalPages || byteCount > limits.maxTotalBytes)
                && cursor.moveToNext()) {
                evictions.add(new EvictedPage(cursor.getString(0), cursor.getString(1)));
                pageCount--;
                byteCount -= cursor.getLong(2);
            }
        }
        long evictedCount = 0;
        for (EvictedPage eviction : evictions) {
            if (deleteEvictedPage(eviction.identityHash, eviction.requestHash)) evictedCount++;
        }
        incrementMetric("page_evictions", evictedCount);
    }

    private boolean deleteEvictedPage(String identityHash, String requestHash) {
        return database.delete(TABLE_NAME, "identity_hash=? AND request_hash=?",
            new String[]{identityHash, requestHash}) > 0;
    }

    @Nullable
    private FirstPageSnapshot cachedFirstPage(Request request) {
        try (Cursor cursor = database.query(TABLE_NAME, new String[]{"payload", "page_count"},
            "identity_hash=? AND request_hash=?",
            new String[]{request.identityHash, request.requestHash}, null, null, null, "1")) {
            return cursor.moveToFirst() ? new FirstPageSnapshot(cursor.getString(0), cursor.getInt(1)) : null;
        }
    }

    private void invalidateFollowingPageRequests(Request request) {
        for (RequestState state : requests.values()) {
            if (request.identityHash.equals(state.identityHash)
                && request.collectionHash.equals(state.collectionHash) && state.pageNumber > 1) {
                invalidateRequestState(state);
            }
        }
    }

    private void invalidateFirstPageCachedDeliveries(Request request) {
        for (RequestState state : requests.values()) {
            if (request.identityHash.equals(state.identityHash)
                && request.collectionHash.equals(state.collectionHash) && state.pageNumber == 1) {
                state.cachedDeliveryGeneration++;
                for (Request delivery : state.deliveries.keySet()) {
                    if (delivery.token < request.token) state.deliveries.put(delivery, Boolean.FALSE);
                }
            }
        }
    }

    private boolean isLegacyInvalidated(Request request) {
        return DatabaseUtils.longForQuery(database, "SELECT COUNT(*) FROM `" + LEGACY_INVALIDATIONS_TABLE_NAME
            + "` WHERE identity_hash=? AND collection_hash IN (?, '*')",
            new String[]{request.identityHash, request.collectionHash}) > 0;
    }

    private void invalidateLegacyPages(Request request) {
        long legacyCount = DatabaseUtils.longForQuery(database, "SELECT COUNT(*) FROM `" + TABLE_NAME
            + "` WHERE identity_hash=? AND (collection_hash='' OR page_number<=0)",
            new String[]{request.identityHash});
        if (legacyCount == 0) return;
        long markers = DatabaseUtils.longForQuery(database, "SELECT COUNT(*) FROM `" + LEGACY_INVALIDATIONS_TABLE_NAME
            + "` WHERE identity_hash=?", new String[]{request.identityHash});
        String collectionHash = request.collectionHash;
        if (markers >= MAX_LEGACY_INVALIDATIONS_PER_ACCOUNT) {
            database.delete(LEGACY_INVALIDATIONS_TABLE_NAME, "identity_hash=?", new String[]{request.identityHash});
            collectionHash = "*";
        }
        ContentValues values = new ContentValues();
        values.put("identity_hash", request.identityHash);
        values.put("collection_hash", collectionHash);
        long rowId = database.insertWithOnConflict(LEGACY_INVALIDATIONS_TABLE_NAME, null, values,
            SQLiteDatabase.CONFLICT_IGNORE);
        if (rowId < 0 && !isLegacyInvalidated(request)) {
            throw new IllegalStateException("Unable to record legacy favorite page invalidation");
        }
    }

    private void clearLegacyInvalidationsIfUnused(String identityHash) {
        database.execSQL("DELETE FROM `" + LEGACY_INVALIDATIONS_TABLE_NAME + "` WHERE identity_hash=? "
            + "AND NOT EXISTS (SELECT 1 FROM `" + TABLE_NAME
            + "` WHERE identity_hash=? AND (collection_hash='' OR page_number<=0))",
            new Object[]{identityHash, identityHash});
    }

    private void clearUnusedLegacyInvalidations() {
        database.execSQL("DELETE FROM `" + LEGACY_INVALIDATIONS_TABLE_NAME + "` WHERE NOT EXISTS (SELECT 1 FROM `"
            + TABLE_NAME + "` WHERE `" + TABLE_NAME + "`.identity_hash=`" + LEGACY_INVALIDATIONS_TABLE_NAME
            + "`.identity_hash AND (collection_hash='' OR page_number<=0))");
    }

    private static boolean hasSameGalleryOrder(String firstPayload, String secondPayload) {
        try {
            JSONArray first = new JSONObject(firstPayload).getJSONArray("result");
            JSONArray second = new JSONObject(secondPayload).getJSONArray("result");
            if (first.length() != second.length()) return false;
            for (int index = 0; index < first.length(); index++) {
                if (first.getJSONObject(index).getInt("id") != second.getJSONObject(index).getInt("id"))
                    return false;
            }
            return true;
        } catch (JSONException | RuntimeException error) {
            return false;
        }
    }

    private static final class FirstPageSnapshot {
        final String payload;
        final int pageCount;

        FirstPageSnapshot(String payload, int pageCount) {
            this.payload = payload;
            this.pageCount = pageCount;
        }
    }

    private static final class EvictedPage {
        final String identityHash;
        final String requestHash;

        EvictedPage(String identityHash, String requestHash) {
            this.identityHash = identityHash;
            this.requestHash = requestHash;
        }
    }

    private void incrementMetric(String column) {
        incrementMetric(column, 1);
    }

    private void incrementMetric(String column, long amount) {
        if (amount <= 0) return;
        synchronized (REQUEST_LOCK) {
            try {
                database.execSQL("UPDATE `" + METRICS_TABLE_NAME + "` SET `" + column + "`="
                    + "CASE WHEN `" + column + "` <= ? THEN `" + column + "` + ? ELSE ? END "
                    + "WHERE `id`=1", new Object[]{Long.MAX_VALUE - amount, amount, Long.MAX_VALUE});
            } catch (RuntimeException error) {
                LogUtility.w("Unable to update online favorite page cache metrics", error);
            }
        }
    }

    private boolean recordRequestMetric(Request request, String column) {
        synchronized (REQUEST_LOCK) {
            if (!isCurrentLocked(request) || isAccountBlocked(request.identityHash)) return false;
            incrementMetric(column);
            return true;
        }
    }

    private static void invalidateRequests(String identityHash) {
        for (RequestState state : requests.values()) {
            if (identityHash.equals(state.identityHash)) invalidateRequestState(state);
        }
    }

    private static void invalidateRequestState(RequestState state) {
        state.latestToken = ++nextRequestToken;
        state.deliveryGeneration++;
    }

    private void compact() {
        if (database.inTransaction()) return;
        try {
            try (Cursor cursor = database.rawQuery("PRAGMA freelist_count", null)) {
                if (!cursor.moveToFirst() || cursor.getLong(0) <= 0) return;
            }
            try (Cursor cursor = database.rawQuery("PRAGMA incremental_vacuum", null)) {
                cursor.moveToFirst();
            }
        } catch (RuntimeException error) {
            LogUtility.w("Unable to compact online favorite page cache", error);
        }
    }

    private boolean isCurrentLocked(Request request) {
        RequestState state = requests.get(request.key);
        return state != null && state.latestToken == request.token;
    }

    private void refreshLimits() {
        if (applicationContext != null) limits = Limits.fromPreferences(applicationContext);
    }

    private static void trimRequestStates() {
        while (requests.size() > MAX_TRACKED_REQUESTS) {
            String removable = null;
            for (Map.Entry<String, RequestState> entry : requests.entrySet()) {
                if (entry.getValue().activeRequests == 0 && entry.getValue().deliveries.isEmpty()) {
                    removable = entry.getKey();
                    break;
                }
            }
            if (removable == null) return;
            requests.remove(removable);
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte valueByte : digest) result.append(String.format(java.util.Locale.ROOT, "%02x", valueByte & 0xff));
            return result.toString();
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static final class PageIdentity {
        final String collectionHash;
        final int pageNumber;

        private PageIdentity(String collectionHash, int pageNumber) {
            this.collectionHash = collectionHash;
            this.pageNumber = pageNumber;
        }

        static PageIdentity fromUrl(String requestUrl) {
            HttpUrl url = HttpUrl.get(requestUrl);
            List<String> pageValues = url.queryParameterValues("page");
            int pageNumber = 1;
            if (pageValues.size() > 1) {
                pageNumber = 0;
            } else if (pageValues.size() == 1) {
                try {
                    pageNumber = Integer.parseInt(pageValues.get(0));
                    if (pageNumber <= 0) pageNumber = 0;
                } catch (NumberFormatException error) {
                    pageNumber = 0;
                }
            }

            HttpUrl.Builder collection = url.newBuilder().query(null);
            String encodedQuery = url.encodedQuery();
            String[] encodedParameters = encodedQuery == null ? new String[0] : encodedQuery.split("&", -1);
            for (int index = 0; index < url.querySize(); index++) {
                String name = url.queryParameterName(index);
                String encodedParameter = encodedParameters[index];
                int separator = encodedParameter.indexOf('=');
                String encodedName = separator < 0 ? encodedParameter : encodedParameter.substring(0, separator);
                String encodedValue = separator < 0 ? null : encodedParameter.substring(separator + 1);
                if (!"page".equals(name)) {
                    collection.addEncodedQueryParameter(encodedName, encodedValue);
                }
            }
            return new PageIdentity(sha256(collection.build().toString()), pageNumber);
        }
    }

    public static final class Request {
        private boolean invalidatedByMutation;
        private final String key;
        private final String identityHash;
        private final String requestHash;
        private final String collectionHash;
        private final int pageNumber;
        private final long token;
        private final RequestState state;
        private final long deliveryGeneration;
        private final long cachedDeliveryGeneration;
        private boolean finished;

        private Request(String key, String identityHash, String requestHash, String collectionHash,
                        int pageNumber, long token, RequestState state) {
            this.key = key;
            this.identityHash = identityHash;
            this.requestHash = requestHash;
            this.collectionHash = collectionHash;
            this.pageNumber = pageNumber;
            this.token = token;
            this.state = state;
            this.deliveryGeneration = state.deliveryGeneration;
            this.cachedDeliveryGeneration = state.cachedDeliveryGeneration;
        }
    }

    public static final class CachedPage {
        public final String payload;
        public final int pageCount;
        public final long syncedAt;

        CachedPage(String payload, int pageCount, long syncedAt) {
            this.payload = payload;
            this.pageCount = pageCount;
            this.syncedAt = syncedAt;
        }
    }

    public static final class PageStats {
        public final int pageCount;
        public final long bytes;
        public final long lastSyncedAt;

        PageStats(int pageCount, long bytes, long lastSyncedAt) {
            this.pageCount = pageCount;
            this.bytes = bytes;
            this.lastSyncedAt = lastSyncedAt;
        }
    }

    public static final class CacheMetrics {
        private static final CacheMetrics EMPTY = new CacheMetrics(0, 0, 0, 0, 0, 0);
        public final long cacheHits;
        public final long cacheMisses;
        public final long refreshSuccesses;
        public final long refreshFailures;
        public final long cachedFallbacks;
        public final long pageEvictions;

        CacheMetrics(long cacheHits, long cacheMisses, long refreshSuccesses,
                     long refreshFailures, long cachedFallbacks, long pageEvictions) {
            this.cacheHits = cacheHits;
            this.cacheMisses = cacheMisses;
            this.refreshSuccesses = refreshSuccesses;
            this.refreshFailures = refreshFailures;
            this.cachedFallbacks = cachedFallbacks;
            this.pageEvictions = pageEvictions;
        }
    }

    static final class Limits {
        static final Limits DEFAULT = new Limits(DEFAULT_ACCOUNT_PAGES, MAX_TOTAL_PAGES,
            DEFAULT_TOTAL_BYTES, MAX_ENTRY_BYTES);
        final int maxAccountPages;
        final int maxTotalPages;
        final long maxTotalBytes;
        final int maxEntryBytes;

        Limits(int maxAccountPages, int maxTotalPages, long maxTotalBytes, int maxEntryBytes) {
            this.maxAccountPages = maxAccountPages;
            this.maxTotalPages = maxTotalPages;
            this.maxTotalBytes = maxTotalBytes;
            this.maxEntryBytes = maxEntryBytes;
        }

        static Limits fromPreferences(Context context) {
            SharedPreferences preferences = context.getSharedPreferences("Settings", Context.MODE_PRIVATE);
            String pages;
            String megabytes;
            try {
                pages = preferences.getString(context.getString(R.string.preference_key_online_favorite_page_limit), "50");
            } catch (ClassCastException error) {
                pages = "50";
            }
            try {
                megabytes = preferences.getString(context.getString(R.string.preference_key_online_favorite_page_quota), "16");
            } catch (ClassCastException error) {
                megabytes = "16";
            }
            return new Limits(accountPagesForValue(pages), MAX_TOTAL_PAGES,
                bytesForValue(megabytes), MAX_ENTRY_BYTES);
        }

        static int accountPagesForValue(@Nullable String value) {
            if ("20".equals(value)) return 20;
            if ("35".equals(value)) return 35;
            if ("100".equals(value)) return 100;
            return DEFAULT_ACCOUNT_PAGES;
        }

        static long bytesForValue(@Nullable String value) {
            if ("8".equals(value)) return 8L * 1024 * 1024;
            if ("32".equals(value)) return 32L * 1024 * 1024;
            if ("64".equals(value)) return 64L * 1024 * 1024;
            return DEFAULT_TOTAL_BYTES;
        }
    }

    private static final class RequestState {
        final String identityHash;
        final String collectionHash;
        final int pageNumber;
        long latestToken;
        long deliveryGeneration;
        long cachedDeliveryGeneration;
        int activeRequests;
        final Map<Request, Boolean> deliveries = new WeakHashMap<>();

        RequestState(String identityHash, String collectionHash, int pageNumber) {
            this.identityHash = identityHash;
            this.collectionHash = collectionHash;
            this.pageNumber = pageNumber;
        }
    }
}
