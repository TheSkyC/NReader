// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import android.app.Application;
import android.os.Looper;

import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.R;
import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.async.database.OnlineFavoriteMutationJournal;
import com.theskyc.nreader.settings.AccountRuntimeTestScope;
import com.theskyc.nreader.settings.Global;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class OnlineFavoriteClientTest {
    @Rule public final AccountRuntimeTestScope accountRuntimeScope = new AccountRuntimeTestScope();
    private Application context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Global.initFromShared(context);
        context.getSharedPreferences("Settings", 0).edit()
            .putString(context.getString(R.string.preference_key_online_favorite_state_limit), "512").commit();
        AuthStore.clear(context);
        OnlineFavoriteClient.sessionIdentity(context);
        AuthStore.saveApiKey(context, "synthetic-key", true);
    }

    private OkHttpClient client(Interceptor fakeServer) {
        return new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(fakeServer).build();
    }

    private static Response response(Interceptor.Chain chain, int code, String body) {
        return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(code).message("Synthetic response").body(ResponseBody.create(body, null)).build();
    }

    private static final class Outcome implements OnlineFavoriteClient.Result {
        final CountDownLatch done = new CountDownLatch(1);
        Boolean value;
        boolean failed;
        long rateLimitedMillis = -1;
        @Override public void onSuccess(boolean favorited) { value = favorited; done.countDown(); }
        @Override public void onFailure() { failed = true; done.countDown(); }
        @Override public void onRateLimited(long retryAfterMillis) {
            failed = true;
            rateLimitedMillis = retryAfterMillis;
            done.countDown();
        }
        void await() throws InterruptedException { assertTrue(done.await(5, TimeUnit.SECONDS)); }
    }

    @Test public void explicitAddDoesNotInvertMembershipResolvedAsPresent() throws Exception {
        List<String> methods = new ArrayList<>();
        OkHttpClient fake = client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 200, "{\"favorited\":true}");
        });
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.setFavorite(context, 510001, true, OnlineFavoriteClient.sessionIdentity(context),
            AuthStore.identityGeneration(), fake, outcome);
        outcome.await();
        assertFalse(outcome.failed);
        assertEquals(Boolean.TRUE, outcome.value);
        assertEquals(Collections.singletonList("GET"), methods);
    }

    @Test public void explicitAddWritesOnlyTheRequestedState() throws Exception {
        List<String> methods = new ArrayList<>();
        OkHttpClient fake = client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 200, "{\"favorited\":" + !"GET".equals(chain.request().method()) + "}");
        });
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.setFavorite(context, 510002, true, OnlineFavoriteClient.sessionIdentity(context),
            AuthStore.identityGeneration(), fake, outcome);
        outcome.await();
        assertFalse(outcome.failed);
        assertEquals(Boolean.TRUE, outcome.value);
        assertEquals(java.util.Arrays.asList("GET", "POST"), methods);
    }

    @Test public void explicitRemoveWritesOnlyTheRequestedState() throws Exception {
        List<String> methods = new ArrayList<>();
        OkHttpClient fake = client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 200, "{\"favorited\":" + "GET".equals(chain.request().method()) + "}");
        });
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.setFavorite(context, 510003, false, OnlineFavoriteClient.sessionIdentity(context),
            AuthStore.identityGeneration(), fake, outcome);
        outcome.await();
        assertFalse(outcome.failed);
        assertEquals(Boolean.FALSE, outcome.value);
        assertEquals(java.util.Arrays.asList("GET", "DELETE"), methods);
    }

    @Test public void explicitAddConfirmsAnAlreadyUpdatedCachedFavorite() throws Exception {
        OnlineFavoriteClient.rememberState(context, 510004, true);
        AtomicInteger requests = new AtomicInteger();
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.setFavorite(context, 510004, true, OnlineFavoriteClient.sessionIdentity(context),
            AuthStore.identityGeneration(), client(chain -> {
                requests.incrementAndGet();
                assertEquals("GET", chain.request().method());
                return response(chain, 200, "{\"favorited\":true}");
            }), outcome);
        outcome.await();
        assertFalse(outcome.failed);
        assertEquals(Boolean.TRUE, outcome.value);
        assertEquals(1, requests.get());
    }

    @Test public void explicitAddReconcilesAnOutdatedCachedFavorite() throws Exception {
        OnlineFavoriteClient.rememberState(context, 510007, true);
        List<String> methods = new ArrayList<>();
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.setFavorite(context, 510007, true, OnlineFavoriteClient.sessionIdentity(context),
            AuthStore.identityGeneration(), client(chain -> {
                methods.add(chain.request().method());
                return response(chain, 200, "{\"favorited\":" + !"GET".equals(chain.request().method()) + "}");
            }), outcome);
        outcome.await();
        assertFalse(outcome.failed);
        assertEquals(Boolean.TRUE, outcome.value);
        assertEquals(java.util.Arrays.asList("GET", "POST"), methods);
    }

    @Test public void explicitCommandsRejectAnEarlierAccountGeneration() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        long generation = AuthStore.identityGeneration();
        AuthStore.clear(context);
        AuthStore.saveApiKey(context, "synthetic-key", true);
        AtomicInteger requests = new AtomicInteger();
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.setFavorite(context, 510005, true, identity, generation, client(chain -> {
            requests.incrementAndGet();
            return response(chain, 200, "{\"favorited\":true}");
        }), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertEquals(0, requests.get());
    }

    @Test public void resolvingUnknownMembershipDoesNotWrite() throws Exception {
        List<String> methods = new ArrayList<>();
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.resolve(context, 510006, OnlineFavoriteClient.sessionIdentity(context),
            AuthStore.identityGeneration(), client(chain -> {
                methods.add(chain.request().method());
                return response(chain, 200, "{\"favorited\":false}");
            }), outcome);
        outcome.await();
        assertFalse(outcome.failed);
        assertEquals(Boolean.FALSE, outcome.value);
        assertEquals(Collections.singletonList("GET"), methods);
    }

    @Test public void canceledMembershipResolutionDoesNotPublishAResponse() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.ReadRequest read = OnlineFavoriteClient.resolve(context, 510008,
            OnlineFavoriteClient.sessionIdentity(context), AuthStore.identityGeneration(), client(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("fixture timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return response(chain, 200, "{\"favorited\":true}");
            }), outcome);
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            read.cancel();
        } finally {
            release.countDown();
        }
        outcome.await();
        assertTrue(outcome.failed);
        assertNull(OnlineFavoriteClient.cachedState(context, 510008));
    }

    @Test public void restoredMirrorPreferenceCannotRouteFavoritesOrGalleryRequests() throws Exception {
        OkHttpClient previous = Global.client;
        try {
            assertTrue(context.getSharedPreferences("Settings", 0).edit()
                .putString("site_mirror", "mirror.example").commit());
            Global.initFromShared(context);
            InspectorV3 browse = InspectorV3.savedHomeInspector(context, 1, null);
            InspectorV3 detail = InspectorV3.galleryInspector(context, 512, null);
            assertEquals("https://nhentai.net/api/v2/galleries?page=1", browse.getUrl());
            assertEquals("https://nhentai.net/api/v2/galleries/512?include=related,favorite", detail.getUrl());
            assertTrue(AuthSessionStore.replace(context,
                AuthSessionStore.tokenCookies("fixture-access", "fixture-refresh"), null));
            OkHttpClient fake = client(chain -> {
                assertEquals("nhentai.net", chain.request().url().host());
                assertEquals("User fixture-access", chain.request().header("Authorization"));
                String path = chain.request().url().encodedPath();
                return response(chain, 200, path.endsWith("/favorites")
                    ? "{\"num_pages\":1,\"result\":[]}"
                    : "{\"favorited\":" + (!"GET".equals(chain.request().method())) + "}");
            });
            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, 512, fake, outcome);
            outcome.await();
            assertFalse(outcome.failed);
            Global.client = fake;
            InspectorV3 favorites = InspectorV3.favoriteInspector(context, null, 1, null);
            assertTrue(favorites.createDocument());
            favorites.parseDocument();
        } finally {
            Global.client = previous;
            AuthSessionStore.clear(context);
            context.getSharedPreferences("Settings", 0).edit()
                .remove("site_mirror").commit();
            Global.initFromShared(context);
        }
    }

    @Test public void concurrentFavoriteListsShareReadAfterMutationJournalRecovery() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
            journal.mark(identity);
        }

        CountDownLatch requestEntered = new CountDownLatch(1);
        CountDownLatch secondJoined = new CountDownLatch(1);
        CountDownLatch releaseResponse = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(2);
        AtomicInteger requests = new AtomicInteger();
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        OkHttpClient previous = Global.client;
        try {
            Global.client = client(chain -> {
                requests.incrementAndGet();
                requestEntered.countDown();
                try {
                    if (!releaseResponse.await(5, TimeUnit.SECONDS)) throw new IOException("fixture timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return response(chain, 200,
                    "{\"num_pages\":1,\"result\":[{\"id\":701,\"media_id\":\"7\","
                        + "\"num_pages\":1,\"english_title\":\"Shared favorite\"}]}");
            });
            InspectorV3.InspectorResponse response = new InspectorV3.DefaultInspectorResponse() {
                @Override public void onSuccess(List<com.theskyc.nreader.api.components.GenericGallery> galleries) {
                    events.add("success:" + galleries.get(0).getId());
                }
                @Override public void onFailure(Exception error) { events.add("failure"); }
                @Override public void onEnd() { ended.countDown(); }
            };
            InspectorV3 first = InspectorV3.favoriteInspector(context, null, 1, response);
            InspectorV3 second = InspectorV3.favoriteInspector(context, null, 1, response);
            second.setListRequestJoinedCallback(secondJoined::countDown);
            first.start();
            assertTrue(requestEntered.await(5, TimeUnit.SECONDS));
            second.start();
            assertTrue("Second favorite Inspector did not join", secondJoined.await(5, TimeUnit.SECONDS));
            releaseResponse.countDown();
            assertTrue("Favorite Inspectors did not finish", ended.await(10, TimeUnit.SECONDS));

            assertEquals(1, requests.get());
            assertTrue(events.contains("success:701"));
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
                assertTrue(journal.pending().isEmpty());
            }
        } finally {
            releaseResponse.countDown();
            Global.client = previous;
        }
    }

    @Test public void unknownStateIsFetchedBeforeMutationAndCached() throws Exception {
        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        OkHttpClient client = client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 200, methods.size() == 1 ? "{\"favorited\":false}" : "{\"favorited\":true}");
        });
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 201, client, outcome);
        outcome.await();
        assertEquals(java.util.Arrays.asList("GET", "POST"), methods);
        assertEquals(Boolean.TRUE, outcome.value);
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 201));
    }

    @Test public void restoredStateIsAccountScopedAndRecheckedBeforeToggle() throws Exception {
        OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, 99001, true);
        awaitStorage();
        AuthStore.saveApiKey(context, "another-cache-account", true);
        assertNull(OnlineFavoriteClient.cachedState(context, 99001));
        AuthStore.saveApiKey(context, "synthetic-key", true);
        OnlineFavoriteClient.sessionIdentity(context);
        awaitStorage();
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 99001));
        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 99001, client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 200, methods.size() == 1
                ? "{\"favorited\":false}" : "{\"favorited\":true}");
        }), outcome);
        outcome.await();
        assertEquals(java.util.Arrays.asList("GET", "POST"), methods);
        assertEquals(Boolean.TRUE, outcome.value);
    }

    @Test public void confirmedStateFreshnessExpiresAtTwentyFourHours() {
        long now = 1_000_000_000L;
        long window = 24L * 60 * 60 * 1000;
        assertTrue(OnlineFavoriteClient.isStateFresh(now, now));
        assertTrue(OnlineFavoriteClient.isStateFresh(now, now + window - 1));
        assertFalse(OnlineFavoriteClient.isStateFresh(now, now + window));
        assertFalse(OnlineFavoriteClient.isStateFresh(now + 1, now));
        assertFalse(OnlineFavoriteClient.isStateFresh(0, now));
    }

    @Test public void expiredPersistedStateIsClearedAndRecheckedBeforeToggle() throws Exception {
        int galleryId = 99004;
        String uniqueKey = "favorite-expired-state-" + java.util.UUID.randomUUID();
        AuthStore.saveApiKey(context, uniqueKey, true);
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        awaitStorage();

        android.content.SharedPreferences preferences = context.getSharedPreferences("online_favorite_cache", 0);
        org.json.JSONObject times = new org.json.JSONObject(preferences.getString("confirmed_at", "{}"));
        times.put(Integer.toString(galleryId), System.currentTimeMillis() - 24L * 60 * 60 * 1000);
        preferences.edit().putString("confirmed_at", times.toString()).commit();

        AuthStore.saveApiKey(context, uniqueKey + "-other", true);
        OnlineFavoriteClient.sessionIdentity(context);
        AuthStore.saveApiKey(context, uniqueKey, true);
        assertEquals(identity, OnlineFavoriteClient.sessionIdentity(context));
        awaitStorage();
        // Loading expired entries can enqueue their cleanup behind the first barrier.
        awaitStorage();

        assertNull(OnlineFavoriteClient.cachedState(context, galleryId));
        org.json.JSONObject expiredStates = new org.json.JSONObject(preferences.getString("states", "{}"));
        org.json.JSONObject expiredTimes = new org.json.JSONObject(preferences.getString("confirmed_at", "{}"));
        assertFalse(expiredStates.has(Integer.toString(galleryId)));
        assertFalse(expiredTimes.has(Integer.toString(galleryId)));

        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 200, methods.size() == 1
                ? "{\"favorited\":false}" : "{\"favorited\":true}");
        }), outcome);
        outcome.await();
        assertEquals(java.util.Arrays.asList("GET", "POST"), methods);
        assertEquals(Boolean.TRUE, outcome.value);
    }

    @Test public void expiredMemoryStateIsReclaimedDuringCacheMaintenance() throws Exception {
        int galleryId = 99005;
        String uniqueKey = "favorite-expired-memory-" + java.util.UUID.randomUUID();
        AuthStore.saveApiKey(context, uniqueKey, true);
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        awaitStorage();

        java.lang.reflect.Field field = OnlineFavoriteClient.class.getDeclaredField("confirmedAt");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Long> confirmationTimes = (java.util.Map<String, Long>) field.get(null);
        confirmationTimes.put(identity + ":" + galleryId,
            System.currentTimeMillis() - 24L * 60 * 60 * 1000);

        assertEquals(0, OnlineFavoriteClient.cachedStateCount(context));
        awaitStorage();
        assertNull(OnlineFavoriteClient.cachedState(context, galleryId));
        assertFalse(new org.json.JSONObject(context.getSharedPreferences("online_favorite_cache", 0)
            .getString("states", "{}")).has(Integer.toString(galleryId)));
    }

    @Test public void legacyStatesWithoutConfirmationTimesAreDiscarded() throws Exception {
        int galleryId = 99006;
        String uniqueKey = "favorite-legacy-state-" + java.util.UUID.randomUUID();
        AuthStore.saveApiKey(context, uniqueKey, true);
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        awaitStorage();
        AuthStore.saveApiKey(context, uniqueKey + "-other", true);
        OnlineFavoriteClient.sessionIdentity(context);
        awaitStorage();

        android.content.SharedPreferences preferences = context.getSharedPreferences("online_favorite_cache", 0);
        assertTrue(preferences.edit().putString("identity", identity)
            .putString("states", "{\"99006\":true}").remove("confirmed_at").commit());
        AuthStore.saveApiKey(context, uniqueKey, true);
        assertEquals(identity, OnlineFavoriteClient.sessionIdentity(context));
        awaitStorage();
        awaitStorage();

        assertNull(OnlineFavoriteClient.cachedState(context, galleryId));
        assertFalse(new org.json.JSONObject(preferences.getString("states", "{}"))
            .has(Integer.toString(galleryId)));
        assertFalse(new org.json.JSONObject(preferences.getString("confirmed_at", "{}"))
            .has(Integer.toString(galleryId)));

        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 200, methods.size() == 1
                ? "{\"favorited\":false}" : "{\"favorited\":true}");
        }), outcome);
        outcome.await();
        assertFalse(outcome.failed);
        assertEquals(java.util.Arrays.asList("GET", "POST"), methods);
        assertEquals(Boolean.TRUE, outcome.value);
    }

    @Test public void expiredLookupsCoalesceCleanupOnStorageQueue() throws Exception {
        String uniqueKey = "favorite-expired-batch-" + java.util.UUID.randomUUID();
        AuthStore.saveApiKey(context, uniqueKey, true);
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, 99021, true);
        OnlineFavoriteClient.rememberState(context, 99022, false);
        OnlineFavoriteClient.rememberState(context, 99023, true);
        awaitStorage();

        java.lang.reflect.Field statesField = OnlineFavoriteClient.class.getDeclaredField("confirmedStates");
        statesField.setAccessible(true);
        Object lock = statesField.get(null);
        java.lang.reflect.Field timesField = OnlineFavoriteClient.class.getDeclaredField("confirmedAt");
        timesField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Long> times = (java.util.Map<String, Long>) timesField.get(null);
        synchronized (lock) {
            long expiredAt = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
            times.put(identity + ":99021", expiredAt);
            times.put(identity + ":99022", expiredAt);
        }

        java.lang.reflect.Field storageField = OnlineFavoriteClient.class.getDeclaredField("storage");
        storageField.setAccessible(true);
        java.util.concurrent.ExecutorService storage = (java.util.concurrent.ExecutorService) storageField.get(null);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        storage.execute(() -> {
            blocked.countDown();
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        });
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            assertNull(OnlineFavoriteClient.cachedState(context, 99021));
            assertNull(OnlineFavoriteClient.cachedState(context, 99022));
            java.lang.reflect.Field pendingField = OnlineFavoriteClient.class.getDeclaredField("pendingCacheWrites");
            pendingField.setAccessible(true);
            synchronized (lock) {
                assertTrue(((java.util.Map<?, ?>) pendingField.get(null)).isEmpty());
            }
        } finally {
            release.countDown();
        }
        awaitStorage();
        awaitStorage();
        android.content.SharedPreferences preferences = context.getSharedPreferences("online_favorite_cache", 0);
        org.json.JSONObject states = new org.json.JSONObject(preferences.getString("states", "{}"));
        org.json.JSONObject savedTimes = new org.json.JSONObject(preferences.getString("confirmed_at", "{}"));
        assertFalse(states.has("99021"));
        assertFalse(states.has("99022"));
        assertFalse(savedTimes.has("99021"));
        assertFalse(savedTimes.has("99022"));
        assertTrue(states.getBoolean("99023"));
        assertTrue(savedTimes.has("99023"));
    }

    @Test public void queuedExpirationCleanupDoesNotCrossAccountSwitch() throws Exception {
        String firstKey = "favorite-expiration-switch-" + java.util.UUID.randomUUID();
        AuthStore.saveApiKey(context, firstKey, true);
        String firstIdentity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, 99031, true);
        awaitStorage();

        java.lang.reflect.Field statesField = OnlineFavoriteClient.class.getDeclaredField("confirmedStates");
        statesField.setAccessible(true);
        Object lock = statesField.get(null);
        java.lang.reflect.Field timesField = OnlineFavoriteClient.class.getDeclaredField("confirmedAt");
        timesField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Long> times = (java.util.Map<String, Long>) timesField.get(null);
        synchronized (lock) {
            times.put(firstIdentity + ":99031", System.currentTimeMillis() - 24L * 60 * 60 * 1000);
        }
        java.lang.reflect.Field storageField = OnlineFavoriteClient.class.getDeclaredField("storage");
        storageField.setAccessible(true);
        java.util.concurrent.ExecutorService storage = (java.util.concurrent.ExecutorService) storageField.get(null);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        storage.execute(() -> {
            blocked.countDown();
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        });
        String secondIdentity;
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            assertNull(OnlineFavoriteClient.cachedState(context, 99031));
            AuthStore.saveApiKey(context, firstKey + "-other", true);
            secondIdentity = OnlineFavoriteClient.sessionIdentity(context);
            OnlineFavoriteClient.rememberState(context, 99032, true);
            OnlineFavoriteClient.rememberState(context, 99033, true);
            synchronized (lock) {
                times.put(secondIdentity + ":99032", System.currentTimeMillis() - 24L * 60 * 60 * 1000);
            }
            assertNull(OnlineFavoriteClient.cachedState(context, 99032));
        } finally {
            release.countDown();
        }
        awaitStorage();
        awaitStorage();
        android.content.SharedPreferences preferences = context.getSharedPreferences("online_favorite_cache", 0);
        assertEquals(secondIdentity, preferences.getString("identity", null));
        org.json.JSONObject states = new org.json.JSONObject(preferences.getString("states", "{}"));
        org.json.JSONObject savedTimes = new org.json.JSONObject(preferences.getString("confirmed_at", "{}"));
        assertFalse(states.has("99032"));
        assertFalse(savedTimes.has("99032"));
        assertTrue(states.getBoolean("99033"));
        assertTrue(savedTimes.has("99033"));
    }

    @Test public void queuedPersistenceDoesNotEraseStateAfterSwitchingAwayAndBack() throws Exception {
        int existingGalleryId = 99002;
        int queuedGalleryId = 99003;
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, existingGalleryId, true);
        awaitStorage();

        java.lang.reflect.Field field = OnlineFavoriteClient.class.getDeclaredField("storage");
        field.setAccessible(true);
        java.util.concurrent.ExecutorService storage = (java.util.concurrent.ExecutorService) field.get(null);
        CountDownLatch storageBlocked = new CountDownLatch(1);
        CountDownLatch releaseStorage = new CountDownLatch(1);
        storage.submit(() -> {
            storageBlocked.countDown();
            try {
                releaseStorage.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(storageBlocked.await(5, TimeUnit.SECONDS));

        try {
            OnlineFavoriteClient.rememberState(context, queuedGalleryId, true);
            AuthStore.saveApiKey(context, "temporary-cache-account", true);
            OnlineFavoriteClient.sessionIdentity(context);
            AuthStore.saveApiKey(context, "synthetic-key", true);
            OnlineFavoriteClient.sessionIdentity(context);
        } finally {
            releaseStorage.countDown();
        }
        awaitStorage();

        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, existingGalleryId));
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, queuedGalleryId));
        org.json.JSONObject persisted = new org.json.JSONObject(context
            .getSharedPreferences("online_favorite_cache", 0).getString("states", "{}"));
        assertEquals(identity, context.getSharedPreferences("online_favorite_cache", 0)
            .getString("identity", null));
        assertTrue(persisted.getBoolean(String.valueOf(existingGalleryId)));
        assertTrue(persisted.getBoolean(String.valueOf(queuedGalleryId)));
    }

    @Test public void clearAccountCacheRemovesOnlyMatchingFavoriteState() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, 41210, true);
        awaitStorage();
        OnlineFavoriteClient.clearAccountCache(context, "another-account");
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 41210));
        OnlineFavoriteClient.clearAccountCache(context, identity);
        awaitStorage();
        assertNull(context.getSharedPreferences("online_favorite_cache", 0).getString("identity", null));
        assertNull(OnlineFavoriteClient.cachedState(context, 41210));
    }

    @Test public void failedAccountClearMustBeCommittedAgainOnRetry() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, 41212, true);
        awaitStorage();
        android.content.SharedPreferences original = context.getSharedPreferences("online_favorite_cache", 0);
        AtomicInteger commits = new AtomicInteger();
        android.content.SharedPreferences failing = (android.content.SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class[]{android.content.SharedPreferences.class}, (proxy, method, args) -> {
                if (!method.getName().equals("edit")) return method.invoke(original, args);
                android.content.SharedPreferences.Editor editor = original.edit();
                return java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class[]{android.content.SharedPreferences.Editor.class}, (editProxy, editMethod, editArgs) -> {
                        Object value = editMethod.invoke(editor, editArgs);
                        if (editMethod.getName().equals("commit")) return commits.incrementAndGet() > 1;
                        return value == editor ? editProxy : value;
                    });
            });
        android.content.Context wrapped = new android.content.ContextWrapper(context) {
            @Override public android.content.Context getApplicationContext() { return this; }
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return "online_favorite_cache".equals(name) ? failing : super.getSharedPreferences(name, mode);
            }
        };
        try {
            OnlineFavoriteClient.clearAccountCache(wrapped, identity);
            org.junit.Assert.fail("A failed commit must prevent switching");
        } catch (IllegalStateException expected) {
            assertNull(original.getString("identity", null));
        }
        OnlineFavoriteClient.clearAccountCache(wrapped, identity);
        assertEquals(2, commits.get());
        assertTrue(original.contains("clear_sync_marker"));
    }

    @Test public void staleMutationCannotRewriteClearedAccountState() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        java.lang.reflect.Field generation = OnlineFavoriteClient.class.getDeclaredField("identityVersion");
        generation.setAccessible(true);
        long staleGeneration = generation.getLong(null);
        OnlineFavoriteClient.clearAccountCache(context, identity);
        android.content.SharedPreferences preferences = context.getSharedPreferences("online_favorite_cache", 0);
        preferences.edit().putString("identity", "other-account").putString("states", "{\"123\":true}").commit();
        java.lang.reflect.Method invalidate = OnlineFavoriteClient.class.getDeclaredMethod(
            "removePersistedStateBeforeMutation", android.content.Context.class, String.class, long.class, int.class);
        invalidate.setAccessible(true);
        invalidate.invoke(null, context, identity, staleGeneration, 123);
        assertEquals("other-account", preferences.getString("identity", null));
        assertTrue(new org.json.JSONObject(preferences.getString("states", "{}")).getBoolean("123"));
    }

    @Test public void accountClearWaitsForInProgressStateInvalidation() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, 41213, true);
        awaitStorage();
        android.content.SharedPreferences original = context.getSharedPreferences("online_favorite_cache", 0);
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch clearStarted = new CountDownLatch(1);
        CountDownLatch clearDone = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        android.content.SharedPreferences gated = (android.content.SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class[]{android.content.SharedPreferences.class}, (proxy, method, args) -> {
                if (method.getName().equals("getString") && "states".equals(args[0])) {
                    reading.countDown();
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Timed out waiting for clear");
                }
                return method.invoke(original, args);
            });
        android.content.Context wrapped = new android.content.ContextWrapper(context) {
            @Override public android.content.Context getApplicationContext() { return this; }
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return "online_favorite_cache".equals(name) ? gated : super.getSharedPreferences(name, mode);
            }
        };
        java.lang.reflect.Field generation = OnlineFavoriteClient.class.getDeclaredField("identityVersion");
        generation.setAccessible(true);
        java.lang.reflect.Method invalidate = OnlineFavoriteClient.class.getDeclaredMethod(
            "removePersistedStateBeforeMutation", android.content.Context.class, String.class, long.class, int.class);
        invalidate.setAccessible(true);
        long version = generation.getLong(null);
        Thread mutation = new Thread(() -> {
            try { invalidate.invoke(null, wrapped, identity, version, 41213); }
            catch (Throwable error) { failure.set(error); }
        });
        Thread clearing = new Thread(() -> {
            clearStarted.countDown();
            try { OnlineFavoriteClient.clearAccountCache(context, identity); }
            catch (Throwable error) { failure.set(error); }
            finally { clearDone.countDown(); }
        });
        mutation.start();
        try {
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            clearing.start();
            assertTrue(clearStarted.await(5, TimeUnit.SECONDS));
            assertFalse(clearDone.await(150, TimeUnit.MILLISECONDS));
        } finally {
            release.countDown();
            mutation.join(5000);
            if (clearing.getState() != Thread.State.NEW) clearing.join(5000);
        }
        assertNull(failure.get());
        assertFalse(mutation.isAlive());
        assertFalse(clearing.isAlive());
        assertNull(original.getString("identity", null));
        assertNull(original.getString("states", null));
    }

    @Test public void clearAccountCacheDiscardsQueuedStateWrites() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        awaitStorage();
        java.lang.reflect.Field field = OnlineFavoriteClient.class.getDeclaredField("storage");
        field.setAccessible(true);
        java.util.concurrent.ExecutorService storage = (java.util.concurrent.ExecutorService) field.get(null);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        storage.execute(() -> {
            blocked.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            OnlineFavoriteClient.rememberState(context, 41211, true);
            OnlineFavoriteClient.clearAccountCache(context, identity);
        } finally {
            release.countDown();
        }
        awaitStorage();
        assertNull(context.getSharedPreferences("online_favorite_cache", 0).getString("identity", null));
        assertNull(OnlineFavoriteClient.cachedState(context, 41211));
    }

    @Test public void cacheUsageReportsCurrentMemoryAndPersistedJsonPayload() throws Exception {
        String uniqueKey = "favorite-cache-usage-" + java.util.UUID.randomUUID();
        AuthStore.saveApiKey(context, uniqueKey, true);
        OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, 99011, true);
        OnlineFavoriteClient.rememberState(context, 99012, false);
        awaitStorage();

        AtomicReference<OnlineFavoriteClient.CacheUsage> result = new AtomicReference<>();
        OnlineFavoriteClient.getCacheUsage(context, result::set);
        awaitStorage();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        OnlineFavoriteClient.CacheUsage usage = result.get();
        assertNotNull(usage);
        assertTrue(usage.available);
        assertTrue(usage.hasAccount);
        assertEquals(2, usage.memoryEntryCount);
        assertEquals(2, usage.persistedEntryCount);
        String statesJson = context.getSharedPreferences("online_favorite_cache", 0)
            .getString("states", "{}");
        String confirmationTimesJson = context.getSharedPreferences("online_favorite_cache", 0)
            .getString("confirmed_at", "{}");
        assertEquals(statesJson.getBytes(StandardCharsets.UTF_8).length
            + confirmationTimesJson.getBytes(StandardCharsets.UTF_8).length, usage.persistedJsonBytes);
        org.json.JSONObject confirmationTimes = new org.json.JSONObject(confirmationTimesJson);
        assertTrue(confirmationTimes.getLong("99011") > 0);
        assertTrue(confirmationTimes.getLong("99012") > 0);
    }

    @Test public void cacheUsageDropsResultAfterAccountChanges() throws Exception {
        String uniqueKey = "favorite-cache-usage-stale-" + java.util.UUID.randomUUID();
        AuthStore.saveApiKey(context, uniqueKey, true);
        OnlineFavoriteClient.sessionIdentity(context);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        awaitStorage();

        java.lang.reflect.Field field = OnlineFavoriteClient.class.getDeclaredField("storage");
        field.setAccessible(true);
        java.util.concurrent.ExecutorService storage = (java.util.concurrent.ExecutorService) field.get(null);
        CountDownLatch storageBlocked = new CountDownLatch(1);
        CountDownLatch releaseStorage = new CountDownLatch(1);
        storage.submit(() -> {
            storageBlocked.countDown();
            try {
                releaseStorage.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(storageBlocked.await(5, TimeUnit.SECONDS));

        try {
            AtomicReference<OnlineFavoriteClient.CacheUsage> result = new AtomicReference<>();
            OnlineFavoriteClient.getCacheUsage(context, result::set);
            AuthStore.saveApiKey(context, "favorite-cache-usage-other", true);
            OnlineFavoriteClient.sessionIdentity(context);
            releaseStorage.countDown();
            awaitStorage();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNull(result.get());
        } finally {
            releaseStorage.countDown();
        }
    }

    private void awaitStorage() throws Exception {
        java.lang.reflect.Field field = OnlineFavoriteClient.class.getDeclaredField("storage");
        field.setAccessible(true);
        ((java.util.concurrent.ExecutorService) field.get(null)).submit(() -> {}).get(15, TimeUnit.SECONDS);
    }

    @Test public void favoriteListSnapshotRespectsAccountAndSubsequentChanges() {
        OnlineFavoriteClient.FavoriteListSnapshot first = OnlineFavoriteClient.beginFavoriteList(context);
        OnlineFavoriteClient.acceptFavoriteList(context, first, java.util.Arrays.asList(301, 302));
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 301));
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 302));
        assertNull(OnlineFavoriteClient.cachedState(context, 303));

        OnlineFavoriteClient.FavoriteListSnapshot stale = OnlineFavoriteClient.beginFavoriteList(context);
        OnlineFavoriteClient.rememberState(context, 301, false);
        OnlineFavoriteClient.acceptFavoriteList(context, stale, Collections.singletonList(301));
        assertEquals(Boolean.FALSE, OnlineFavoriteClient.cachedState(context, 301));

        OnlineFavoriteClient.FavoriteListSnapshot oldAccount = OnlineFavoriteClient.beginFavoriteList(context);
        AuthStore.saveApiKey(context, "other-account", true);
        OnlineFavoriteClient.acceptFavoriteList(context, oldAccount, Collections.singletonList(304));
        assertNull(OnlineFavoriteClient.cachedState(context, 304));
        AuthStore.saveApiKey(context, "synthetic-key", true);
        OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.acceptFavoriteList(context, oldAccount, Collections.singletonList(304));
        assertNull(OnlineFavoriteClient.cachedState(context, 304));
    }

    @Test public void favoriteListDoesNotOverwriteAnInFlightMutation() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OnlineFavoriteClient.rememberState(context, 305, true);
        awaitStorage();
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 305, client(chain -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out waiting for test");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException(exception);
            }
            return response(chain, 200, "{\"favorited\":false}");
        }), outcome);
        try {
            boolean requestEntered = entered.await(15, TimeUnit.SECONDS);
            assertTrue("Request did not enter; failed=" + outcome.failed + ", done="
                + (outcome.done.getCount() == 0) + ", cached="
                + OnlineFavoriteClient.cachedState(context, 305), requestEntered);
            OnlineFavoriteClient.FavoriteListSnapshot snapshot = OnlineFavoriteClient.beginFavoriteList(context);
            OnlineFavoriteClient.acceptFavoriteList(context, snapshot, Collections.singletonList(306));
            assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 306));
            release.countDown();
            outcome.await();
            OnlineFavoriteClient.acceptFavoriteList(context, snapshot, Collections.singletonList(305));
            assertEquals(Boolean.FALSE, OnlineFavoriteClient.cachedState(context, 305));
        } finally {
            release.countDown();
        }
    }

    @Test public void favoriteListKeepsUnaffectedItemsAfterAnOverlappingChange() {
        OnlineFavoriteClient.FavoriteListSnapshot snapshot = OnlineFavoriteClient.beginFavoriteList(context);
        OnlineFavoriteClient.rememberState(context, 307, false);
        OnlineFavoriteClient.acceptFavoriteList(context, snapshot, java.util.Arrays.asList(307, 308));
        assertEquals(Boolean.FALSE, OnlineFavoriteClient.cachedState(context, 307));
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 308));
    }

    @Test public void oldFavoriteListIsRejectedWhenChangeHistoryIsEvicted() {
        OnlineFavoriteClient.FavoriteListSnapshot snapshot = OnlineFavoriteClient.beginFavoriteList(context);
        for (int id = 10000; id < 10513; id++) OnlineFavoriteClient.rememberState(context, id, false);
        OnlineFavoriteClient.acceptFavoriteList(context, snapshot, java.util.Arrays.asList(10000, 20000));
        assertNull(OnlineFavoriteClient.cachedState(context, 10000));
        assertNull(OnlineFavoriteClient.cachedState(context, 20000));
    }

    @Test public void configuredCapacityExpandsCacheAndTrimsItWhenReduced() throws Exception {
        context.getSharedPreferences("Settings", 0).edit()
            .putString(context.getString(R.string.preference_key_online_favorite_state_limit), "2048").commit();
        for (int id = 70000; id < 70600; id++) OnlineFavoriteClient.rememberState(context, id, true);
        awaitStorage();

        assertTrue(OnlineFavoriteClient.cachedStateCount(context) >= 600);

        OnlineFavoriteClient.applyCacheCapacity(context, "512");
        assertEquals("2048", context.getSharedPreferences("Settings", 0).getString(
            context.getString(R.string.preference_key_online_favorite_state_limit), null));
        assertEquals(512, OnlineFavoriteClient.cachedStateCount(context));

        context.getSharedPreferences("Settings", 0).edit()
            .putString(context.getString(R.string.preference_key_online_favorite_state_limit), "512").commit();
        awaitStorage();
        org.json.JSONObject persisted = new org.json.JSONObject(context
            .getSharedPreferences("online_favorite_cache", 0).getString("states", "{}"));
        assertEquals(512, persisted.length());
        org.json.JSONObject confirmationTimes = new org.json.JSONObject(context
            .getSharedPreferences("online_favorite_cache", 0).getString("confirmed_at", "{}"));
        assertEquals(persisted.length(), confirmationTimes.length());
        java.util.Iterator<String> ids = persisted.keys();
        while (ids.hasNext()) {
            String id = ids.next();
            assertTrue(confirmationTimes.getLong(id) > 0);
        }
    }

    @Test public void authenticatedFavoriteListSeedsOnlySuccessfulCurrentAccountResults() throws Exception {
        OkHttpClient previous = Global.client;
        try {
            Global.client = client(chain -> response(chain, 200,
                "{\"num_pages\":1,\"result\":[{\"id\":401,\"media_id\":\"1\",\"num_pages\":1}]}"));
            InspectorV3 list = InspectorV3.favoriteInspector(context, null, 1, null);
            assertTrue(list.createDocument());
            list.parseDocument();
            assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 401));

            Global.client = client(chain -> response(chain, 500,
                "{\"num_pages\":1,\"result\":[{\"id\":402,\"media_id\":\"1\",\"num_pages\":1}]}"));
            list = InspectorV3.favoriteInspector(context, null, 1, null);
            assertFalse(list.createDocument());
            list.parseDocument();
            assertNull(OnlineFavoriteClient.cachedState(context, 402));

            Global.client = client(chain -> {
                AuthStore.saveApiKey(context, "new-list-account", true);
                return response(chain, 200,
                    "{\"num_pages\":1,\"result\":[{\"id\":403,\"media_id\":\"1\",\"num_pages\":1}]}");
            });
            list = InspectorV3.favoriteInspector(context, null, 1, null);
            try {
                list.createDocument();
                org.junit.Assert.fail("A response from a previous account must be rejected");
            } catch (IOException expected) {
                assertEquals("API operation expired", expected.getMessage());
            }
            assertNull(OnlineFavoriteClient.cachedState(context, 403));

            AuthStore.saveApiKey(context, "first-list-account", true);
            Global.client = client(chain -> {
                AuthStore.saveApiKey(context, "other-list-account", true);
                AuthStore.saveApiKey(context, "first-list-account", true);
                return response(chain, 200, "{\"num_pages\":1,\"result\":[]}");
            });
            list = InspectorV3.favoriteInspector(context, null, 1, null);
            try {
                list.createDocument();
                org.junit.Assert.fail("An earlier generation of the same identity must be rejected");
            } catch (IOException expected) {
                assertEquals("API operation expired", expected.getMessage());
                assertFalse(list.isFavoriteIdentityCurrent());
            }
        } finally {
            Global.client = previous;
        }
    }

    @Test public void cachedFavoritePageIsDeliveredBeforeOfflineFailureWithoutChangingState() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        pageStore.clearAccount(identity);
        pageStore.close();

        OkHttpClient previous = Global.client;
        try {
            Global.client = client(chain -> response(chain, 200,
                "{\"num_pages\":2,\"result\":[{\"id\":401,\"media_id\":\"1\","
                    + "\"thumbnail\":\"g/1.jpg\",\"english_title\":\"Saved page\",\"num_pages\":1}]}"));
            List<String> firstEvents = Collections.synchronizedList(new ArrayList<>());
            runFavoriteInspector(firstEvents, new AtomicInteger(-1));
            assertEquals(Collections.singletonList("fresh"), firstEvents);
            pageStore = OnlineFavoritePageStore.open(context);
            OnlineFavoritePageStore.CacheMetrics beforeOfflineRefresh = pageStore.cacheMetrics();
            pageStore.close();

            OnlineFavoriteClient.rememberState(context, 401, false);
            Global.client = client(chain -> { throw new IOException("synthetic offline failure"); });
            List<String> offlineEvents = Collections.synchronizedList(new ArrayList<>());
            AtomicInteger cachedGalleryId = new AtomicInteger(-1);
            runFavoriteInspector(offlineEvents, cachedGalleryId);

            assertEquals(java.util.Arrays.asList("cache", "failure"), offlineEvents);
            assertEquals(401, cachedGalleryId.get());
            assertEquals(Boolean.FALSE, OnlineFavoriteClient.cachedState(context, 401));
            pageStore = OnlineFavoritePageStore.open(context);
            OnlineFavoritePageStore.CacheMetrics afterOfflineRefresh = pageStore.cacheMetrics();
            assertEquals(beforeOfflineRefresh.cacheHits + 1, afterOfflineRefresh.cacheHits);
            assertEquals(beforeOfflineRefresh.refreshFailures + 1, afterOfflineRefresh.refreshFailures);
            pageStore.close();
        } finally {
            Global.client = previous;
        }
    }

    @Test public void cachedFavoritePageRefreshesFromNetworkAndReplacesStoredPage() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        pageStore.clearAccount(identity);
        OnlineFavoritePageStore.Request write = pageStore.beginRequest(identity, url);
        assertTrue(pageStore.save(write,
            "{\"num_pages\":2,\"result\":[{\"id\":410,\"media_id\":\"1\","
                + "\"english_title\":\"Cached\",\"num_pages\":1}]}", 2, 100));
        pageStore.finishRequest(write);
        OnlineFavoritePageStore.CacheMetrics beforeRefresh = pageStore.cacheMetrics();
        pageStore.close();
        OnlineFavoriteClient.rememberState(context, 410, false);

        OkHttpClient previous = Global.client;
        try {
            AtomicInteger networkCalls = new AtomicInteger();
            Global.client = client(chain -> {
                networkCalls.incrementAndGet();
                return response(chain, 200,
                    "{\"num_pages\":3,\"result\":[{\"id\":411,\"media_id\":\"2\","
                        + "\"english_title\":\"Fresh\",\"num_pages\":1}]} ");
            });

            List<String> events = Collections.synchronizedList(new ArrayList<>());
            AtomicInteger cachedGalleryId = new AtomicInteger(-1);
            AtomicInteger freshGalleryId = new AtomicInteger(-1);
            runFavoriteInspector(events, cachedGalleryId, freshGalleryId);

            assertEquals(java.util.Arrays.asList("cache", "fresh"), events);
            assertEquals(1, networkCalls.get());
            assertEquals(410, cachedGalleryId.get());
            assertEquals(411, freshGalleryId.get());
            assertEquals(Boolean.FALSE, OnlineFavoriteClient.cachedState(context, 410));

            pageStore = OnlineFavoritePageStore.open(context);
            OnlineFavoritePageStore.Request read = pageStore.beginRequest(identity, url);
            OnlineFavoritePageStore.CachedPage cached = pageStore.load(read, System.currentTimeMillis());
            assertNotNull(cached);
            assertTrue(cached.syncedAt > 100);
            assertEquals(3, cached.pageCount);
            assertEquals(411, new org.json.JSONObject(cached.payload)
                .getJSONArray("result").getJSONObject(0).getInt("id"));
            OnlineFavoritePageStore.CacheMetrics afterRefresh = pageStore.cacheMetrics();
            assertEquals(beforeRefresh.cacheHits + 1, afterRefresh.cacheHits);
            assertEquals(beforeRefresh.refreshSuccesses + 1, afterRefresh.refreshSuccesses);
            pageStore.finishRequest(read);
            pageStore.close();
        } finally {
            Global.client = previous;
        }
    }

    @Test public void concurrentFirstPageSharesReadAndInvalidatesLaterPages() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String firstUrl = "https://nhentai.net/api/v2/favorites?page=1";
        String secondUrl = "https://nhentai.net/api/v2/favorites?page=2";
        String oldFirst = "{\"num_pages\":2,\"result\":[{\"id\":601,\"media_id\":\"1\",\"num_pages\":1}]}";
        String oldSecond = "{\"num_pages\":2,\"result\":[{\"id\":602,\"media_id\":\"1\",\"num_pages\":1}]}";
        String newFirst = "{\"num_pages\":2,\"result\":[{\"id\":603,\"media_id\":\"1\",\"num_pages\":1}]}";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        pageStore.clearAccount(identity);
        OnlineFavoritePageStore.Request firstWrite = pageStore.beginRequest(identity, firstUrl);
        assertTrue(pageStore.save(firstWrite, oldFirst, 2, 100));
        pageStore.finishRequest(firstWrite);
        OnlineFavoritePageStore.Request secondWrite = pageStore.beginRequest(identity, secondUrl);
        assertTrue(pageStore.save(secondWrite, oldSecond, 2, 100));
        pageStore.finishRequest(secondWrite);
        pageStore.close();

        OkHttpClient previous = Global.client;
        CountDownLatch olderStarted = new CountDownLatch(1);
        CountDownLatch newerJoined = new CountDownLatch(1);
        CountDownLatch releaseOlder = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger olderDelivered = new AtomicInteger(-1);
        AtomicInteger newerDelivered = new AtomicInteger(-1);
        try {
            Global.client = client(chain -> {
                if (calls.incrementAndGet() == 1) {
                    olderStarted.countDown();
                    try {
                        if (!releaseOlder.await(10, TimeUnit.SECONDS)) throw new IOException("fixture timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IOException(error);
                    }
                    return response(chain, 200, newFirst);
                }
                throw new IOException("Unexpected duplicate list request");
            });
            InspectorV3 older = InspectorV3.favoriteInspector(context, null, 1,
                new InspectorV3.DefaultInspectorResponse() {
                    @Override public void onSuccess(List<com.theskyc.nreader.api.components.GenericGallery> galleries) {
                        olderDelivered.set(galleries.get(0).getId());
                    }
                });
            InspectorV3 newer = InspectorV3.favoriteInspector(context, null, 1,
                new InspectorV3.DefaultInspectorResponse() {
                    @Override public void onSuccess(List<com.theskyc.nreader.api.components.GenericGallery> galleries) {
                        newerDelivered.set(galleries.get(0).getId());
                    }
                });
            newer.setListRequestJoinedCallback(newerJoined::countDown);
            older.start();
            assertTrue(olderStarted.await(5, TimeUnit.SECONDS));
            newer.start();
            assertTrue("Newer Inspector did not join the shared request", newerJoined.await(5, TimeUnit.SECONDS));
            releaseOlder.countDown();
            newer.join(10000);
            older.join(10000);
            assertFalse(newer.isAlive());
            assertFalse(older.isAlive());
            assertEquals(1, calls.get());
            assertTrue(olderDelivered.get() == -1 || olderDelivered.get() == 603);
            assertFalse(older.isFavoritePageDeliveryCurrent());
            assertTrue(newer.isFavoritePageDeliveryCurrent());
            assertEquals(603, newerDelivered.get());

            pageStore = OnlineFavoritePageStore.open(context);
            try {
                OnlineFavoritePageStore.Request read = pageStore.beginRequest(identity, secondUrl);
                assertNull(pageStore.load(read, System.currentTimeMillis()));
                pageStore.finishRequest(read);
            } finally {
                pageStore.close();
            }
        } finally {
            releaseOlder.countDown();
            Global.client = previous;
        }
    }

    @Test public void failedFirstPageCacheTransactionDoesNotDeliverChangedNetworkPage() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String firstUrl = "https://nhentai.net/api/v2/favorites?page=1";
        String secondUrl = "https://nhentai.net/api/v2/favorites?page=2";
        String first = "{\"num_pages\":2,\"result\":[{\"id\":611,\"media_id\":\"1\",\"num_pages\":1}]}";
        String second = "{\"num_pages\":2,\"result\":[{\"id\":612,\"media_id\":\"1\",\"num_pages\":1}]}";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        OkHttpClient previous = Global.client;
        android.database.sqlite.SQLiteDatabase rawDatabase = null;
        try {
            pageStore.clearAccount(identity);
            OnlineFavoritePageStore.Request firstWrite = pageStore.beginRequest(identity, firstUrl);
            assertTrue(pageStore.save(firstWrite, first, 2, 100));
            pageStore.finishRequest(firstWrite);
            OnlineFavoritePageStore.Request secondWrite = pageStore.beginRequest(identity, secondUrl);
            assertTrue(pageStore.save(secondWrite, second, 2, 100));
            pageStore.finishRequest(secondWrite);
            java.lang.reflect.Field databaseField = OnlineFavoritePageStore.class.getDeclaredField("database");
            databaseField.setAccessible(true);
            rawDatabase = (android.database.sqlite.SQLiteDatabase) databaseField.get(pageStore);
            rawDatabase.execSQL("CREATE TRIGGER fail_favorite_network_insert BEFORE INSERT ON OnlineFavoritePages "
                + "BEGIN SELECT RAISE(ABORT, 'test failure'); END");
            Global.client = client(chain -> response(chain, 200,
                "{\"num_pages\":2,\"result\":[{\"id\":613,\"media_id\":\"1\",\"num_pages\":1}]}"));

            List<String> events = Collections.synchronizedList(new ArrayList<>());
            AtomicInteger cachedId = new AtomicInteger(-1);
            AtomicInteger freshId = new AtomicInteger(-1);
            runFavoriteInspector(events, cachedId, freshId);

            assertEquals(java.util.Arrays.asList("cache", "failure"), events);
            assertEquals(611, cachedId.get());
            assertEquals(-1, freshId.get());
            OnlineFavoritePageStore.Request read = pageStore.beginRequest(identity, secondUrl);
            assertNotNull(pageStore.load(read, System.currentTimeMillis()));
            pageStore.finishRequest(read);
        } finally {
            if (rawDatabase != null) rawDatabase.execSQL("DROP TRIGGER IF EXISTS fail_favorite_network_insert");
            pageStore.close();
            Global.client = previous;
        }
    }

    @Test public void unavailableFavoriteCacheStillDeliversVerifiedFirstPageFromNetwork() throws Exception {
        unavailableFavoriteCacheDeliversVerifiedNetworkPage(1);
    }

    @Test public void unavailableFavoriteCacheStillDeliversVerifiedLaterPageFromNetwork() throws Exception {
        unavailableFavoriteCacheDeliversVerifiedNetworkPage(2);
    }

    private void unavailableFavoriteCacheDeliversVerifiedNetworkPage(int page) throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String secondUrl = "https://nhentai.net/api/v2/favorites?page=2";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(context);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request write = store.beginRequest(identity, secondUrl);
        assertTrue(store.save(write,
            "{\"num_pages\":2,\"result\":[{\"id\":621,\"media_id\":\"1\",\"num_pages\":1}]}", 2, 100));
        store.finishRequest(write);
        store.close();
        java.nio.file.Path database = com.theskyc.nreader.components.cache.CacheDirectories
            .favoritePageCache(context).toPath().resolve("pages.db");
        java.nio.file.Path backup = database.resolveSibling("pages.db.fixture-backup");
        OkHttpClient previous = Global.client;
        boolean moved = false;
        boolean directoryCreated = false;
        try {
            java.nio.file.Files.move(database, backup);
            moved = true;
            java.nio.file.Files.createDirectory(database);
            directoryCreated = true;
            AtomicInteger networkCalls = new AtomicInteger();
            Global.client = client(chain -> {
                networkCalls.incrementAndGet();
                return response(chain, 200,
                    "{\"num_pages\":2,\"result\":[{\"id\":622,\"media_id\":\"1\",\"num_pages\":1}]}");
            });
            List<String> events = Collections.synchronizedList(new ArrayList<>());
            AtomicInteger freshId = new AtomicInteger(-1);
            runFavoriteInspector(events, new AtomicInteger(-1), freshId, page);
            assertEquals(Collections.singletonList("fresh"), events);
            assertEquals(622, freshId.get());
            assertEquals(1, networkCalls.get());
        } finally {
            Global.client = previous;
            if (directoryCreated) java.nio.file.Files.delete(database);
            if (moved) java.nio.file.Files.move(backup, database);
        }

        store = OnlineFavoritePageStore.open(context);
        try {
            OnlineFavoritePageStore.Request read = store.beginRequest(identity, secondUrl);
            OnlineFavoritePageStore.CachedPage preserved = store.load(read, 200);
            assertNotNull(preserved);
            assertTrue(preserved.payload.contains("621"));
            store.finishRequest(read);
        } finally {
            store.close();
        }
    }

    @Test public void unreadableMutationJournalPreventsNetworkOnlyFavoriteFallback() throws Exception {
        OnlineFavoritePageStore.open(context).close();
        context.deleteDatabase("online_favorite_mutations.db");
        java.nio.file.Path journal = context.getDatabasePath("online_favorite_mutations.db").toPath();
        java.nio.file.Files.write(journal, "invalid journal fixture".getBytes(StandardCharsets.UTF_8));

        java.nio.file.Path database = com.theskyc.nreader.components.cache.CacheDirectories
            .favoritePageCache(context).toPath().resolve("pages.db");
        java.nio.file.Path backup = database.resolveSibling("pages.db.fixture-backup");
        OkHttpClient previous = Global.client;
        boolean moved = false;
        boolean directoryCreated = false;
        try {
            java.nio.file.Files.move(database, backup);
            moved = true;
            java.nio.file.Files.createDirectory(database);
            directoryCreated = true;

            AtomicInteger networkCalls = new AtomicInteger();
            Global.client = client(chain -> {
                networkCalls.incrementAndGet();
                return response(chain, 200, "{\"num_pages\":1,\"result\":[]}");
            });
            List<String> events = Collections.synchronizedList(new ArrayList<>());
            runFavoriteInspector(events, new AtomicInteger(-1), new AtomicInteger(-1), 1);

            assertEquals(Collections.singletonList("failure"), events);
            assertEquals(0, networkCalls.get());
            assertTrue(java.util.Arrays.equals("invalid journal fixture".getBytes(StandardCharsets.UTF_8),
                java.nio.file.Files.readAllBytes(journal)));
        } finally {
            Global.client = previous;
            if (directoryCreated) java.nio.file.Files.delete(database);
            if (moved) java.nio.file.Files.move(backup, database);
            context.deleteDatabase("online_favorite_mutations.db");
            OnlineFavoritePageStore.open(context).close();
        }
    }

    @Test public void networkOnlyFavoriteRequestIsRejectedWhileMutationIntentIsPending() {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore.Mutation mutation = OnlineFavoritePageStore.beginMutation(context, identity);
        try {
            assertNull(OnlineFavoritePageStore.beginNetworkOnlyRequest(context, identity, url));
        } finally {
            OnlineFavoritePageStore.finishMutation(context, mutation, false);
        }
        OnlineFavoritePageStore.Request request = OnlineFavoritePageStore.beginNetworkOnlyRequest(context, identity, url);
        assertNotNull(request);
        assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(request));
        OnlineFavoritePageStore.Mutation secondMutation = OnlineFavoritePageStore.beginMutation(context, identity);
        assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(request));
        OnlineFavoritePageStore.finishMutation(context, secondMutation, false);
        OnlineFavoritePageStore.finishNetworkOnlyRequest(request);
    }

    @Test public void successfulFavoriteMutationInvalidatesThatAccountsCachedPages() throws Exception {
        AuthStore.saveApiKey(context, "favorite-page-test-key", true);
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        pageStore.clearAccount(identity);
        OnlineFavoritePageStore.Request write = pageStore.beginRequest(identity, url);
        assertTrue(pageStore.save(write,
            "{\"result\":[{\"id\":402,\"media_id\":\"1\",\"english_title\":\"Saved\"}]}", 1, 100));
        pageStore.finishRequest(write);
        pageStore.close();
        OnlineFavoriteClient.rememberState(context, 402, true);

        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 402, client(chain -> {
            assertEquals("DELETE", chain.request().method());
            return response(chain, 200, "{\"favorited\":false}");
        }), outcome);
        outcome.await();
        assertEquals(Boolean.FALSE, outcome.value);

        pageStore = OnlineFavoritePageStore.open(context);
        awaitPageCount(pageStore, identity, 0);
        OnlineFavoritePageStore.Request read = pageStore.beginRequest(identity, url);
        assertNull(pageStore.load(read, 200));
        pageStore.finishRequest(read);
        pageStore.close();
    }

    @Test public void uncertainFavoriteMutationInvalidatesPagesForItsAccount() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String otherIdentity = "other-account-fixture";
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        try {
            pageStore.clearAccount(identity);
            pageStore.clearAccount(otherIdentity);
            OnlineFavoritePageStore.Request write = pageStore.beginRequest(identity, url);
            assertTrue(pageStore.save(write,
                "{\"result\":[{\"id\":403,\"media_id\":\"1\"}]}", 1, 100));
            pageStore.finishRequest(write);
            write = pageStore.beginRequest(otherIdentity, url);
            assertTrue(pageStore.save(write,
                "{\"result\":[{\"id\":404,\"media_id\":\"1\"}]}", 1, 100));
            pageStore.finishRequest(write);
            OnlineFavoritePageStore.Request pending = pageStore.beginRequest(identity, url);
            OnlineFavoriteClient.rememberState(context, 403, true);

            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, 403, client(chain -> {
                assertEquals("DELETE", chain.request().method());
                throw new IOException("Response lost after mutation");
            }), outcome);
            outcome.await();

            assertTrue(outcome.failed);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(pending));
            assertNull(OnlineFavoriteClient.cachedState(context, 403));
            awaitPageCount(pageStore, identity, 0);
            assertEquals(1, pageStore.stats(otherIdentity).pageCount);
            pageStore.finishRequest(pending);
            pageStore.clearAccount(otherIdentity);
        } finally {
            pageStore.close();
        }
    }

    @Test public void rejectedFavoriteMutationKeepsCachedPages() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        try {
            pageStore.clearAccount(identity);
            OnlineFavoritePageStore.Request write = pageStore.beginRequest(identity, url);
            assertTrue(pageStore.save(write,
                "{\"result\":[{\"id\":405,\"media_id\":\"1\"}]}", 1, 100));
            pageStore.finishRequest(write);
            OnlineFavoritePageStore.Request pending = pageStore.beginRequest(identity, url);
            OnlineFavoriteClient.rememberState(context, 405, true);

            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, 405, client(chain -> response(chain, 403, "{}")), outcome);
            outcome.await();

            assertTrue(outcome.failed);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(pending));
            pageStore.finishRequest(pending);
            OnlineFavoritePageStore.Request afterRejection = pageStore.beginRequest(identity, url);
            assertNotNull(pageStore.load(afterRejection, 200));
            pageStore.finishRequest(afterRejection);
        } finally {
            pageStore.close();
        }
    }

    @Test public void persistedGalleryStateIsRemovedBeforeMutationIsSent() throws Exception {
        int galleryId = 41200;
        int otherGalleryId = 41201;
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        OnlineFavoriteClient.rememberState(context, otherGalleryId, true);
        awaitStorage();
        Outcome outcome = new Outcome();
        AtomicReference<String> beforeRequest = new AtomicReference<>();
        AtomicReference<String> beforeRequestTimes = new AtomicReference<>();
        OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
            beforeRequest.set(context.getSharedPreferences("online_favorite_cache", 0).getString("states", "{}"));
            beforeRequestTimes.set(context.getSharedPreferences("online_favorite_cache", 0)
                .getString("confirmed_at", "{}"));
            return response(chain, 200, "{\"favorited\":false}");
        }), outcome);
        outcome.await();
        assertFalse(outcome.failed);
        org.json.JSONObject before = new org.json.JSONObject(beforeRequest.get());
        assertFalse(before.has(Integer.toString(galleryId)));
        assertTrue(before.getBoolean(Integer.toString(otherGalleryId)));
        org.json.JSONObject beforeTimes = new org.json.JSONObject(beforeRequestTimes.get());
        assertFalse(beforeTimes.has(Integer.toString(galleryId)));
        assertTrue(beforeTimes.has(Integer.toString(otherGalleryId)));
        awaitStorage();
        org.json.JSONObject saved = new org.json.JSONObject(context
            .getSharedPreferences("online_favorite_cache", 0).getString("states", "{}"));
        assertFalse(saved.getBoolean(Integer.toString(galleryId)));
    }

    @Test public void failedStateCommitPreventsRemoteMutation() throws Exception {
        int galleryId = 41205;
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        awaitStorage();
        android.content.SharedPreferences original = context.getSharedPreferences("online_favorite_cache", 0);
        android.content.SharedPreferences failing = (android.content.SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class[]{android.content.SharedPreferences.class}, (proxy, method, args) -> {
                if (!method.getName().equals("edit")) return method.invoke(original, args);
                android.content.SharedPreferences.Editor editor = original.edit();
                return java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class[]{android.content.SharedPreferences.Editor.class}, (editProxy, editMethod, editArgs) -> {
                        if (editMethod.getName().equals("commit")) return false;
                        Object value = editMethod.invoke(editor, editArgs);
                        return value == editor ? editProxy : value;
                    });
            });
        android.content.Context failingContext = new android.content.ContextWrapper(context) {
            @Override public android.content.Context getApplicationContext() { return this; }
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return "online_favorite_cache".equals(name) ? failing : super.getSharedPreferences(name, mode);
            }
        };
        java.lang.reflect.Field generation = OnlineFavoriteClient.class.getDeclaredField("identityVersion");
        generation.setAccessible(true);
        java.lang.reflect.Method start = OnlineFavoriteClient.class.getDeclaredMethod("startMutation",
            android.content.Context.class, int.class, boolean.class, String.class, long.class,
            OkHttpClient.class, OnlineFavoriteClient.Result.class);
        start.setAccessible(true);
        AtomicInteger calls = new AtomicInteger();
        Outcome outcome = new Outcome();
        start.invoke(null, failingContext, galleryId, true, identity, generation.getLong(null), client(chain -> {
            calls.incrementAndGet();
            return response(chain, 200, "{\"favorited\":false}");
        }), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertEquals(0, calls.get());
        assertTrue(new org.json.JSONObject(original.getString("states", "{}"))
            .getBoolean(Integer.toString(galleryId)));
        try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
            assertTrue(journal.pending().isEmpty());
        }
    }

    @Test public void concurrentCacheWritesDoNotRestoreStateDuringMutation() throws Exception {
        int galleryId = 41202;
        int otherGalleryId = 41203;
        OnlineFavoriteMutationJournal.open(context).close();
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        awaitStorage();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Outcome outcome = new Outcome();
        try {
            OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
                started.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Fixture timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return response(chain, 403, "{}");
            }), outcome);
            boolean requestStarted = started.await(5, TimeUnit.SECONDS);
            assertTrue("Mutation did not start; failed=" + outcome.failed + ", done=" + (outcome.done.getCount() == 0)
                + ", state=" + OnlineFavoriteClient.cachedState(context, galleryId), requestStarted);
            OnlineFavoriteClient.rememberState(context, otherGalleryId, true);
            awaitStorage();
            org.json.JSONObject during = new org.json.JSONObject(context
                .getSharedPreferences("online_favorite_cache", 0).getString("states", "{}"));
            assertFalse(during.has(Integer.toString(galleryId)));
            assertTrue(during.getBoolean(Integer.toString(otherGalleryId)));
            release.countDown();
            outcome.await();
            assertTrue(outcome.failed);
            awaitStorage();
            org.json.JSONObject after = new org.json.JSONObject(context
                .getSharedPreferences("online_favorite_cache", 0).getString("states", "{}"));
            assertTrue(after.getBoolean(Integer.toString(galleryId)));
        } finally {
            release.countDown();
        }
    }

    @Test public void switchingAwayAndBackDoesNotReleaseAnActiveGalleryMutation() throws Exception {
        int galleryId = 41204;
        OnlineFavoriteMutationJournal.open(context).close();
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        awaitStorage();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Outcome first = new Outcome();
        try {
            OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
                started.countDown();
                try {
                    if (!release.await(30, TimeUnit.SECONDS)) throw new IOException("Fixture timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return response(chain, 200, "{\"favorited\":false}");
            }), first);
            assertTrue(started.await(15, TimeUnit.SECONDS));
            AuthStore.saveApiKey(context, "another-cache-account", true);
            OnlineFavoriteClient.sessionIdentity(context);
            AuthStore.saveApiKey(context, "synthetic-key", true);
            OnlineFavoriteClient.sessionIdentity(context);
            awaitStorage();

            OnlineFavoriteClient.FavoriteListSnapshot list = OnlineFavoriteClient.beginFavoriteList(context);
            OnlineFavoriteClient.acceptFavoriteList(context, list, Collections.singletonList(galleryId));
            OnlineFavoriteClient.rememberState(context, galleryId + 1, true);
            awaitStorage();
            org.json.JSONObject during = new org.json.JSONObject(context
                .getSharedPreferences("online_favorite_cache", 0).getString("states", "{}"));
            assertFalse(during.has(Integer.toString(galleryId)));
            assertNull(OnlineFavoriteClient.cachedState(context, galleryId));

            AtomicInteger secondCalls = new AtomicInteger();
            Outcome second = new Outcome();
            OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
                secondCalls.incrementAndGet();
                return response(chain, 200, "{\"favorited\":false}");
            }), second);
            second.await();
            assertTrue(second.failed);
            assertEquals(0, secondCalls.get());
            release.countDown();
            first.await();
            assertTrue(first.failed);
            awaitStorage();
            assertNull(OnlineFavoriteClient.cachedState(context, galleryId));
        } finally {
            release.countDown();
        }
    }

    @Test public void mutationIntentIsDurableBeforeRequestAndRetiredAfterCompletion() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        int galleryId = 412;
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
            assertEquals("DELETE", chain.request().method());
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
                assertEquals(1, journal.pending().size());
            }
            OnlineFavoritePageStore duringMutation = OnlineFavoritePageStore.open(context);
            try {
                OnlineFavoritePageStore.Request blocked = duringMutation.beginRequest(identity,
                    "https://nhentai.net/api/v2/favorites?page=1");
                assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
                duringMutation.finishRequest(blocked);
            } finally {
                duringMutation.close();
            }
            return response(chain, 200, "{\"favorited\":false}");
        }), outcome);
        outcome.await();
        assertFalse(outcome.failed);
        try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
            assertTrue(journal.pending().isEmpty());
        }
    }

    @Test public void failedIntentWriteDoesNotSendMutation() throws Exception {
        int galleryId = 413;
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        try (OnlineFavoriteMutationJournal ignored = OnlineFavoriteMutationJournal.open(context)) {
            // Initialize the fixture journal before installing the failure trigger.
        }
        android.database.sqlite.SQLiteDatabase journal = context.openOrCreateDatabase(
            "online_favorite_mutations.db", 0, null);
        journal.execSQL("CREATE TRIGGER reject_client_intent BEFORE INSERT ON FavoriteMutationIntents "
            + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
        try {
            AtomicInteger calls = new AtomicInteger();
            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
                calls.incrementAndGet();
                return response(chain, 200, "{\"favorited\":false}");
            }), outcome);
            outcome.await();
            assertTrue(outcome.failed);
            assertEquals(0, calls.get());
        } finally {
            journal.execSQL("DROP TRIGGER reject_client_intent");
            journal.close();
        }
    }

    @Test public void concurrentFavoriteChangesKeepBarrierUntilBothFinish() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(context);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
        assertTrue(store.save(write, "{\"result\":[{\"id\":414,\"media_id\":\"1\"}]}", 1, 100));
        store.finishRequest(write);
        OnlineFavoriteClient.rememberState(context, 414, true);
        OnlineFavoriteClient.rememberState(context, 415, true);
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        Outcome first = new Outcome();
        Outcome second = new Outcome();
        try {
            OnlineFavoriteClient.toggle(context, 414, client(chain -> {
                firstStarted.countDown();
                try {
                    if (!releaseFirst.await(5, TimeUnit.SECONDS)) throw new IOException("Fixture timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return response(chain, 403, "{}");
            }), first);
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            OnlineFavoriteClient.toggle(context, 415,
                client(chain -> response(chain, 200, "{\"favorited\":false}")), second);
            second.await();
            assertFalse(second.failed);
            OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
            assertNull(store.load(blocked, 200));
            store.finishRequest(blocked);
            try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(context)) {
                assertEquals(1, journal.pending().size());
            }
            releaseFirst.countDown();
            first.await();
            assertTrue(first.failed);
            OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
            assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(read));
            assertNull(store.load(read, 300));
            store.finishRequest(read);
        } finally {
            releaseFirst.countDown();
            store.close();
        }
    }

    @Test public void uncertainServerResponsesInvalidateCachedPages() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        try {
            for (int index = 0; index < 2; index++) {
                int galleryId = 409 + index;
                int responseCode = index == 0 ? 500 : 200;
                pageStore.clearAccount(identity);
                OnlineFavoritePageStore.Request write = pageStore.beginRequest(identity, url);
                assertTrue(pageStore.save(write,
                    "{\"result\":[{\"id\":" + galleryId + ",\"media_id\":\"1\"}]}", 1, 100));
                pageStore.finishRequest(write);
                OnlineFavoritePageStore.Request pending = pageStore.beginRequest(identity, url);
                OnlineFavoriteClient.rememberState(context, galleryId, true);
                Outcome outcome = new Outcome();
                OnlineFavoriteClient.toggle(context, galleryId,
                    client(chain -> response(chain, responseCode, "{}")), outcome);
                outcome.await();

                assertTrue(outcome.failed);
                assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(pending));
                awaitPageCount(pageStore, identity, 0);
                pageStore.finishRequest(pending);
            }
        } finally {
            pageStore.close();
        }
    }

    @Test public void failedFavoriteStateReadDoesNotInvalidatePages() throws Exception {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        try {
            pageStore.clearAccount(identity);
            OnlineFavoritePageStore.Request write = pageStore.beginRequest(identity, url);
            assertTrue(pageStore.save(write,
                "{\"result\":[{\"id\":406,\"media_id\":\"1\"}]}", 1, 100));
            pageStore.finishRequest(write);
            OnlineFavoritePageStore.Request pending = pageStore.beginRequest(identity, url);
            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, 406, client(chain -> {
                assertEquals("GET", chain.request().method());
                throw new IOException("State read failed");
            }), outcome);
            outcome.await();

            assertTrue(outcome.failed);
            assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(pending));
            assertNotNull(pageStore.load(pending, 200));
            pageStore.finishRequest(pending);
        } finally {
            pageStore.close();
        }
    }

    @Test public void uncertainMutationAfterAccountSwitchInvalidatesOriginalAccount() throws Exception {
        String originalIdentity = OnlineFavoriteClient.sessionIdentity(context);
        String url = "https://nhentai.net/api/v2/favorites?page=1";
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        OnlineFavoritePageStore pageStore = OnlineFavoritePageStore.open(context);
        try {
            pageStore.clearAccount(originalIdentity);
            OnlineFavoritePageStore.Request write = pageStore.beginRequest(originalIdentity, url);
            assertTrue(pageStore.save(write,
                "{\"result\":[{\"id\":407,\"media_id\":\"1\"}]}", 1, 100));
            pageStore.finishRequest(write);
            OnlineFavoritePageStore.Request pending = pageStore.beginRequest(originalIdentity, url);
            OnlineFavoriteClient.rememberState(context, 407, true);
            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, 407, client(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Fixture timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
                return response(chain, 200, "{\"favorited\":false}");
            }), outcome);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            AuthStore.saveApiKey(context, "other-account-fixture-key", true);
            String otherIdentity = OnlineFavoriteClient.sessionIdentity(context);
            pageStore.clearAccount(otherIdentity);
            write = pageStore.beginRequest(otherIdentity, url);
            assertTrue(pageStore.save(write,
                "{\"result\":[{\"id\":408,\"media_id\":\"1\"}]}", 1, 100));
            pageStore.finishRequest(write);
            release.countDown();
            outcome.await();

            assertTrue(outcome.failed);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(pending));
            awaitPageCount(pageStore, originalIdentity, 0);
            assertEquals(1, pageStore.stats(otherIdentity).pageCount);
            pageStore.finishRequest(pending);
            pageStore.clearAccount(otherIdentity);
        } finally {
            release.countDown();
            pageStore.close();
        }
    }

    private static void awaitPageCount(OnlineFavoritePageStore store, String identity, int expected)
        throws InterruptedException {
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(5);
        while (System.currentTimeMillis() < deadline && store.stats(identity).pageCount != expected) {
            Thread.sleep(10);
        }
        assertEquals(expected, store.stats(identity).pageCount);
    }

    private void runFavoriteInspector(List<String> events, AtomicInteger cachedGalleryId) throws Exception {
        runFavoriteInspector(events, cachedGalleryId, new AtomicInteger(-1));
    }

    private void runFavoriteInspector(List<String> events, AtomicInteger cachedGalleryId,
                                      AtomicInteger freshGalleryId) throws Exception {
        runFavoriteInspector(events, cachedGalleryId, freshGalleryId, 1);
    }

    private void runFavoriteInspector(List<String> events, AtomicInteger cachedGalleryId,
                                      AtomicInteger freshGalleryId, int page) throws Exception {
        CountDownLatch ended = new CountDownLatch(1);
        InspectorV3 inspector = InspectorV3.favoriteInspector(context, null, page,
            new InspectorV3.DefaultInspectorResponse() {
                @Override public void onCacheHit(List<com.theskyc.nreader.api.components.GenericGallery> galleries,
                                                 long syncedAt) {
                    events.add("cache");
                    cachedGalleryId.set(galleries.get(0).getId());
                }
                @Override public void onSuccess(List<com.theskyc.nreader.api.components.GenericGallery> galleries) {
                    events.add("fresh");
                    freshGalleryId.set(galleries.get(0).getId());
                }
                @Override public void onFailure(Exception error) {
                    events.add("failure");
                }
                @Override public void onEnd() { ended.countDown(); }
            });
        inspector.start();
        assertTrue(ended.await(5, TimeUnit.SECONDS));
    }

    @Test public void rejectedWriteKeepsConfirmedState() throws Exception {
        OnlineFavoriteClient.rememberState(context, 202, true);
        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 202, client(chain -> {
            methods.add(chain.request().method());
            return response(chain, 429, "");
        }), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertEquals(Collections.singletonList("DELETE"), methods);
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 202));
    }

    @Test public void interceptedRateLimitIsDefinitiveAndKeepsConfirmedState() throws Exception {
        OnlineFavoriteClient.rememberState(context, 2042, true);
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 2042, client(chain -> {
            assertEquals("DELETE", chain.request().method());
            throw new ApiRateLimitException(120000, false);
        }), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertEquals(120000, outcome.rateLimitedMillis);
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, 2042));
    }

    @Test public void failedWriteInvalidatesPreviouslyConfirmedState() throws Exception {
        OnlineFavoriteClient.rememberState(context, 203, true);
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 203, client(chain -> { throw new IOException("synthetic timeout"); }), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertNull(OnlineFavoriteClient.cachedState(context, 203));
    }

    @Test public void contradictoryWriteResultInvalidatesState() throws Exception {
        int galleryId = 8372;
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, galleryId,
            client(chain -> response(chain, 200, "{\"favorited\":true}")), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertNull(OnlineFavoriteClient.cachedState(context, galleryId));
    }

    @Test public void ambiguousWriteResponsesInvalidatePreviouslyConfirmedState() throws Exception {
        int[] statuses = {302, 408, 503};
        for (int status : statuses) {
            int galleryId = 3000 + status;
            OnlineFavoriteClient.rememberState(context, galleryId, true);
            List<String> methods = Collections.synchronizedList(new ArrayList<>());
            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
                methods.add(chain.request().method());
                return response(chain, status, "");
            }), outcome);
            outcome.await();
            assertTrue(outcome.failed);
            assertEquals(Collections.singletonList("DELETE"), methods);
            assertNull(OnlineFavoriteClient.cachedState(context, galleryId));
        }
    }

    @Test public void oversizedWriteResponseLeavesStateUnknown() throws Exception {
        int galleryId = 8123;
        OnlineFavoriteClient.rememberState(context, galleryId, true);
        char[] payload = new char[65537];
        java.util.Arrays.fill(payload, ' ');
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, galleryId,
            client(chain -> response(chain, 200, new String(payload))), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertNull(OnlineFavoriteClient.cachedState(context, galleryId));
    }

    @Test public void writeDoesNotFollowRedirect() throws Exception {
        try (java.net.ServerSocket server = new java.net.ServerSocket(0)) {
            server.setSoTimeout(3000);
            java.util.concurrent.atomic.AtomicInteger requests = new java.util.concurrent.atomic.AtomicInteger();
            Thread responder = new Thread(() -> {
                try {
                    while (requests.get() < 2) {
                        try (java.net.Socket socket = server.accept()) {
                            requests.incrementAndGet();
                            java.io.BufferedReader reader = new java.io.BufferedReader(
                                new java.io.InputStreamReader(socket.getInputStream(), java.nio.charset.StandardCharsets.US_ASCII));
                            String line;
                            while ((line = reader.readLine()) != null && !line.isEmpty()) { }
                            String reply = "HTTP/1.1 307 Temporary Redirect\r\nLocation: /redirected\r\n"
                                + "Content-Length: 0\r\nConnection: close\r\n\r\n";
                            socket.getOutputStream().write(reply.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                            socket.getOutputStream().flush();
                        }
                    }
                } catch (IOException ignored) {
                    // The accept timeout ends the test after the first response.
                }
            });
            responder.start();
            OkHttpClient local = new OkHttpClient.Builder().addInterceptor(chain -> {
                okhttp3.HttpUrl localUrl = chain.request().url().newBuilder()
                    .scheme("http").host("127.0.0.1").port(server.getLocalPort()).build();
                return chain.proceed(chain.request().newBuilder().url(localUrl).build());
            }).build();
            OnlineFavoriteClient.rememberState(context, 8124, true);
            Outcome outcome = new Outcome();
            OnlineFavoriteClient.toggle(context, 8124, local, outcome);
            outcome.await();
            responder.join(5000);
            assertFalse(responder.isAlive());
            assertTrue(outcome.failed);
            assertEquals(1, requests.get());
            assertNull(OnlineFavoriteClient.cachedState(context, 8124));
        }
    }

    @Test public void accountChangeAfterLookupPreventsMutation() throws Exception {
        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        Outcome outcome = new Outcome();
        OnlineFavoriteClient.toggle(context, 204, client(chain -> {
            methods.add(chain.request().method());
            AuthStore.saveApiKey(context, "other-synthetic-key", true);
            return response(chain, 200, "{\"favorited\":false}");
        }), outcome);
        outcome.await();
        assertTrue(outcome.failed);
        assertEquals(Collections.singletonList("GET"), methods);
        assertNull(OnlineFavoriteClient.cachedState(context, 204));
    }

    @Test public void duplicateInFlightToggleDoesNotSendAnotherRequest() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        OnlineFavoriteClient.rememberState(context, 205, false);
        OkHttpClient client = client(chain -> {
            methods.add(chain.request().method());
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out waiting for test");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException(exception);
            }
            return response(chain, 200, "{\"favorited\":true}");
        });
        Outcome first = new Outcome();
        Outcome duplicate = new Outcome();
        try {
            OnlineFavoriteClient.toggle(context, 205, client, first);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            OnlineFavoriteClient.toggle(context, 205, client, duplicate);
            duplicate.await();
            assertTrue(duplicate.failed);
            assertFalse(first.failed);
        } finally {
            release.countDown();
        }
        first.await();
        assertEquals(Collections.singletonList("POST"), methods);
        assertEquals(Boolean.TRUE, first.value);
    }

    @Test public void staleFailureDoesNotClearStateAfterSwitchingAwayAndBack() throws Exception {
        int galleryId = 9135;
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OnlineFavoriteClient.rememberState(context, galleryId, false);
        Outcome outcome = new Outcome();
        try {
            OnlineFavoriteClient.toggle(context, galleryId, client(chain -> {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out waiting for test");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException(exception);
                }
                throw new IOException("Synthetic uncertain result");
            }), outcome);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            AuthStore.saveApiKey(context, "different-fixture-key", true);
            OnlineFavoriteClient.sessionIdentity(context);
            AuthStore.saveApiKey(context, "synthetic-key", true);
            OnlineFavoriteClient.sessionIdentity(context);
            OnlineFavoriteClient.rememberState(context, galleryId, true);
            release.countDown();
            outcome.await();
            assertTrue(outcome.failed);
            assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(context, galleryId));
        } finally {
            release.countDown();
        }
    }

    @Test public void queuedMutationIsRejectedAfterSwitchingAwayAndBack() throws Exception {
        int galleryId = 9136;
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger dispatched = new java.util.concurrent.atomic.AtomicInteger();
        OkHttpClient delayed = new OkHttpClient.Builder().addInterceptor(chain -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out waiting for test");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException(exception);
            }
            return chain.proceed(chain.request());
        }).addInterceptor(new ApiAuthInterceptor(context)).addInterceptor(chain -> {
            dispatched.incrementAndGet();
            return response(chain, 200, "{\"favorited\":true}");
        }).build();
        OnlineFavoriteClient.rememberState(context, galleryId, false);
        Outcome outcome = new Outcome();
        try {
            OnlineFavoriteClient.toggle(context, galleryId, delayed, outcome);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Thread switcher = new Thread(() -> {
                AuthStore.saveApiKey(context, "different-fixture-key", true);
                AuthStore.saveApiKey(context, "synthetic-key", true);
            });
            switcher.start();
            switcher.join(5000);
            assertFalse(switcher.isAlive());
            release.countDown();
            outcome.await();
            assertTrue(outcome.failed);
            assertEquals(0, dispatched.get());
        } finally {
            release.countDown();
        }
    }
}
