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
import com.theskyc.nreader.settings.AccountSessionException;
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
    private static final long STATE_FRESHNESS_WINDOW_MILLIS = 24L * 60 * 60 * 1000;
    private static final Map<String, Boolean> confirmedStates = new LinkedHashMap<>(128, 0.75f, true);
    private static final Map<String, Long> confirmedAt = new java.util.HashMap<>();
    private static int maxCachedStates = OnlineFavoriteStateQuota.DEFAULT_ENTRIES;
    private static final Set<String> inFlight = new HashSet<>();
    private static final Set<String> restoredStates = new HashSet<>();
    private static final Set<String> failedCacheClears = new HashSet<>();
    private static final ExecutorService storage = Executors.newSingleThreadExecutor();
    private static final String CACHE_PREFERENCES = "online_favorite_cache";
    private static boolean saveQueued;
    private static long expirationCleanupGeneration = -1;
    private static final Map<String, CacheSnapshot> pendingCacheWrites =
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
    private static WeakReference<Context> authContext = new WeakReference<>(null);

    public interface Result {
        void onSuccess(boolean favorited);
        void onFailure();
        default void onUncertain() { onFailure(); }
        default void onSessionExpired() { onFailure(); }
        default void onRateLimited(long retryAfterMillis) { onFailure(); }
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

    private static final class CacheSnapshot {
        final Map<String, Boolean> states;
        final Map<String, Long> confirmationTimes;

        CacheSnapshot(Map<String, Boolean> states, Map<String, Long> confirmationTimes) {
            this.states = states;
            this.confirmationTimes = confirmationTimes;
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
            Context observed = authContext.get();
            if (observed != application) {
                if (authObserver != null) AuthStore.removeIdentityObserver(authObserver);
                WeakReference<Context> applicationReference = new WeakReference<>(application);
                authContext = applicationReference;
                authObserver = () -> {
                    Context current = applicationReference.get();
                    if (current != null) identity(current);
                };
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
        execute(context, galleryId, identity(context), AuthStore.identityGeneration(), Action.TOGGLE, client, result);
    }

    public static ReadRequest resolve(@NonNull Context context, int galleryId, @Nullable String expectedIdentity,
                               long expectedGeneration, @NonNull Result result) {
        return resolve(context, galleryId, expectedIdentity, expectedGeneration, Global.getClient(context), result);
    }

    static ReadRequest resolve(Context context, int galleryId, String expectedIdentity, long expectedGeneration,
                        OkHttpClient client, Result result) {
        ReadRequest read = new ReadRequest();
        execute(context, galleryId, expectedIdentity, expectedGeneration, Action.READ, client, result, read);
        return read;
    }

    public static final class ReadRequest {
        private Call call;
        private boolean canceled;

        public synchronized void cancel() {
            canceled = true;
            if (call != null) call.cancel();
        }

        private synchronized boolean isCanceled() { return canceled; }

        private synchronized void attach(Call request) {
            call = request;
            if (canceled) request.cancel();
        }
    }

    public static void setFavorite(@NonNull Context context, int galleryId, boolean favorite,
                                   @Nullable String expectedIdentity, long expectedGeneration, @NonNull Result result) {
        setFavorite(context, galleryId, favorite, expectedIdentity, expectedGeneration, Global.getClient(context), result);
    }

    static void setFavorite(Context context, int galleryId, boolean favorite, String expectedIdentity,
                            long expectedGeneration, OkHttpClient client, Result result) {
        execute(context, galleryId, expectedIdentity, expectedGeneration,
            favorite ? Action.ADD : Action.REMOVE, client, result);
    }

    private enum Action { READ, TOGGLE, ADD, REMOVE }

    private static void execute(Context context, int galleryId, String expectedIdentity,
                                long expectedGeneration, Action action, OkHttpClient client, Result result) {
        execute(context, galleryId, expectedIdentity, expectedGeneration, action, client, result, null);
    }

    private static void execute(Context context, int galleryId, String expectedIdentity,
                                long expectedGeneration, Action action, OkHttpClient client, Result result, ReadRequest read) {
        String identity = identity(context);
        if (identity == null || galleryId <= 0 || !identity.equals(expectedIdentity)
            || expectedGeneration < 0 || expectedGeneration != AuthStore.identityGeneration()) {
            result.onFailure();
            return;
        }
        String key = cacheKey(identity, galleryId);
        Boolean currentFavorite;
        boolean started;
        boolean expired;
        long operationIdentityVersion;
        synchronized (confirmedStates) {
            started = identity.equals(activeIdentity) && expectedGeneration == authGeneration
                && expectedGeneration == AuthStore.identityGeneration() && inFlight.add(key);
            if (started) markChanged(key);
            Boolean previous = confirmedStates.get(key);
            boolean restored = restoredStates.contains(key);
            Boolean freshState = stateIfFreshLocked(key, System.currentTimeMillis());
            currentFavorite = restored || action != Action.TOGGLE ? null : freshState;
            expired = previous != null && !confirmedStates.containsKey(key);
            operationIdentityVersion = identityVersion;
        }
        if (expired) persist(context);
        if (!started) {
            result.onFailure();
            return;
        }
        Result finished = new Result() {
            private final java.util.concurrent.atomic.AtomicBoolean completed = new java.util.concurrent.atomic.AtomicBoolean();
            private void release() {
                if (!completed.compareAndSet(false, true)) return;
                boolean released = false;
                synchronized (confirmedStates) {
                    if (inFlight.remove(key) && identity.equals(activeIdentity)) {
                        markChanged(key);
                        released = true;
                    }
                }
                if (released) persist(context);
            }
            @Override public void onSuccess(boolean favorited) {
                release();
                result.onSuccess(favorited);
            }
            @Override public void onFailure() {
                release();
                result.onFailure();
            }
            @Override public void onUncertain() {
                release();
                result.onUncertain();
            }
            @Override public void onSessionExpired() {
                release();
                result.onSessionExpired();
            }
            @Override public void onRateLimited(long retryAfterMillis) {
                release();
                result.onRateLimited(retryAfterMillis);
            }
        };
        try {
            if (currentFavorite != null) {
                applyAction(context, galleryId, currentFavorite, identity, operationIdentityVersion, action, client, finished);
                return;
            }
            Request request = request(context, galleryId, "GET", identity, operationIdentityVersion);
            enqueue(context, client, request, identity, new Result() {
            @Override public void onSuccess(boolean favorited) {
                if ((read != null && read.isCanceled()) || !isCurrentOperation(context, identity, operationIdentityVersion)) {
                    finished.onFailure();
                    return;
                }
                remember(identity, operationIdentityVersion, galleryId, favorited);
                applyAction(context, galleryId, favorited, identity, operationIdentityVersion, action, client, finished);
            }
            @Override public void onFailure() { finished.onFailure(); }
            @Override public void onSessionExpired() { finished.onSessionExpired(); }
            @Override public void onRateLimited(long retryAfterMillis) {
                finished.onRateLimited(retryAfterMillis);
            }
            }, read);
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to update online favorite", exception);
            finished.onFailure();
        }
    }

    private static void applyAction(Context context, int galleryId, boolean currentFavorite,
                                    String identity, long generation, Action action, OkHttpClient client, Result result) {
        if (!isCurrentOperation(context, identity, generation)) {
            result.onFailure();
        } else if (action == Action.READ || (action == Action.ADD && currentFavorite)
            || (action == Action.REMOVE && !currentFavorite)) {
            result.onSuccess(currentFavorite);
        } else {
            boolean remove = action == Action.TOGGLE ? currentFavorite : action == Action.REMOVE;
            mutate(context, galleryId, remove, identity, generation, client, result);
        }
    }

    @Nullable
    public static Boolean cachedState(@NonNull Context context, int galleryId) {
        String identity = identity(context);
        if (identity == null || galleryId <= 0) return null;
        synchronized (confirmedStates) {
            String key = cacheKey(identity, galleryId);
            Boolean previous = confirmedStates.get(key);
            Boolean state = stateIfFreshLocked(key, System.currentTimeMillis());
            if (previous != null && state == null) queueExpiredStateCleanupLocked(context);
            return state;
        }
    }

    private static void queueExpiredStateCleanupLocked(Context context) {
        long generation = identityVersion;
        if (expirationCleanupGeneration == generation) return;
        expirationCleanupGeneration = generation;
        Context application = context.getApplicationContext();
        storage.execute(() -> {
            synchronized (confirmedStates) {
                if (expirationCleanupGeneration == generation) expirationCleanupGeneration = -1;
                if (generation != identityVersion || activeIdentity == null) return;
                pruneExpiredStatesLocked();
                persist(application);
            }
        });
    }

    public static void rememberState(@NonNull Context context, int galleryId, boolean favorited) {
        long authVersion = AuthStore.identityGeneration();
        String identity = identity(context);
        long generation;
        synchronized (confirmedStates) {
            if (identity == null || galleryId <= 0 || authVersion < 0 || authVersion != authGeneration
                || authVersion != AuthStore.identityGeneration() || !identity.equals(activeIdentity)) return;
            generation = identityVersion;
        }
        remember(identity, generation, galleryId, favorited);
    }

    @Nullable
    public static String sessionIdentity(@NonNull Context context) {
        return identity(context);
    }

    public static void clearAccountCache(@NonNull Context context, @NonNull String identity) {
        if (identity.isEmpty()) throw new IllegalArgumentException("Missing favorite identity");
        synchronized (confirmedStates) {
            pendingCacheWrites.remove(identity);
            if (identity.equals(activeIdentity)) {
                confirmedStates.clear();
                confirmedAt.clear();
                restoredStates.clear();
                activeIdentity = null;
                resetIdentityChanges();
            }
            SharedPreferences preferences = context.getApplicationContext()
                .getSharedPreferences(CACHE_PREFERENCES, Context.MODE_PRIVATE);
            boolean matches = identity.equals(preferences.getString("identity", null));
            if (matches || failedCacheClears.contains(identity)) {
                failedCacheClears.add(identity);
                SharedPreferences.Editor editor = preferences.edit();
                if (matches) editor.clear();
                else editor.putBoolean("clear_sync_marker", !preferences.getBoolean("clear_sync_marker", false));
                if (!editor.commit()) throw new IllegalStateException("Unable to clear online favorite state cache");
                failedCacheClears.remove(identity);
            }
        }
    }

    public static void applyCacheCapacity(@NonNull Context context, @Nullable String value) {
        Context application = context.getApplicationContext();
        identity(application);
        int capacity = OnlineFavoriteStateQuota.entriesForValue(value);
        boolean evicted;
        synchronized (confirmedStates) {
            maxCachedStates = capacity;
            evicted = pruneExpiredStatesLocked() | trimConfirmedStates();
        }
        if (evicted) {
            persist(application);
            notifyStateChanged(0);
        }
    }

    public static int cachedStateCount(@NonNull Context context) {
        identity(context);
        boolean expired;
        int count;
        synchronized (confirmedStates) {
            expired = pruneExpiredStatesLocked();
            count = confirmedStates.size();
        }
        if (expired) persist(context);
        return count;
    }

    public static void getCacheUsage(@NonNull Context context, @NonNull CacheUsageCallback callback) {
        Context application = context.getApplicationContext();
        String requestedIdentity = identity(application);
        long requestedGeneration;
        synchronized (confirmedStates) {
            requestedGeneration = identityVersion;
        }
        storage.execute(() -> {
            boolean expired;
            synchronized (confirmedStates) {
                if (requestedGeneration != identityVersion
                    || !java.util.Objects.equals(requestedIdentity, activeIdentity)) return;
                expired = pruneExpiredStatesLocked();
            }
            if (expired) persist(application);
            int persistedCount = 0;
            long payloadBytes = 0;
            boolean available = true;
            if (requestedIdentity != null) {
                try {
                    SharedPreferences preferences = application.getSharedPreferences(
                        CACHE_PREFERENCES, Context.MODE_PRIVATE);
                    if (requestedIdentity.equals(preferences.getString("identity", null))) {
                        String statesJson = preferences.getString("states", "{}");
                        String confirmationTimesJson = preferences.getString("confirmed_at", "{}");
                        JSONObject states = new JSONObject(statesJson);
                        JSONObject confirmationTimes = new JSONObject(confirmationTimesJson);
                        payloadBytes = statesJson.getBytes(StandardCharsets.UTF_8).length
                            + confirmationTimesJson.getBytes(StandardCharsets.UTF_8).length;
                        java.util.Iterator<String> keys = states.keys();
                        while (keys.hasNext()) {
                            String id = keys.next();
                            int galleryId;
                            try {
                                galleryId = Integer.parseInt(id);
                            } catch (NumberFormatException ignored) {
                                continue;
                            }
                            long timestamp = confirmationTimes.optLong(id, 0);
                            if (galleryId > 0 && states.opt(id) instanceof Boolean
                                && isStateFresh(timestamp, System.currentTimeMillis())) persistedCount++;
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
        boolean confirmed = false;
        long confirmationTime = System.currentTimeMillis();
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
                confirmedAt.put(key, confirmationTime);
                restoredStates.remove(key);
                changed |= !Boolean.TRUE.equals(previous);
                changed |= trimConfirmedStates();
                confirmed = true;
            }
        }
        if (changed || confirmed) persist(context);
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
            confirmedAt.remove(oldest);
            restoredStates.remove(oldest);
            evicted = true;
        }
        return evicted;
    }

    private static boolean pruneExpiredStatesLocked() {
        boolean evicted = false;
        long now = System.currentTimeMillis();
        java.util.Iterator<String> keys = confirmedStates.keySet().iterator();
        while (keys.hasNext()) {
            String key = keys.next();
            Long timestamp = confirmedAt.get(key);
            if (timestamp != null && isStateFresh(timestamp, now)) continue;
            keys.remove();
            confirmedAt.remove(key);
            restoredStates.remove(key);
            evicted = true;
        }
        return evicted;
    }

    private static void mutate(Context context, int galleryId, boolean remove,
                               String identity, long generation, OkHttpClient client, Result result) {
        try {
            Context application = context.getApplicationContext();
            storage.execute(() -> startMutation(application, galleryId, remove, identity, generation, client, result));
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to schedule online favorite update", exception);
            result.onFailure();
        }
    }

    private static void startMutation(Context context, int galleryId, boolean remove,
                                      String identity, long generation, OkHttpClient client, Result result) {
        OnlineFavoritePageStore.Mutation mutation = null;
        try {
            if (!isCurrentOperation(context, identity, generation)) {
                result.onFailure();
                return;
            }
            mutation = OnlineFavoritePageStore.beginMutation(context, identity);
            removePersistedStateBeforeMutation(context, identity, generation, galleryId);
            if (!isCurrentOperation(context, identity, generation)) {
                finishPageMutation(context, mutation, false);
                result.onFailure();
                return;
            }
            OnlineFavoritePageStore.Mutation activeMutation = mutation;
            enqueue(context, client, request(context, galleryId, remove ? "DELETE" : "POST", identity, generation), identity, new Result() {
            @Override public void onSuccess(boolean favorited) {
                if (favorited == remove || !isCurrentOperation(context, identity, generation)) {
                    onUncertain();
                    return;
                }
                try {
                    remember(identity, generation, galleryId, favorited);
                } finally {
                    finishPageMutation(context, activeMutation, true);
                }
                result.onSuccess(favorited);
            }
            @Override public void onFailure() {
                finishPageMutation(context, activeMutation, false);
                result.onFailure();
            }
            @Override public void onSessionExpired() {
                finishPageMutation(context, activeMutation, false);
                result.onSessionExpired();
            }
            @Override public void onUncertain() {
                finishPageMutation(context, activeMutation, true);
                boolean removed;
                synchronized (confirmedStates) {
                    if (identity.equals(activeIdentity) && generation == identityVersion) {
                        removed = confirmedStates.remove(cacheKey(identity, galleryId)) != null;
                        confirmedAt.remove(cacheKey(identity, galleryId));
                        restoredStates.remove(cacheKey(identity, galleryId));
                        markChanged(cacheKey(identity, galleryId));
                    } else removed = false;
                }
                if (removed) persist(context);
                if (removed) notifyStateChanged(galleryId);
                result.onUncertain();
            }
            @Override public void onRateLimited(long retryAfterMillis) {
                finishPageMutation(context, activeMutation, false);
                result.onRateLimited(retryAfterMillis);
            }
            });
        } catch (RuntimeException exception) {
            if (mutation != null) finishPageMutation(context, mutation, false);
            LogUtility.w("Unable to update online favorite", exception);
            result.onFailure();
        }
    }

    private static void finishPageMutation(Context context, OnlineFavoritePageStore.Mutation mutation,
                                           boolean mayHaveChanged) {
        try {
            OnlineFavoritePageStore.finishMutation(context, mutation, mayHaveChanged);
        } catch (RuntimeException error) {
            LogUtility.w("Unable to finish online favorite page invalidation", error);
        }
    }

    private static Request request(Context context, int galleryId, String method, String identity, long generation) {
        String url = String.format(Locale.US, Utility.getAuthenticatedApiBaseUrl(context) + "galleries/%d/favorite", galleryId);
        return new Request.Builder().url(url).tag(ApiAuthInterceptor.ExpectedIdentity.class,
                new ApiAuthInterceptor.ExpectedIdentity(identity, () -> isCurrentOperation(context, identity, generation)))
            .method(method, "GET".equals(method) ? null : RequestBody.EMPTY).build();
    }

    private static void enqueue(Context context, OkHttpClient client, Request request, String identity, Result result) {
        enqueue(context, client, request, identity, result, null);
    }

    private static void enqueue(Context context, OkHttpClient client, Request request, String identity, Result result,
                                ReadRequest read) {
        try {
            OkHttpClient requestClient = "GET".equals(request.method()) ? client : client.newBuilder()
                .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
            Call pending = requestClient.newCall(request);
            if (read != null) read.attach(pending);
            pending.enqueue(new Callback() {
                    @Override
                    public void onFailure(@NonNull Call call, @NonNull IOException exception) {
                        if (exception instanceof ApiRateLimitException) {
                            result.onRateLimited(((ApiRateLimitException) exception).getRetryAfterMillis());
                        } else if (exception instanceof AccountSessionException
                            && ((AccountSessionException) exception).getReason() == AccountSessionException.Reason.EXPIRED) {
                            result.onSessionExpired();
                        } else result.onUncertain();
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
                confirmedAt.clear();
                restoredStates.clear();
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

    private static void remember(String identity, long generation, int galleryId, boolean favorited) {
        boolean changed;
        boolean evicted = false;
        synchronized (confirmedStates) {
            if (!identity.equals(activeIdentity) || (generation >= 0 && generation != identityVersion)) return;
            Boolean previous = confirmedStates.put(cacheKey(identity, galleryId), favorited);
            confirmedAt.put(cacheKey(identity, galleryId), System.currentTimeMillis());
            restoredStates.remove(cacheKey(identity, galleryId));
            changed = previous == null || previous != favorited;
            if (changed) markChanged(cacheKey(identity, galleryId));
            evicted = trimConfirmedStates();
        }
        persist(authContext.get());
        if (evicted) notifyStateChanged(0);
        else if (changed) notifyStateChanged(galleryId);
    }

    private static String cacheKey(String identity, int galleryId) {
        return identity + ':' + galleryId;
    }

    private static Boolean stateIfFreshLocked(String key, long now) {
        Boolean state = confirmedStates.get(key);
        Long timestamp = confirmedAt.get(key);
        if (state != null && timestamp != null && isStateFresh(timestamp, now)) return state;
        confirmedStates.remove(key);
        confirmedAt.remove(key);
        restoredStates.remove(key);
        return null;
    }

    static boolean isStateFresh(long confirmedAtMillis, long nowMillis) {
        return confirmedAtMillis > 0 && confirmedAtMillis <= nowMillis
            && nowMillis - confirmedAtMillis < STATE_FRESHNESS_WINDOW_MILLIS;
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
                JSONObject confirmationTimes = new JSONObject(preferences.getString("confirmed_at", "{}"));
                boolean changed = false;
                boolean truncated = false;
                boolean expired = false;
                long now = System.currentTimeMillis();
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
                        if (galleryId <= 0 || !(value instanceof Boolean)) {
                            expired = true;
                            continue;
                        }
                        if (confirmedStates.containsKey(key) || inFlight.contains(key)
                            || (changedAt != null && changedAt > version) || version < discardedVersion) continue;
                        long timestamp = confirmationTimes.optLong(id, 0);
                        if (!isStateFresh(timestamp, now)) {
                            expired = true;
                            continue;
                        }
                        confirmedStates.put(key, (Boolean) value);
                        confirmedAt.put(key, timestamp);
                        restoredStates.add(key);
                        changed = true;
                    }
                }
                if (truncated || expired) persist(context);
                if (changed) notifyStateChanged(0);
            } catch (JSONException | ClassCastException exception) {
                LogUtility.w("Unable to read online favorite cache", exception);
            }
        });
    }

    private static void removePersistedStateBeforeMutation(Context context, String identity, long generation, int galleryId) {
        String key = cacheKey(identity, galleryId);
        synchronized (confirmedStates) {
            if (!identity.equals(activeIdentity) || generation != identityVersion) return;
            CacheSnapshot pending = pendingCacheWrites.get(identity);
            if (pending != null) {
                pending.states.remove(key);
                pending.confirmationTimes.remove(key);
            }
            SharedPreferences preferences = context.getSharedPreferences(CACHE_PREFERENCES, Context.MODE_PRIVATE);
            if (!identity.equals(preferences.getString("identity", null))) return;
            JSONObject states;
            JSONObject confirmationTimes;
            try {
                states = new JSONObject(preferences.getString("states", "{}"));
                confirmationTimes = new JSONObject(preferences.getString("confirmed_at", "{}"));
            } catch (JSONException | ClassCastException error) {
                LogUtility.w("Unable to read online favorite cache before mutation", error);
                states = new JSONObject();
                confirmationTimes = new JSONObject();
            }
            states.remove(Integer.toString(galleryId));
            confirmationTimes.remove(Integer.toString(galleryId));
            if (!preferences.edit().putString("states", states.toString())
                .putString("confirmed_at", confirmationTimes.toString()).commit())
                throw new IllegalStateException("Unable to invalidate online favorite state before mutation");
        }
    }

    private static void persist(@Nullable Context context) {
        if (context == null) return;
        Context application = context.getApplicationContext();
        synchronized (confirmedStates) {
            if (activeIdentity == null) return;
            Map<String, Boolean> states = new LinkedHashMap<>(confirmedStates);
            Map<String, Long> confirmationTimes = new java.util.HashMap<>(confirmedAt);
            for (String key : inFlight) {
                states.remove(key);
                confirmationTimes.remove(key);
            }
            pendingCacheWrites.put(activeIdentity, new CacheSnapshot(states, confirmationTimes));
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
                CacheSnapshot snapshot = pendingCacheWrites.remove(identity);
                pendingCacheWrites.clear();
                JSONObject states = new JSONObject();
                JSONObject confirmationTimes = new JSONObject();
                try {
                    String prefix = identity + ":";
                    for (Map.Entry<String, Boolean> entry : snapshot.states.entrySet()) {
                        if (entry.getKey().startsWith(prefix)) {
                            String id = entry.getKey().substring(prefix.length());
                            states.put(id, entry.getValue());
                            Long timestamp = snapshot.confirmationTimes.get(entry.getKey());
                            if (timestamp != null && timestamp > 0) confirmationTimes.put(id, timestamp);
                        }
                    }
                } catch (JSONException exception) {
                    LogUtility.w("Unable to save online favorite cache", exception);
                    continue;
                }
                context.getSharedPreferences(CACHE_PREFERENCES, Context.MODE_PRIVATE).edit()
                    .putString("identity", identity)
                    .putString("states", states.toString())
                    .putString("confirmed_at", confirmationTimes.toString()).apply();
            }
        }
    }
}
