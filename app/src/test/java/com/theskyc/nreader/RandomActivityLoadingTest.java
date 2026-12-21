package com.theskyc.nreader;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.appbar.MaterialToolbar;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.async.database.DatabaseHelper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
@LooperMode(LooperMode.Mode.PAUSED)
public class RandomActivityLoadingTest {
    @Test
    public void randomLimitShowsRetryTime() throws Exception {
        verifyRateLimitedRandom(false);
    }

    @Test
    public void randomDetailLimitShowsRetryTime() throws Exception {
        verifyRateLimitedRandom(true);
    }

    private void verifyRateLimitedRandom(boolean detail) throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        AtomicInteger requests = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            if (detail && chain.request().url().encodedPath().endsWith("/random")) {
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create("{\"id\":123}", null)).build();
            }
            throw new com.theskyc.nreader.api.ApiRateLimitException(60000, true);
        }).build();
        RandomActivity.loadedGallery = null;
        long windowStart = System.currentTimeMillis();
        try (ActivityController<RandomActivity> controller = Robolectric.buildActivity(RandomActivity.class).setup()) {
            RandomActivity activity = controller.get();
            TextView state = activity.findViewById(R.id.random_state);
            View shuffle = activity.findViewById(R.id.shuffle);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!shuffle.isEnabled() && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            long windowEnd = System.currentTimeMillis();
            long firstMinute = (windowStart + 60000) / 60000 * 60000;
            long lastMinute = (windowEnd + 60000) / 60000 * 60000;
            boolean retryTimeMatches = false;
            for (long retryTime = firstMinute; retryTime <= lastMinute; retryTime += 60000) {
                String time = android.text.format.DateUtils.formatDateTime(activity, retryTime,
                    android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_SHOW_TIME);
                if (state.getText().toString().contentEquals(activity.getString(R.string.api_rate_limited_until, time))) {
                    retryTimeMatches = true;
                    break;
                }
            }
            assertTrue("Retry time should reflect the request's one-minute rate limit", retryTimeMatches);
            assertTrue(shuffle.isEnabled());
            assertEquals(detail ? 2 : 1, requests.get());
        } finally {
            Global.client = previous;
            RandomActivity.loadedGallery = null;
        }
    }

    @Test
    @Config(qualifiers = "land")
    public void landscapeLayoutStartsWithMaterialToolbarAndLoadingState() {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new IOException("fixture failure");
        }).build();
        RandomActivity.loadedGallery = null;
        try (ActivityController<RandomActivity> controller = Robolectric.buildActivity(RandomActivity.class).setup()) {
            RandomActivity activity = controller.get();
            assertTrue(activity.findViewById(R.id.toolbar) instanceof MaterialToolbar);
            assertNotNull(activity.findViewById(R.id.random_state));
        } finally {
            Global.client = previous;
            RandomActivity.loadedGallery = null;
        }
    }

    @Test
    public void destroyingActivityIgnoresLateFailure() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                finished.countDown();
            }
            throw new IOException("fixture failure");
        }).build();
        RandomActivity.loadedGallery = null;
        ActivityController<RandomActivity> controller = Robolectric.buildActivity(RandomActivity.class).setup();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            TextView state = controller.get().findViewById(R.id.random_state);
            controller.pause().stop().destroy();
            release.countDown();
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(app.getString(R.string.random_gallery_loading), state.getText().toString());
            assertEquals(1, calls.get());
        } finally {
            release.countDown();
            Global.client = previous;
            RandomActivity.loadedGallery = null;
        }
    }

    @Test
    public void successDisplaysGalleryAndLaterFailureKeepsItAvailable() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        AtomicInteger calls = new AtomicInteger();
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (calls.incrementAndGet() > 1) throw new IOException("fixture failure");
            String body = "{\"id\":117,\"media_id\":1,\"num_pages\":1,"
                + "\"title\":{\"pretty\":\"Test gallery\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
                + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(body, null)).build();
        }).build();
        RandomActivity.loadedGallery = null;
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            try (ActivityController<RandomActivity> controller = Robolectric.buildActivity(RandomActivity.class).setup()) {
                RandomActivity activity = controller.get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (RandomActivity.loadedGallery == null && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(RandomActivity.loadedGallery != null);
                assertEquals(View.GONE, activity.findViewById(R.id.random_state).getVisibility());
                assertTrue(activity.findViewById(R.id.favorite).isEnabled());
                assertEquals("Test gallery", ((TextView) activity.findViewById(R.id.title)).getText().toString());
                View shuffle = activity.findViewById(R.id.shuffle);
                shuffle.performClick();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!shuffle.isEnabled() && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(shuffle.isEnabled());
                assertEquals("Test gallery", ((TextView) activity.findViewById(R.id.title)).getText().toString());
                assertTrue(activity.findViewById(R.id.favorite).isEnabled());
            }
        } finally {
            Global.client = previous;
            RandomActivity.loadedGallery = null;
        }
    }

    @Test
    public void newRandomRequestClearsStaleFailureAndRecovers() throws Exception {
        verifyRandomRequestRecovers(false);
    }

    @Test
    public void feedbackRetryStartsNewRandomRequestAndRecovers() throws Exception {
        verifyRandomRequestRecovers(true);
    }

    private void verifyRandomRequestRecovers(boolean useFeedbackAction) throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        String body = "{\"id\":117,\"media_id\":1,\"num_pages\":1,"
            + "\"title\":{\"pretty\":\"Recovered gallery\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}";
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            started.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("fixture timeout");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(body, null)).build();
        }).build();
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            RandomActivity.loadedGallery = new Gallery(app, body.replace("Recovered gallery", "Previous gallery"), null, false);
            try (ActivityController<RandomActivity> controller = Robolectric.buildActivity(RandomActivity.class).setup()) {
                RandomActivity activity = controller.get();
                assertTrue(started.await(5, TimeUnit.SECONDS));
                activity.showRandomLoadFailure(new com.theskyc.nreader.api.ApiRateLimitException(Long.MAX_VALUE));
                assertNotNull(ReflectionHelpers.getStaticField(FeedbackCenter.class, "activeMessage"));
                ArrayList<View> notices = new ArrayList<>();
                activity.findViewById(android.R.id.content).findViewsWithText(notices,
                    activity.getString(R.string.api_rate_limited), View.FIND_VIEWS_WITH_TEXT);
                assertEquals(1, notices.size());
                assertEquals("Previous gallery", ((TextView) activity.findViewById(R.id.title)).getText().toString());
                if (useFeedbackAction) {
                    ArrayList<View> actions = new ArrayList<>();
                    activity.findViewById(android.R.id.content).findViewsWithText(actions,
                        activity.getString(R.string.retry), View.FIND_VIEWS_WITH_TEXT);
                    assertEquals(1, actions.size());
                    assertTrue(actions.get(0).performClick());
                } else {
                    activity.findViewById(R.id.shuffle).performClick();
                }
                assertNull(ReflectionHelpers.getStaticField(FeedbackCenter.class, "activeMessage"));
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                TextView title = activity.findViewById(R.id.title);
                while (!"Recovered gallery".contentEquals(title.getText()) && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertEquals("Recovered gallery", title.getText().toString());
                assertTrue(activity.findViewById(R.id.shuffle).isEnabled());
                assertNull(ReflectionHelpers.getStaticField(FeedbackCenter.class, "activeMessage"));
            }
        } finally {
            release.countDown();
            Global.client = previous;
            RandomActivity.loadedGallery = null;
        }
    }

    @Test
    public void failureStopsRetriesAndShuffleStartsOneNewRequest() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        OkHttpClient previous = Global.client;
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (calls.incrementAndGet() == 1) {
                firstStarted.countDown();
                try {
                    if (!releaseFirst.await(5, TimeUnit.SECONDS)) throw new IOException("fixture timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IOException(error);
                }
            }
            throw new IOException("fixture failure");
        }).build();
        RandomActivity.loadedGallery = null;
        try (ActivityController<RandomActivity> controller = Robolectric.buildActivity(RandomActivity.class).setup()) {
            RandomActivity activity = controller.get();
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            TextView state = activity.findViewById(R.id.random_state);
            View shuffle = activity.findViewById(R.id.shuffle);
            assertEquals(activity.getString(R.string.random_gallery_loading), state.getText().toString());
            assertFalse(shuffle.isEnabled());
            assertFalse(activity.findViewById(R.id.favorite).isEnabled());
            assertEquals(View.INVISIBLE, activity.findViewById(R.id.favorite).getVisibility());
            releaseFirst.countDown();
            awaitFailure(activity);
            assertEquals(1, calls.get());
            assertTrue(shuffle.isEnabled());
            shuffle.performClick();
            assertFalse(shuffle.isEnabled());
            awaitFailure(activity);
            assertEquals(2, calls.get());
        } finally {
            releaseFirst.countDown();
            Global.client = previous;
            RandomActivity.loadedGallery = null;
        }
    }

    private static void awaitFailure(RandomActivity activity) throws Exception {
        TextView state = activity.findViewById(R.id.random_state);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!activity.getString(R.string.random_gallery_load_failed).contentEquals(state.getText())
            && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertEquals(activity.getString(R.string.random_gallery_load_failed), state.getText().toString());
    }
}
