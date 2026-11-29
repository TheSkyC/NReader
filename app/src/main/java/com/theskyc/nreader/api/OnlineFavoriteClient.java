// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.components.cache.OnlineFavoriteStateQuota;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class OnlineFavoriteClient {
    private static final int MAX_TRACKED_MUTATIONS = 512;
    // Bound retained snapshots while allowing an account switch during a queued write.
    private static final int MAX_PENDING_CACHE_IDENTITIES = 2;
    private static final Map<String, Boolean> confirmedStates = new LinkedHashMap<>(128, 0.75f, true);
    private static int maxCachedStates = OnlineFavoriteStateQuota.DEFAULT_ENTRIES;
    private static final Set<String> inFlight = new HashSet<>();
    private static final Set<String> restoredStates = new HashSet<>();
    private static final ExecutorService storage = Executors.newSingleThreadExecutor();
    private static final String CACHE_PREFERENCES = "online_favorite_cache";
    private static boolean saveQueued;
    private static final Map<String, Map<String, Boolean>> pendingCacheWrites =
        new LinkedHashMap<>(4, 0.75f, true);
    private static long mutationVersion;
    private static long identityVersion;
    private static long authGeneration = -1;
    private static long discardedVersion;
    private static final Map<String, Long> changedVersions = new LinkedHashMap<>();
    private static final CopyOnWriteArrayList<WeakReference<IntConsumer>> listeners = new CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static String activeIdentity;
    private static Runnable authObserver;
    private static Context authContext;

    public interface Result {
        void onSuccess(boolean favorited);
        void onFailure();
        default void onUncertain() { onFailure(); }
    }

    public interface CacheUsageCallback {
        void onResult(@NonNull CacheUsage usage);
    }

    public static final class CacheUsage {
        public final int memoryEntryCount;
        public final int persistedEntryCount;
        public final long persistedJsonBytes;
        public final boolean hasAccount;
        public final boolean available;

        private CacheUsage(int memoryEntryCount, int persistedEntryCount, long persistedJsonBytes,
                           boolean hasAccount, boolean available) {
            this.memoryEntryCount = memoryEntryCount;
            this.persistedEntryCount = persistedEntryCount;
            this.persistedJsonBytes = persistedJsonBytes;
            this.hasAccount = hasAccount;
            this.available = available;
        }
    }

    private OnlineFavoriteClient() {
    }

    public static void observe(@NonNull Context context, @NonNull IntConsumer listener) {
        observeAuthChanges(context);
        listeners.add(new WeakReference<>(listener));
    }

    private static void observeAuthChanges(Context context) {
        synchronized (confirmedStates) {
            Context application = context.getApplicationContext();
            if (authContext != application) {
                if (authObserver != null) AuthStore.removeIdentityObserver(authObserver);
                authContext = application;
                authObserver = () -> identity(application);
                AuthStore.observeIdentityChanges(authObserver);
            }
        }
    }

    public static void removeObserver(@NonNull IntConsumer listener) {
        listeners.removeIf(reference -> reference.get() == null || reference.get() == listener);
    }

    private static void notifyStateChanged(int galleryId) {
        main.post(() -> {
            for (WeakReference<IntConsumer> reference : listeners) {
                IntConsumer listener = reference.get();
                if (listener == null) listeners.remove(reference);
                else listener.accept(galleryId);
            }
        });
    }

    @Nullable
    public static Boolean parseResponse(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) return null;
        try {
            JSONObject response = new JSONObject(body);
            if (!response.has("favorited")) return null;
            Object value = response.get("favorited");
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (JSONException exception) {
            return null;
        }
    }

    public static void toggle(@NonNull Context context, int galleryId, @NonNull Result result) {
        toggle(context, galleryId, Global.getClient(context), result);
    }

    static void toggle(@NonNull Context context, int galleryId, @NonNull OkHttpClient client,
                       @NonNull Result result) {
        String identity = identity(context);
        if (identity == null || galleryId <= 0) {
            result.onFailure();
            return;
        }
        String key = cacheKey(identity, galleryId);
        Boolean currentFavorite;
        boolean started;
        long operationIdentityVersion;
        synchronized (confirmedStates) {
            started = identity.equals(activeIdentity) && inFlight.add(key);
            if (started) markChanged(key);
            currentFavorite = restoredStates.contains(key) ? null : confirmedStates.get(key);
            operationIdentityVersion = identityVersion;
        }
        if (!started) {
            result.onFailure();
            return;
        }
        Result finished = new Result() {
            private void release() {
                synchronized (confirmedStates) {
                    if (operationIdentityVersion == identityVersion && inFlight.remove(key)) markChanged(key);
                }
            }
            @Override public void onSuccess(boolean favorited) {
                release();
                result.onSuccess(favorited);
            }
            @Override public void onFailure() {
                release();
                result.onFailure();
            }
        };
        try {
            if (currentFavorite != null) {
                mutate(context, galleryId, currentFavorite, identity, operationIdentityVersion, client, finished);
                return;
            }
            Request request = request(context, galleryId, "GET", identity, operationIdentityVersion);
            enqueue(context, client, request, identity, new Result() {
            @Override public void onSuccess(boolean favorited) {
                if (!isCurrentOperation(context, identity, operationIdentityVersion)) {
                    finished.onFailure();
                    return;
                }
                remember(identity, operationIdentityVersion, galleryId, favorited);
                mutate(context, galleryId, favorited, identity, operationIdentityVersion, client, finished);
            }
            @Override public void onFailure() { finished.onFailure(); }
            });
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to update online favorite", exception);
            finished.onFailure();
        }
    }

    @Nullable
    public static Boolean cachedState(@NonNull Context context, int galleryId) {
        String identity = identity(context);
        if (identity == null || galleryId <= 0) return null;
        synchronized (confirmedStates) {
            return confirmedStates.get(cacheKey(identity, galleryId));
        }
    }

    public static void rememberState(@NonNull Context context, int galleryId, boolean favorited) {
        String identity = identity(context);
        if (identity != null && galleryId > 0) remember(identity, galleryId, favorited);
    }

    @Nullable
    public static String sessionIdentity(@NonNull Context context) {
        return identity(context);
    }

    public static void applyCacheCapacity(@NonNull Context context, @Nullable String value) {
        Context application = context.getApplicationContext();
        identity(application);
        int capacity = OnlineFavoriteStateQuota.entriesForValue(value);
        boolean evicted;
        synchronized (confirmedStates) {
            maxCachedStates = capacity;
            evicted = trimConfirmedStates();
        }
        if (evicted) {
            persist(application);
            notifyStateChanged(0);
        }
    }

    public static int cachedStateCount(@NonNull Context context) {
        identity(context);
        synchronized (confirmedStates) {
            return confirmedStates.size();
        }
    }

    public static void getCacheUsage(@NonNull Context context, @NonNull CacheUsageCallback callback) {
        Context application = context.getApplicationContext();
        String requestedIdentity = identity(application);
        long requestedGeneration;
        synchronized (confirmedStates) {
            requestedGeneration = identityVersion;
        }
        storage.execute(() -> {
            int persistedCount = 0;
            long payloadBytes = 0;
            boolean available = true;
            if (requestedIdentity != null) {
                try {
                    SharedPreferences preferences = application.getSharedPreferences(
                        CACHE_PREFERENCES, Context.MODE_PRIVATE);
                    if (requestedIdentity.equals(preferences.getString("identity", null))) {
                        String statesJson = preferences.getString("states", "{}");
                        JSONObject states = new JSONObject(statesJson);
                        payloadBytes = statesJson.getBytes(StandardCharsets.UTF_8).length;
                        java.util.Iterator<String> keys = states.keys();
                        while (keys.hasNext()) {
                            String id = keys.next();
                            int galleryId;
                            try {
                                galleryId = Integer.parseInt(id);
                            } catch (NumberFormatException ignored) {
                                continue;
                            }
                            if (galleryId > 0 && states.opt(id) instanceof Boolean) persistedCount++;
                        }
                    }
                } catch (JSONException | RuntimeException exception) {
                    available = false;
                    LogUtility.w("Unable to measure online favorite cache", exception);
                }
            }
            int measuredPersistedCount = persistedCount;
            long measuredPayloadBytes = payloadBytes;
            boolean measurementAvailable = available;
            main.post(() -> {
                int memoryCount;
                synchronized (confirmedStates) {
                    if (requestedGeneration != identityVersion
                        || !java.util.Objects.equals(requestedIdentity, activeIdentity)) return;
                    memoryCount = confirmedStates.size();
                }
                callback.onResult(new CacheUsage(memoryCount, measuredPersistedCount,
                    measuredPayloadBytes, requestedIdentity != null, measurementAvailable));
            });
        });
    }

    static final class FavoriteListSnapshot {
        final String identity;
        final long version;
        final long identityVersion;
        final Set<String> inFlightAtStart;

        FavoriteListSnapshot(String identity, long version, long identityVersion, Set<String> inFlightAtStart) {
            this.identity = identity;
            this.version = version;
            this.identityVersion = identityVersion;
            this.inFlightAtStart = inFlightAtStart;
        }
    }

    @Nullable
    static FavoriteListSnapshot beginFavoriteList(Context context) {
        observeAuthChanges(context);
        String identity = identity(context);
        if (identity == null) return null;
        synchronized (confirmedStates) {
            return identity.equals(activeIdentity)
                ? new FavoriteListSnapshot(identity, mutationVersion, identityVersion, new HashSet<>(inFlight)) : null;
        }
    }

    static void acceptFavoriteList(Context context, FavoriteListSnapshot snapshot, Collection<Integer> ids) {
        if (snapshot == null || !snapshot.identity.equals(identity(context))) return;
        boolean changed = false;
        synchronized (confirmedStates) {
            if (!snapshot.identity.equals(activeIdentity) || snapshot.identityVersion != identityVersion
                || snapshot.version < discardedVersion) return;
            for (int id : ids) {
                if (id <= 0) continue;
                String key = cacheKey(snapshot.identity, id);
                Long changedAt = changedVersions.get(key);
                if (snapshot.inFlightAtStart.contains(key) || inFlight.contains(key)
                    || (changedAt != null && changedAt > snapshot.version)) continue;
                Boolean previous = confirmedStates.put(key, true);
                restoredStates.remove(key);
                changed |= !Boolean.TRUE.equals(previous);
                changed |= trimConfirmedStates();
            }
        }
        if (changed) persist(context);
        if (changed) notifyStateChanged(0);
    }

    private static boolean isCurrentOperation(Context context, String identity, long generation) {
        if (!identity.equals(identity(context))) return false;
        synchronized (confirmedStates) {
            return identity.equals(activeIdentity) && generation == identityVersion;
        }
    }

    private static boolean trimConfirmedStates() {
        boolean evicted = false;
        while (confirmedStates.size() > maxCachedStates) {
            String oldest = confirmedStates.keySet().iterator().next();
            confirmedStates.remove(oldest);
            restoredStates.remove(oldest);
            evicted = true;
        }
        return evicted;
    }

    private static void mutate(Context context, int galleryId, boolean remove,
                               String identity, long generation, OkHttpClient client, Result result) {
        try {
            if (!isCurrentOperation(context, identity, generation)) {
                result.onFailure();
                return;
            }
            enqueue(context, client, request(context, galleryId, remove ? "DELETE" : "POST", identity, generation), identity, new Result() {
            @Override public void onSuccess(boolean favorited) {
                if (favorited == remove || !isCurrentOperation(context, identity, generation)) {
                    onUncertain();
                    return;
                }
                remember(identity, generation, galleryId, favorited);
                invalidateFavoritePages(context, identity);
                result.onSuccess(favorited);
            }
            @Override public void onFailure() { result.onFailure(); }
            @Override public void onUncertain() {
                invalidateFavoritePages(context, identity);
                boolean removed;
                synchronized (confirmedStates) {
                    if (identity.equals(activeIdentity) && generation == identityVersion) {
                        removed = confirmedStates.remove(cacheKey(identity, galleryId)) != null;
                        restoredStates.remove(cacheKey(identity, galleryId));
                    } else removed = false;
                }
                if (removed) persist(context);
                if (removed) notifyStateChanged(galleryId);
                result.onFailure();
            }
            });
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to update online favorite", exception);
            result.onFailure();
        }
    }

    private static Request request(Context context, int galleryId, String method, String identity, long generation) {
        String url = String.format(Locale.US, Utility.getAuthenticatedApiBaseUrl(context) + "galleries/%d/favorite", galleryId);
        return new Request.Builder().url(url).tag(ApiAuthInterceptor.ExpectedIdentity.class,
                new ApiAuthInterceptor.ExpectedIdentity(identity, () -> isCurrentOperation(context, identity, generation)))
            .method(method, "GET".equals(method) ? null : RequestBody.EMPTY).build();
    }

    private static void enqueue(Context context, OkHttpClient client, Request request, String identity, Result result) {
        try {
            OkHttpClient requestClient = "GET".equals(request.method()) ? client : client.newBuilder()
                .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
            requestClient.newCall(request)
                .enqueue(new Callback() {
                    @Override
                    public void onFailure(@NonNull Call call, @NonNull IOException exception) {
                        result.onUncertain();
                    }

                    @Override
                    public void onResponse(@NonNull Call call, @NonNull Response response) {
                        try (Response received = response) {
                            if (!received.isSuccessful()) {
                                if (received.code() < 400 || received.code() == 408 || received.code() >= 500)
                                    result.onUncertain();
                                else result.onFailure();
                                return;
                            }
                            if (received.body() == null) {
                                result.onUncertain();
                                return;
                            }
                            if (received.body().contentLength() > 65536 || received.body().source().request(65537)) {
                                result.onUncertain();
                                return;
                            }
                            Boolean favorited = parseResponse(received.body().source().readUtf8());
                            if (favorited == null || !identity.equals(identity(context))) result.onUncertain();
                            else result.onSuccess(favorited);
                        } catch (IOException exception) {
                            result.onUncertain();
                        }
                    }
                });
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to update online favorite", exception);
            result.onFailure();
        }
    }

    @Nullable
    private static String identity(Context context) {
        observeAuthChanges(context);
        int configuredCapacity = OnlineFavoriteStateQuota.configuredEntries(context);
        String identity;
        boolean changed;
        boolean evicted;
        synchronized (confirmedStates) {
            maxCachedStates = configuredCapacity;
            evicted = trimConfirmedStates();
            long currentGeneration = AuthStore.identityGeneration();
            identity = currentGeneration < 0 ? null : AuthStore.activeIdentity(context);
            if (currentGeneration != AuthStore.identityGeneration()) {
                currentGeneration = -1;
                identity = null;
            }
            changed = !java.util.Objects.equals(identity, activeIdentity) || currentGeneration != authGeneration;
            if (changed) {
                authGeneration = currentGeneration;
                confirmedStates.clear();
                restoredStates.clear();
                inFlight.clear();
                activeIdentity = identity;
                resetIdentityChanges();
                if (identity != null) load(context.getApplicationContext(), identity, identityVersion, mutationVersion);
            }
        }
        if (evicted && !changed) {
            persist(context);
            notifyStateChanged(0);
        }
        if (changed) notifyStateChanged(0);
        return identity;
    }

    private static void remember(String identity, int galleryId, boolean favorited) {
        remember(identity, -1, galleryId, favorited);
    }

    private static void invalidateFavoritePages(Context context, String identity) {
        OnlineFavoritePageStore.invalidateAccount(identity);
        Context application = context.getApplicationContext();
        storage.execute(() -> {
            OnlineFavoritePageStore pageStore = null;
            try {
                pageStore = OnlineFavoritePageStore.open(application);
                pageStore.clearInvalidatedAccount(identity);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to invalidate online favorite pages", error);
            } finally {
                if (pageStore != null) pageStore.close();
            }
        });
    }

    private static void remember(String identity, long generation, int galleryId, boolean favorited) {
        boolean changed;
        boolean evicted = false;
        synchronized (confirmedStates) {
            if (!identity.equals(activeIdentity) || (generation >= 0 && generation != identityVersion)) return;
            Boolean previous = confirmedStates.put(cacheKey(identity, galleryId), favorited);
            restoredStates.remove(cacheKey(identity, galleryId));
            changed = previous == null || previous != favorited;
            if (changed) markChanged(cacheKey(identity, galleryId));
            evicted = trimConfirmedStates();
        }
        if (changed || evicted) persist(authContext);
        if (evicted) notifyStateChanged(0);
        else if (changed) notifyStateChanged(galleryId);
    }

    private static String cacheKey(String identity, int galleryId) {
        return identity + ':' + galleryId;
    }

    private static void markChanged(String key) {
        changedVersions.remove(key);
        changedVersions.put(key, ++mutationVersion);
        if (changedVersions.size() > MAX_TRACKED_MUTATIONS) {
            String oldest = changedVersions.keySet().iterator().next();
            discardedVersion = changedVersions.remove(oldest);
        }
    }

    private static void resetIdentityChanges() {
        identityVersion++;
        changedVersions.clear();
        discardedVersion = mutationVersion;
    }

    private static void load(Context context, String identity, long generation, long version) {
        storage.execute(() -> {
            SharedPreferences preferences = context.getSharedPreferences(CACHE_PREFERENCES, Context.MODE_PRIVATE);
            if (!identity.equals(preferences.getString("identity", null))) return;
            try {
                JSONObject states = new JSONObject(preferences.getString("states", "{}"));
                boolean changed = false;
                boolean truncated = false;
                synchronized (confirmedStates) {
                    if (!identity.equals(activeIdentity) || generation != identityVersion) return;
                    java.util.Iterator<String> keys = states.keys();
                    while (keys.hasNext()) {
                        if (confirmedStates.size() >= maxCachedStates) {
                            truncated = true;
                            break;
                        }
                        String id = keys.next();
                        int galleryId;
                        try { galleryId = Integer.parseInt(id); } catch (NumberFormatException ignored) { continue; }
                        Object value = states.opt(id);
                        String key = cacheKey(identity, galleryId);
                        Long changedAt = changedVersions.get(key);
                        if (galleryId <= 0 || !(value instanceof Boolean) || confirmedStates.containsKey(key)
                            || inFlight.contains(key) || (changedAt != null && changedAt > version)
                            || version < discardedVersion) continue;
                        confirmedStates.put(key, (Boolean) value);
                        restoredStates.add(key);
                        changed = true;
                    }
                }
                if (truncated) persist(context);
                if (changed) notifyStateChanged(0);
            } catch (JSONException | ClassCastException exception) {
                LogUtility.w("Unable to read online favorite cache", exception);
            }
        });
    }

    private static void persist(@Nullable Context context) {
        if (context == null) return;
        Context application = context.getApplicationContext();
        synchronized (confirmedStates) {
            if (activeIdentity == null) return;
            pendingCacheWrites.put(activeIdentity, new LinkedHashMap<>(confirmedStates));
            while (pendingCacheWrites.size() > MAX_PENDING_CACHE_IDENTITIES) {
                String oldest = pendingCacheWrites.keySet().iterator().next();
                pendingCacheWrites.remove(oldest);
            }
            if (saveQueued) return;
            saveQueued = true;
        }
        storage.execute(() -> persistQueued(application));
    }

    private static void persistQueued(Context context) {
        while (true) {
            synchronized (confirmedStates) {
                if (pendingCacheWrites.isEmpty()) {
                    saveQueued = false;
                    return;
                }
                String identity = activeIdentity != null && pendingCacheWrites.containsKey(activeIdentity)
                    ? activeIdentity : null;
                if (identity == null) {
                    for (String pendingIdentity : pendingCacheWrites.keySet()) identity = pendingIdentity;
                }
                Map<String, Boolean> snapshot = pendingCacheWrites.remove(identity);
                pendingCacheWrites.clear();
                JSONObject states = new JSONObject();
                try {
                    String prefix = identity + ":";
                    for (Map.Entry<String, Boolean> entry : snapshot.entrySet()) {
                        if (entry.getKey().startsWith(prefix)) {
                            states.put(entry.getKey().substring(prefix.length()), entry.getValue());
                        }
                    }
                } catch (JSONException exception) {
                    LogUtility.w("Unable to save online favorite cache", exception);
                    continue;
                }
                context.getSharedPreferences(CACHE_PREFERENCES, Context.MODE_PRIVATE).edit()
                    .putString("identity", identity).putString("states", states.toString()).apply();
            }
        }
    }
}
