// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.app.Application;
import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Menu;
import android.view.MenuItem;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.load.resource.bitmap.Rotate;
import com.bumptech.glide.request.BaseRequestOptions;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.target.ImageViewTarget;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.database.ReaderPrefetchStatsStore;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.reader.ReaderNavigation;
import com.theskyc.nreader.components.reader.ContinuousReaderNavigation;
import com.theskyc.nreader.components.reader.ReaderPageRotations;
import com.theskyc.nreader.components.reader.ReaderPageLoadState;
import com.theskyc.nreader.components.reader.ReaderVisibleWaitTracker;
import com.theskyc.nreader.components.reader.ReaderPrefetchQueue;
import com.theskyc.nreader.components.reader.ReaderScaleMode;
import com.theskyc.nreader.components.reader.SpreadReaderNavigation;
import com.theskyc.nreader.components.views.DoublePageFragment;
import com.theskyc.nreader.components.views.ZoomFragment;
import com.theskyc.nreader.files.PageFile;
import com.theskyc.nreader.github.chrisbanes.photoview.OnViewTapListener;
import com.theskyc.nreader.github.chrisbanes.photoview.PhotoView;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.network.NetworkUtil;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import android.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ReaderReliabilityPart1Test extends ReaderReliabilitySupport {
    @Test
    @SuppressWarnings("unchecked")
    public void pagedLoadStateFollowsDisplayedTargetInsteadOfOldDrawable() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, galleryFolder())).setup()) {
                ZoomActivity activity = controller.get();
                com.theskyc.nreader.api.components.Gallery remote = new com.theskyc.nreader.api.components.Gallery(
                    null, "{\"id\":42,\"num_pages\":1,\"pages\":[{\"path\":\"1.png\"}]}", null, false);
                ZoomFragment fragment = ZoomFragment.newDeferredInstance(remote, 0, null,
                    ReaderScaleMode.SMART, 0, false, 0, 0, 0, 0f);
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "wait-state-test").commitNow();
                ImageViewTarget<Drawable> target = ReflectionHelpers.getField(fragment, "target");
                target.onLoadStarted(null);
                PhotoView photo = ReflectionHelpers.getField(fragment, "photoView");
                photo.setImageDrawable(new ColorDrawable(Color.RED));
                ReflectionHelpers.setField(fragment, "completedDownload", true);
                assertEquals(ReaderPageLoadState.LOADING, fragment.getPageLoadState());
                target.onResourceReady(new ColorDrawable(Color.BLUE), null);
                assertEquals(ReaderPageLoadState.READY, fragment.getPageLoadState());
                target.onLoadFailed(null);
                assertEquals(ReaderPageLoadState.FAILED, fragment.getPageLoadState());
                target.onLoadCleared(null);
                assertEquals(ReaderPageLoadState.LOADING, fragment.getPageLoadState());
            }
        }
    }

    @Test
    public void replacingVisiblePageRequestDiscardsPendingWait() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, galleryFolder())).setup()) {
                ZoomActivity activity = controller.get();
                ReflectionHelpers.setField(activity, "visibleWaitTarget", 0);
                ReflectionHelpers.setField(activity, "visibleWaitMode", 0);
                ReaderVisibleWaitTracker tracker = ReflectionHelpers.getField(activity, "visibleWaitTracker");
                long initial = ReflectionHelpers.getField(activity, "visibleWaitSamples");
                tracker.begin(100, false, false);
                activity.onReaderPageLoadInvalidated(1);
                tracker.update(110, true, false);
                assertEquals(initial + 1, (long) ReflectionHelpers.getField(activity, "visibleWaitSamples"));
                tracker.begin(200, false, false);
                activity.onReaderPageLoadInvalidated(0);
                tracker.update(220, true, false);
                assertEquals(initial + 1, (long) ReflectionHelpers.getField(activity, "visibleWaitSamples"));
            }
        }
    }

    @Test
    public void pausingReaderFlushesCompletedWaitsAndCancelsPendingWait() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, galleryFolder())).setup()) {
                ZoomActivity activity = controller.get();
                ReaderVisibleWaitTracker tracker = ReflectionHelpers.getField(activity, "visibleWaitTracker");
                CountDownLatch priorWrites = new CountDownLatch(1);
                ReaderPrefetchStatsStore.executeIo(priorWrites::countDown);
                assertTrue(priorWrites.await(10, TimeUnit.SECONDS));
                long before;
                try (ReaderPrefetchStatsStore store = ReaderPrefetchStatsStore.open(application)) {
                    before = store.stats().visibleWaitSamples;
                }
                ReflectionHelpers.setField(activity, "visibleWaitSamples", 2L);
                ReflectionHelpers.setField(activity, "visibleWaitMillis", 150L);
                tracker.begin(100, false, false);
                controller.pause();
                tracker.update(200, true, false);
                assertEquals(0L, (long) ReflectionHelpers.getField(activity, "visibleWaitSamples"));
                CountDownLatch saved = new CountDownLatch(1);
                ReaderPrefetchStatsStore.executeIo(saved::countDown);
                assertTrue(saved.await(10, TimeUnit.SECONDS));
                try (ReaderPrefetchStatsStore store = ReaderPrefetchStatsStore.open(application)) {
                    assertEquals(before + 2, store.stats().visibleWaitSamples);
                }
            }
        }
    }

    @Test
    public void continuousWaitCancelsWhenTargetIsNotAttached() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, galleryFolder())).setup()) {
                ZoomActivity activity = controller.get();
                assertTrue((boolean) ReflectionHelpers.getField(activity, "continuousMode"));
                RecyclerView reader = activity.findViewById(R.id.continuous_reader);
                ReflectionHelpers.callInstanceMethod(activity, "beginVisibleWait");
                assertEquals(0, (int) ReflectionHelpers.getField(activity, "visibleWaitTarget"));
                reader.setAdapter(null);
                ReflectionHelpers.callInstanceMethod(activity, "beginVisibleWait");
                assertEquals(-1, (int) ReflectionHelpers.getField(activity, "visibleWaitTarget"));
            }
        }
    }

    @Test
    public void pagedReaderRetriesCacheOnlyPageWhenNetworkReturns() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
        NetworkUtil.ConnectionType previous = NetworkUtil.getType();
        NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, galleryFolder())).setup()) {
                ZoomActivity activity = controller.get();
                ZoomFragment existing = (ZoomFragment) activity.getSupportFragmentManager().findFragmentByTag("f0");
                if (existing != null) activity.getSupportFragmentManager().beginTransaction().remove(existing).commitNow();
                com.theskyc.nreader.api.components.Gallery remote = new com.theskyc.nreader.api.components.Gallery(
                    null, "{\"id\":42,\"num_pages\":1,\"pages\":[{\"path\":\"1.png\"}]}", null, false);
                ZoomFragment fragment = ZoomFragment.newInstance(remote, 0, null);
                activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment, "f0").commitNow();
                ImageViewTarget<?> target = ReflectionHelpers.getField(fragment, "target");
                Request offline = target.getRequest();
                assertNotNull(offline);
                BaseRequestOptions<?> offlineOptions = ReflectionHelpers.getField(offline, "requestOptions");
                assertTrue((boolean) ReflectionHelpers.getField(offlineOptions, "onlyRetrieveFromCache"));
                NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Request online = target.getRequest();
                assertTrue(offline != online && offline.isCleared());
                BaseRequestOptions<?> onlineOptions = ReflectionHelpers.getField(online, "requestOptions");
                assertFalse((boolean) ReflectionHelpers.getField(onlineOptions, "onlyRetrieveFromCache"));
                controller.pause().stop();
                NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
                NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertSame(online, target.getRequest());
            }
        } finally {
            Global.initFromShared(application);
            NetworkUtil.setType(previous);
        }
    }

    @Test
    public void prefetchRespectsStoragePressureAndRecoversOnlyWhenResumed() throws Exception {
        assertPrefetchRespectsStoragePressureAndRecoversOnlyWhenResumed();
    }

    @Test
    @Config(sdk = 33)
    public void prefetchStorageObserverWorksOnAndroid13() throws Exception {
        assertPrefetchRespectsStoragePressureAndRecoversOnlyWhenResumed();
    }

    @Test
    public void prefetchWaitsForResumeAfterPauseOrMemoryPressure() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                List<Integer> started = new ArrayList<>();
                assertTrue("Storage observer registration failed", (boolean) ReflectionHelpers.getField(activity, "readerStorageReceiverRegistered"));
                ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> {
                    started.add(page);
                    return () -> true;
                });
                ReflectionHelpers.setField(activity, "prefetchQueue", queue);
                ReflectionHelpers.callInstanceMethod(activity, "updateReaderPrefetch",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(int.class, 0));
                assertFalse(started.isEmpty());

                ReflectionHelpers.callInstanceMethod(activity, "handleReaderNetworkChange");
                controller.pause();
                int beforePauseRefresh = started.size();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
                assertEquals(beforePauseRefresh, started.size());
                assertEquals(0, queue.activeCount());

                controller.resume();
                assertTrue(started.size() > beforePauseRefresh);
                activity.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
                int beforeMemoryRefresh = started.size();
                ReflectionHelpers.callInstanceMethod(activity, "updateReaderPrefetch",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(int.class, 1));
                assertEquals(beforeMemoryRefresh, started.size());
                assertEquals(0, queue.activeCount());

                controller.pause().resume();
                assertTrue(started.size() > beforeMemoryRefresh);
                ReflectionHelpers.setField(activity, "continuousMode", true);
                ReflectionHelpers.callInstanceMethod(activity, "updateReaderPrefetch",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(int.class, 0));
                assertEquals(0, queue.activeCount());
                ReflectionHelpers.setField(activity, "continuousMode", false);
            }
        } finally {
            NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
        }
    }
}
