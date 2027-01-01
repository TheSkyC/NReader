// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.app.Application;
import android.content.Intent;
import android.graphics.Color;
import android.os.Looper;
import android.util.JsonReader;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.tabs.TabLayout;
import com.theskyc.nreader.adapters.CommentAdapter;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.api.comments.Comment;
import com.theskyc.nreader.api.comments.CommentsFetcher;
import com.theskyc.nreader.utility.network.NetworkUtil;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.settings.Global;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.TemporaryFolder;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.StringReader;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryTabsTest {
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void switchesTabsAndRestoresSelection() throws Exception {
        File folder = temporaryFolder.newFolder("gallery");
        assertEquals(true, new File(folder, "1.jpg").createNewFile());
        Application application = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(application, GalleryActivity.class);
        intent.putExtra(application.getPackageName() + ".GALLERY", new LocalGallery(folder, true));
        intent.putExtra(application.getPackageName() + ".ISLOCAL", true);
        application.deleteDatabase("Entries.db");
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                TabLayout tabs = activity.findViewById(R.id.gallery_tabs);
                assertEquals(3, tabs.getTabCount());
                assertEquals(Color.BLACK, tabs.getTabTextColors().getColorForState(
                    new int[]{android.R.attr.state_selected}, Color.TRANSPARENT));
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_details).getVisibility());
                CountDownLatch loaded = new CountDownLatch(1);
                ReadingProgress.load(-1, ignored -> loaded.countDown());
                assertTrue(loaded.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                View read = activity.findViewById(R.id.gallery_read);
                assertNotNull(read);
                assertTrue(read.isEnabled());
                read.performClick();
                Intent reader = Shadows.shadowOf(activity).getNextStartedActivity();
                assertNotNull(reader);
                assertEquals(ZoomActivity.class.getName(), reader.getComponent().getClassName());
                assertEquals(1, reader.getIntExtra(application.getPackageName() + ".PAGE", -1));
                ReflectionHelpers.setField(activity, "automaticPosition", new ReadingPosition(1, 0.4f));
                activity.bindReadingActions(activity.findViewById(R.id.gallery_reading_actions));
                read.performClick();
                reader = Shadows.shadowOf(activity).getNextStartedActivity();
                assertEquals(0.4f, reader.getFloatExtra(application.getPackageName() + ".OFFSET", -1f), 0f);
                View actions = activity.findViewById(R.id.gallery_reading_actions);
                int width = Math.round(420 * activity.getResources().getDisplayMetrics().density);
                actions.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                actions.layout(0, 0, width, actions.getMeasuredHeight());
                assertTrue(activity.findViewById(R.id.gallery_read_secondary).performClick());
                reader = Shadows.shadowOf(activity).getNextStartedActivity();
                assertNotNull(reader);
                assertEquals(1, reader.getIntExtra(application.getPackageName() + ".PAGE", -1));
                assertEquals(0f, reader.getFloatExtra(application.getPackageName() + ".OFFSET", -1f), 0f);
                assertNotNull(tabs.getTabAt(1));
                tabs.getTabAt(1).select();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_preview).getVisibility());
                assertEquals(View.INVISIBLE, activity.findViewById(R.id.gallery_details).getVisibility());
                controller.recreate();
                activity = controller.get();
                tabs = activity.findViewById(R.id.gallery_tabs);
                assertEquals(1, tabs.getSelectedTabPosition());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_preview).getVisibility());
                ReflectionHelpers.setField(activity, "readerOpened", true);
                ReflectionHelpers.setField(activity, "restoringPosition", true);
                ReflectionHelpers.setField(activity, "activeScrollTarget", new ReadingPosition(1, 0.5f));
                tabs.getTabAt(2).select();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.gallery_comments).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.comments_message).getVisibility());
                ArrayList<Comment> comments = new ArrayList<>();
                comments.add(new Comment(new JsonReader(new StringReader("{\"id\":1,\"post_date\":1,"
                    + "\"body\":\"test\",\"poster\":{\"id\":2,\"username\":\"reader\",\"avatar_url\":\"\"}}"))));
                CommentAdapter commentsAdapter = new CommentAdapter(activity, comments, true);
                ((RecyclerView) activity.findViewById(R.id.comments_list)).setAdapter(commentsAdapter);
                ReflectionHelpers.setField(activity, "commentsAdapter", commentsAdapter);
                ReflectionHelpers.setField(activity, "commentsPage", 2);
                ReflectionHelpers.setField(activity, "commentsPages", 3);
                controller.recreate();
                activity = controller.get();
                tabs = activity.findViewById(R.id.gallery_tabs);
                assertEquals(2, tabs.getSelectedTabPosition());
                assertEquals(2, ((RecyclerView) activity.findViewById(R.id.comments_list)).getAdapter().getItemCount());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.comments_more).getVisibility());
            }
        }
    }

    @Test
    public void commentFooterAndRefreshPreserveRowsExpansionAndConfirmedPosts() throws Exception {
        File folder = temporaryFolder.newFolder("limited-comments");
        assertTrue(new File(folder, "1.jpg").createNewFile());
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        Intent intent = new Intent(application, GalleryActivity.class);
        intent.putExtra(application.getPackageName() + ".GALLERY", new LocalGallery(folder, true));
        intent.putExtra(application.getPackageName() + ".ISLOCAL", true);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                ArrayList<Comment> comments = new ArrayList<>();
                comments.add(new Comment(new JsonReader(new StringReader("{\"id\":1,\"post_date\":1,"
                    + "\"body\":\"test\",\"poster\":{\"id\":2,\"username\":\"reader\"}}"))));
                CommentAdapter adapter = new CommentAdapter(activity, comments, true);
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(2).select();
                RecyclerView list = activity.findViewById(R.id.comments_list);
                list.setAdapter(adapter);
                ReflectionHelpers.setField(activity, "commentsAdapter", adapter);
                ReflectionHelpers.setField(activity, "commentsPage", 1);
                ReflectionHelpers.setField(activity, "commentsPages", 2);
                ReflectionHelpers.setField(activity, "commentsRequestedPage", 2);
                Class<?> callbackClass = Class.forName(GalleryActivity.class.getName() + "$CommentsResultCallback");
                Constructor<?> constructor = callbackClass.getDeclaredConstructor(GalleryActivity.class, int.class, long.class);
                constructor.setAccessible(true);
                CommentsFetcher.Callback callback = (CommentsFetcher.Callback) constructor.newInstance(activity, 2, 0L);
                long retryAfterMillis = TimeUnit.MINUTES.toMillis(1);
                long windowStart = System.currentTimeMillis();
                callback.onResult(new ArrayList<>(), 0, false, new ApiRateLimitException(retryAfterMillis, true));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                long windowEnd = System.currentTimeMillis();
                assertEquals(2, adapter.getItemCount());
                assertEquals(1, adapter.commentIdAt(0));
                assertEquals(View.GONE, activity.findViewById(R.id.comments_retry).getVisibility());
                int width = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY);
                int height = View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY);
                list.measure(width, height);
                list.layout(0, 0, 400, 700);
                TextView message = list.findViewById(R.id.comments_more_status);
                assertEquals(View.VISIBLE, message.getVisibility());
                long minuteMillis = TimeUnit.MINUTES.toMillis(1);
                long firstMinute = (windowStart + retryAfterMillis) / minuteMillis * minuteMillis;
                long lastMinute = (windowEnd + retryAfterMillis) / minuteMillis * minuteMillis;
                boolean retryTimeMatches = false;
                for (long retryTime = firstMinute; retryTime <= lastMinute; retryTime += minuteMillis) {
                    String time = com.theskyc.nreader.utility.LocalizedDateTime.formatDeadline(activity, retryTime);
                    if (activity.getString(R.string.api_rate_limited_until, time).contentEquals(message.getText())) {
                        retryTimeMatches = true;
                        break;
                    }
                }
                assertTrue("Retry time should reflect the comment rate limit", retryTimeMatches);
                assertEquals(activity.getString(R.string.retry),
                    ((TextView) list.findViewById(R.id.comments_more)).getText().toString());

                adapter.restoreExpandedComments(java.util.Collections.singletonList(1));
                Comment posted = new Comment(new JsonReader(new StringReader("{\"id\":3,\"post_date\":2,"
                    + "\"body\":\"Newly published\",\"poster\":{\"id\":2,\"username\":\"reader\"}}")));
                ReflectionHelpers.callInstanceMethod(activity, "showPostedComment",
                    ReflectionHelpers.ClassParameter.from(Comment.class, posted));
                assertEquals(3, adapter.commentIdAt(0));
                assertEquals(2, ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getSelectedTabPosition());
                ReflectionHelpers.setField(activity, "commentsRequestedPage", 1);
                ReflectionHelpers.callInstanceMethod(activity, "applyCommentsResult",
                    ReflectionHelpers.ClassParameter.from(int.class, 1),
                    ReflectionHelpers.ClassParameter.from(List.class, comments),
                    ReflectionHelpers.ClassParameter.from(int.class, 1),
                    ReflectionHelpers.ClassParameter.from(boolean.class, true),
                    ReflectionHelpers.ClassParameter.from(ApiRateLimitException.class, null));
                assertEquals(3, adapter.commentIdAt(0));
                assertEquals(1, adapter.commentIdAt(1));
                assertTrue(adapter.getExpandedComments().contains(1));
            }
        }
    }

    @Test
    public void queuedCommentResultDoesNotUpdateDestroyedActivity() throws Exception {
        File folder = temporaryFolder.newFolder("destroyed-gallery");
        assertTrue(new File(folder, "1.jpg").createNewFile());
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        Intent intent = new Intent(application, GalleryActivity.class);
        intent.putExtra(application.getPackageName() + ".GALLERY", new LocalGallery(folder, true));
        intent.putExtra(application.getPackageName() + ".ISLOCAL", true);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup();
            GalleryActivity activity = controller.get();
            Class<?> callbackClass = Class.forName(GalleryActivity.class.getName() + "$CommentsResultCallback");
            Constructor<?> constructor = callbackClass.getDeclaredConstructor(GalleryActivity.class, int.class, long.class);
            constructor.setAccessible(true);
            CommentsFetcher.Callback callback = (CommentsFetcher.Callback) constructor.newInstance(activity, 1, 0L);
            callback.onResult(new ArrayList<>(), 0, true, null);
            controller.pause().stop().destroy();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(0, (int) ReflectionHelpers.getField(activity, "commentsPage"));
        }
    }

    @Test
    public void rotationCancelsAndRestartsInFlightCommentPage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("Entries.db");
        CountDownLatch secondPageEntered = new CountDownLatch(1);
        CountDownLatch firstPageEntered = new CountDownLatch(1);
        CountDownLatch releaseOldPage = new CountDownLatch(1);
        AtomicInteger secondPageRequests = new AtomicInteger();
        AtomicInteger firstPageRequests = new AtomicInteger();
        AtomicReference<Call> oldCall = new AtomicReference<>();
        OkHttpClient previousClient = Global.client;
        NetworkUtil.ConnectionType previousNetwork = NetworkUtil.getType();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Global.initFromShared(application);
            NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
            Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
                if (!chain.request().url().encodedPath().endsWith("/comments")) {
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(404).message("Synthetic response").body(ResponseBody.create("{}", null)).build();
                }
                String page = chain.request().url().queryParameter("page");
                if ("1".equals(page)) {
                    firstPageRequests.incrementAndGet();
                    firstPageEntered.countDown();
                }
                if ("2".equals(page) && secondPageRequests.incrementAndGet() == 1) {
                    oldCall.set(chain.call());
                    secondPageEntered.countDown();
                    try {
                        if (!releaseOldPage.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("Test timed out");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException(exception);
                    }
                }
                String body = "{\"num_pages\":2,\"result\":[{\"id\":" + ("2".equals(page) ? 2 : 1)
                    + ",\"post_date\":1,\"body\":\"test\",\"poster\":{\"id\":1,\"username\":\"reader\"}}]}";
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(body, null)).build();
            }).build();
            Gallery gallery = new Gallery(application, "{\"id\":117,\"num_pages\":1,"
                + "\"title\":{\"pretty\":\"Test\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
                + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            Intent intent = new Intent(application, GalleryActivity.class);
            intent.putExtra(application.getPackageName() + ".GALLERY", gallery);
            try (ActivityController<GalleryActivity> controller = Robolectric.buildActivity(GalleryActivity.class, intent).setup()) {
                GalleryActivity activity = controller.get();
                assertEquals(0, ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getSelectedTabPosition());
                assertTrue(firstPageEntered.await(5, TimeUnit.SECONDS));
                ((TabLayout) activity.findViewById(R.id.gallery_tabs)).getTabAt(2).select();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (((Integer) ReflectionHelpers.getField(activity, "commentsPage")) == 0
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertEquals(2, ((RecyclerView) activity.findViewById(R.id.comments_list)).getAdapter().getItemCount());
                activity.findViewById(R.id.comments_more).performClick();
                assertTrue(secondPageEntered.await(5, TimeUnit.SECONDS));
                controller.recreate();
                assertTrue(oldCall.get().isCanceled());
                activity = controller.get();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (((Integer) ReflectionHelpers.getField(activity, "commentsPage")) != 2
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertEquals(2, ((RecyclerView) activity.findViewById(R.id.comments_list)).getAdapter().getItemCount());
                assertEquals(2, secondPageRequests.get());
                assertEquals(1, firstPageRequests.get());
            } finally {
                releaseOldPage.countDown();
            }
        } finally {
            Global.client = previousClient;
            NetworkUtil.setType(previousNetwork);
        }
    }
}
