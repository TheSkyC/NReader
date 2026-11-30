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
public class ReaderReliabilityTest {
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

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

    private void assertPrefetchRespectsStoragePressureAndRecoversOnlyWhenResumed() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
        Intent lowStorage = new Intent(Intent.ACTION_DEVICE_STORAGE_LOW);
        application.sendStickyBroadcast(lowStorage);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                List<Integer> started = new ArrayList<>();
                assertTrue("Storage observer registration failed",
                    (boolean) ReflectionHelpers.getField(activity, "readerStorageReceiverRegistered"));
                ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> {
                    started.add(page);
                    return () -> true;
                });
                ReflectionHelpers.setField(activity, "prefetchQueue", queue);
                ReflectionHelpers.callInstanceMethod(activity, "updateReaderPrefetch",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(int.class, 0));
                assertTrue(started.isEmpty());

                BroadcastReceiver receiver = ReflectionHelpers.getField(activity, "readerStorageReceiver");
                receiver.onReceive(activity, new Intent(Intent.ACTION_DEVICE_STORAGE_OK));
                assertFalse(started.isEmpty());
                receiver.onReceive(activity, lowStorage);
                assertEquals(0, queue.activeCount());
                int beforeRecovery = started.size();
                controller.pause();
                receiver.onReceive(activity, new Intent(Intent.ACTION_DEVICE_STORAGE_OK));
                assertEquals(beforeRecovery, started.size());
                controller.resume();
                assertTrue(started.size() > beforeRecovery);

                activity.onLowMemory();
                int beforeMemoryRecovery = started.size();
                receiver.onReceive(activity, lowStorage);
                receiver.onReceive(activity, new Intent(Intent.ACTION_DEVICE_STORAGE_OK));
                assertEquals(beforeMemoryRecovery, started.size());
            }
        } finally {
            application.removeStickyBroadcast(lowStorage);
            NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
        }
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

    @Test
    public void pageLabelIsAnAccessiblePageSelector() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                TextView pages = activity.findViewById(R.id.pages);
                assertTrue(pages.isFocusable());
                assertTrue(pages.isClickable());
                AccessibilityNodeInfoCompat node = AccessibilityNodeInfoCompat.wrap(pages.createAccessibilityNodeInfo());
                assertEquals("android.widget.Button", node.getClassName());
                assertTrue(node.getActionList().stream().anyMatch(action ->
                    action.getId() == AccessibilityNodeInfo.ACTION_CLICK
                        && activity.getString(R.string.change_page).contentEquals(action.getLabel())));

                assertTrue(pages.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                ((EditText) dialog.findViewById(R.id.edit_page)).setText("2");
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, ((ViewPager2) activity.findViewById(R.id.container)).getCurrentItem());
            }
        }
    }

    @Test
    public void repeatedPageRequestsKeepTheActiveLoadButRotationReplacesIt() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "active-request-test").commitNow();
                ImageViewTarget<?> target = ReflectionHelpers.getField(fragment, "target");
                com.bumptech.glide.Glide.with(activity).clear(target);
                java.util.concurrent.atomic.AtomicInteger cleared = new java.util.concurrent.atomic.AtomicInteger();
                Request active = (Request) java.lang.reflect.Proxy.newProxyInstance(
                    Request.class.getClassLoader(), new Class<?>[]{Request.class}, (proxy, method, arguments) -> {
                        if (method.getName().equals("isRunning")) return true;
                        if (method.getName().equals("clear")) { cleared.incrementAndGet(); return null; }
                        if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                        if (method.getName().equals("equals")) return proxy == arguments[0];
                        if (method.getReturnType() == boolean.class) return false;
                        return null;
                    });
                target.setRequest(active);
                fragment.loadImage();
                fragment.loadImage(com.bumptech.glide.Priority.IMMEDIATE);
                assertSame(active, target.getRequest());
                assertEquals(0, cleared.get());
                fragment.cancelRequest();
                assertEquals(1, cleared.get());
                target.setRequest(active);
                fragment.rotate();
                assertEquals(2, cleared.get());
                assertNotNull(target.getRequest());
                assertFalse(target.getRequest() == active);
                BaseRequestOptions<?> options = ReflectionHelpers.getField(target.getRequest(), "requestOptions");
                assertEquals(new Rotate(270), options.getTransformations().get(Bitmap.class));
                com.bumptech.glide.Glide.with(activity).clear(target);
                target.setRequest(active);
                fragment.setAutoCrop(true);
                assertEquals(3, cleared.get());
                assertFalse(target.getRequest() == active);
            }
        }
    }

    @Test
    public void switchingDirectionKeepsTheCurrentPageWithoutVisitingAnother() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Intent intent = readerIntent(application, folder);
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, intent).setup()) {
                ZoomActivity activity = controller.get();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.reader_page_preview).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.reader_settings).getVisibility());
                ViewPager2 pager = activity.findViewById(R.id.container);
                pager.setCurrentItem(1, false);
                List<Integer> selected = new ArrayList<>();
                pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                    @Override public void onPageSelected(int position) { selected.add(position); }
                });
                ReflectionHelpers.callInstanceMethod(activity, "changeScrollTypeDialog");
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                dialog.getListView().performItemClick(dialog.getListView().getChildAt(1), 1, 1);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(ViewPager2.ORIENTATION_VERTICAL, pager.getOrientation());
                assertEquals(1, pager.getCurrentItem());
                assertFalse(selected.contains(2));
                assertEquals(ViewPager2.ORIENTATION_VERTICAL,
                    application.getSharedPreferences("Settings", 0).getInt("zoomScrollType", -1));
            }
        }
    }

    @Test
    public void rotatingLoadedPageRequestsRotationAndRecreatedViewLoadsAgain() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ZoomFragment fragment = ZoomFragment.newInstance(new LocalGallery(folder, true), 0, new LocalGallery(folder, true).getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment, "test-page").commitNow();
                ReflectionHelpers.setField(fragment, "completedDownload", true);
                fragment.rotate();
                ImageViewTarget<?> target = ReflectionHelpers.getField(fragment, "target");
                Request request = target.getRequest();
                assertNotNull(request);
                BaseRequestOptions<?> options = ReflectionHelpers.getField(request, "requestOptions");
                assertEquals(new Rotate(270), options.getTransformations().get(Bitmap.class));
                ReflectionHelpers.setField(fragment, "completedDownload", true);

                activity.getSupportFragmentManager().beginTransaction().detach(fragment).commitNow();
                assertFalse(ReflectionHelpers.getField(fragment, "completedDownload"));
                activity.getSupportFragmentManager().beginTransaction().attach(fragment).commitNow();
                ImageViewTarget<?> recreatedTarget = ReflectionHelpers.getField(fragment, "target");
                assertNotNull(recreatedTarget.getRequest());
            }
        }
    }

    @Test
    public void restoredPageKeepsTapActionsAndZoomDoesNotDisableSwiping() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment first = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder());
                ZoomFragment second = ZoomFragment.newInstance(gallery, 1, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, first, "f0").add(android.R.id.content, second, "f1").commitNow();
                PhotoView firstPhoto = preparePhoto(first);
                PhotoView secondPhoto = preparePhoto(second);
                ViewPager2 pager = activity.findViewById(R.id.container);

                OnViewTapListener inactiveTap = ReflectionHelpers.getField(secondPhoto.getAttacher(), "mViewTapListener");
                inactiveTap.onViewTap(secondPhoto, 150, 250);
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));

                secondPhoto.setScale(2f, false);
                assertTrue(pager.isUserInputEnabled());
                firstPhoto.setScale(2f, false);
                assertTrue(pager.isUserInputEnabled());
                firstPhoto.setScale(1f, false);
                assertTrue(pager.isUserInputEnabled());

                controller.recreate();
                activity = controller.get();
                first = (ZoomFragment) activity.getSupportFragmentManager().findFragmentByTag("f0");
                assertNotNull(first);
                firstPhoto = preparePhoto(first);
                OnViewTapListener tap = ReflectionHelpers.getField(firstPhoto.getAttacher(), "mViewTapListener");
                assertNotNull(tap);
                tap.onViewTap(firstPhoto, firstPhoto.getWidth() / 2f, firstPhoto.getHeight() / 2f);
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));
                firstPhoto.setScale(2f, false);
                assertTrue(((ViewPager2) activity.findViewById(R.id.container)).isUserInputEnabled());
            }
        }
    }

    @Test
    public void pagedScaleModeRecalculatesALoadedImage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder(),
                    ReaderScaleMode.FIT_WIDTH);
                controller.get().getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "scale-page").commitNow();
                PhotoView photo = preparePhoto(fragment);
                fragment.setScaleMode(ReaderScaleMode.FIT_WIDTH);
                assertEquals(1.2f, photo.getScale(), 0.01f);
                fragment.setScaleMode(ReaderScaleMode.FIT_SCREEN);
                assertEquals(1f, photo.getScale(), 0.01f);
            }
        }
    }

    @Test
    public void doublePageFragmentHostsBothPagesAndAnOddFinalPage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                LocalGallery gallery = new LocalGallery(folder, true);
                DoublePageFragment spread = DoublePageFragment.newInstance(gallery, 1, 2,
                    gallery.getGalleryFolder(), ReaderScaleMode.SMART);
                controller.get().getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, spread, "double-spread").commitNow();
                assertNotNull(spread.pageFragment(1));
                assertNotNull(spread.pageFragment(2));

                DoublePageFragment last = DoublePageFragment.newInstance(gallery, 2, -1,
                    gallery.getGalleryFolder(), ReaderScaleMode.SMART);
                controller.get().getSupportFragmentManager().beginTransaction()
                    .replace(android.R.id.content, last, "double-last").commitNow();
                assertNotNull(last.pageFragment(2));
                assertNull(last.pageFragment(1));
            }
        }
    }

    @Test
    public void doublePageModeUsesSpreadNavigationAndCanReturnToSinglePage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_double_page", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertTrue(navigation instanceof SpreadReaderNavigation);
                assertEquals(0, navigation.currentPage());
                assertEquals(2, ((ViewPager2) activity.findViewById(R.id.container)).getAdapter().getItemCount());
                ReflectionHelpers.callInstanceMethod(activity, "setDoublePageMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
                navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertFalse(navigation instanceof SpreadReaderNavigation);
                assertEquals(3, navigation.pageCount());
            }
        }
    }

    @Test
    public void doublePageWaitCompletesAfterBothPagesAreReady() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_double_page", true).putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                DoublePageFragment spread = DoublePageFragment.newDeferredInstance(gallery, 1, 2,
                    gallery.getGalleryFolder(), ReaderScaleMode.SMART, 0, false, 0, 0, 0, 0f);
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, spread, "f1").commitNow();
                ReaderNavigation navigation = new ReaderNavigation() {
                    @Override public int currentPage() { return 1; }
                    @Override public int pageCount() { return 3; }
                    @Override public void goToPage(int page, boolean smooth) { }
                };
                ReflectionHelpers.setField(activity, "readerNavigation", navigation);
                ZoomFragment first = spread.pageFragment(1);
                ZoomFragment second = spread.pageFragment(2);
                assertNotNull(first);
                assertNotNull(second);
                ReflectionHelpers.setField(first, "pageLoadState", ReaderPageLoadState.READY);
                ReflectionHelpers.setField(second, "pageLoadState", ReaderPageLoadState.LOADING);
                ReflectionHelpers.setField(activity, "visibleWaitTarget", 1);
                ReflectionHelpers.setField(activity, "visibleWaitMode", 1);
                ReaderVisibleWaitTracker tracker = ReflectionHelpers.getField(activity, "visibleWaitTracker");
                long initial = ReflectionHelpers.getField(activity, "visibleWaitSamples");
                tracker.begin(android.os.SystemClock.elapsedRealtime(), false, false);
                activity.onReaderPageCacheOriginChanged(1);
                assertEquals(initial, (long) ReflectionHelpers.getField(activity, "visibleWaitSamples"));
                ReflectionHelpers.setField(second, "pageLoadState", ReaderPageLoadState.READY);
                activity.onReaderPageCacheOriginChanged(2);
                assertEquals(initial + 1, (long) ReflectionHelpers.getField(activity, "visibleWaitSamples"));
            }
        }
    }

    @Test
    public void doublePageActionsResolveTheCoverAndBothPagesOfTheBodySpread() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_double_page", true).putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup().visible()) {
                ZoomActivity activity = controller.get();
                layoutActivity(activity);
                DoublePageFragment cover = (DoublePageFragment) activity.getSupportFragmentManager().findFragmentByTag("f0");
                assertNotNull(cover);
                assertSame(cover.pageFragment(0), ReflectionHelpers.callInstanceMethod(activity, "getActualFragment"));

                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                layoutActivity(activity);
                DoublePageFragment body = (DoublePageFragment) activity.getSupportFragmentManager().findFragmentByTag("f1");
                assertNotNull(body);
                assertSame(body.pageFragment(1), ReflectionHelpers.callInstanceMethod(activity, "getActualFragment"));
                navigation.goToPage(2, false);
                assertSame(body.pageFragment(2), ReflectionHelpers.callInstanceMethod(activity, "getActualFragment"));

                ReflectionHelpers.callInstanceMethod(activity, "setReaderScaleMode",
                    ReflectionHelpers.ClassParameter.from(int.class, ReaderScaleMode.FIT_WIDTH));
                assertEquals(ReaderScaleMode.FIT_WIDTH, (int) ReflectionHelpers.getField(body.pageFragment(1), "scaleMode"));
                assertEquals(ReaderScaleMode.FIT_WIDTH, (int) ReflectionHelpers.getField(body.pageFragment(2), "scaleMode"));
                assertEquals(ReaderScaleMode.FIT_WIDTH, (int) ReflectionHelpers.getField(cover.pageFragment(0), "scaleMode"));
            }
        }
    }

    @Test
    public void doublePageFragmentFollowsRtlReadingDirection() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        String rtlKey = application.getString(R.string.preference_key_use_rtl);
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean(rtlKey, true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                LocalGallery gallery = new LocalGallery(folder, true);
                DoublePageFragment fragment = DoublePageFragment.newInstance(gallery, 1, 2,
                    gallery.getGalleryFolder(), ReaderScaleMode.SMART);
                controller.get().getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "rtl-spread").commitNow();
                assertEquals(View.LAYOUT_DIRECTION_RTL,
                    fragment.requireView().findViewById(R.id.double_page_root).getLayoutDirection());
            }
        } finally {
            application.getSharedPreferences("Settings", 0).edit().putBoolean(rtlKey, false).commit();
            Global.initFromShared(application);
        }
    }

    @Test
    public void automaticSpreadModeIsRestoredAndShownInSettings() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putInt("reader_spread_mode", 2).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                assertEquals(2, ((Integer) ReflectionHelpers.getField(activity, "spreadMode")).intValue());
                assertFalse((boolean) ReflectionHelpers.getField(activity, "doublePageMode"));
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_spread_auto)).isChecked());
                dialog.dismiss();
            }
        }
    }

    @Test
    public void choosingSpreadWhileContinuousUpdatesTheDisplayedDirection() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReflectionHelpers.callInstanceMethod(activity, "setContinuousMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                android.widget.RadioGroup direction = dialog.findViewById(R.id.reader_direction);
                android.widget.RadioGroup spread = dialog.findViewById(R.id.reader_spread_mode);
                assertEquals(R.id.reader_continuous, direction.getCheckedRadioButtonId());
                spread.check(R.id.reader_spread_double);
                assertFalse((boolean) ReflectionHelpers.getField(activity, "continuousMode"));
                assertEquals(activity.isVerticalPageTurn() ? R.id.reader_vertical : R.id.reader_horizontal,
                    direction.getCheckedRadioButtonId());
                dialog.dismiss();
            }
        }
    }

    @Test
    public void reachingTheEndShowsRestartAndReturnActions() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(navigation.pageCount() - 1, false);
                activity.changeClosePage(true);
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                assertEquals(activity.getString(R.string.reader_end_restart),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
                assertEquals(activity.getString(R.string.reader_end_close),
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).getText().toString());
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, ((ReaderNavigation) ReflectionHelpers.getField(activity, "readerNavigation")).currentPage());
            }
        }
    }

    @Test
    public void readerMenuJumpsToFirstAndLastPages() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                Menu menu = new MenuBuilder(activity);
                activity.getMenuInflater().inflate(R.menu.menu_zoom, menu);
                activity.onOptionsItemSelected(menu.findItem(R.id.jump_last_page));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertEquals(navigation.pageCount() - 1, navigation.currentPage());
                activity.onOptionsItemSelected(menu.findItem(R.id.jump_first_page));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, navigation.currentPage());
            }
        }
    }

    @Test
    public void readerMenuJumpsToSavedProgress() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, ".84001").createNewFile());
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                GenericGallery gallery = ReflectionHelpers.getField(activity, "gallery");
                Queries.ReadingProgressTable.insert(gallery.getId(), new ReadingPosition(3, 0f));
                Menu menu = new MenuBuilder(activity);
                activity.onCreateOptionsMenu(menu);
                MenuItem jump = menu.findItem(R.id.jump_saved_position);
                assertTrue(jump.isVisible());
                activity.onOptionsItemSelected(jump);
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertEquals(2, navigation.currentPage());
            }
        }
    }

    private PhotoView preparePhoto(ZoomFragment fragment) {
        PhotoView photo = fragment.requireView().findViewById(R.id.image);
        photo.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
        photo.layout(0, 0, 300, 500);
        photo.setImageDrawable(new BitmapDrawable(fragment.getResources(), Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)));
        return photo;
    }

    @Test
    public void pagedImageAccessibilityActionTogglesControlsWhenTouchIsDisabled() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putInt("reader_tap_action", 2).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup().visible()) {
                ZoomActivity activity = controller.get();
                layoutActivity(activity);
                ZoomFragment page = (ZoomFragment) activity.getSupportFragmentManager().findFragmentByTag("f0");
                assertNotNull(page);
                PhotoView photo = page.requireView().findViewById(R.id.image);
                assertEquals(activity.getString(R.string.bookmark_page_format, 1), photo.getContentDescription());
                android.view.accessibility.AccessibilityNodeInfo info = photo.createAccessibilityNodeInfo();
                assertTrue(info.isClickable());
                boolean hasLabeledAction = false;
                for (android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction action : info.getActionList()) {
                    if (action.getId() == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                        && activity.getString(R.string.reader_tap_action_controls).contentEquals(action.getLabel())) {
                        hasLabeledAction = true;
                    }
                }
                assertTrue(hasLabeledAction);
                assertTrue(androidx.core.view.ViewCompat.performAccessibilityAction(photo,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));
                assertTrue(androidx.core.view.ViewCompat.performAccessibilityAction(photo,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
            }
        }
    }

    @Test
    public void continuousAccessibilityActionTogglesControlsAndCancelsPendingTap() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).putInt("reader_tap_action", 2).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup().visible()) {
                ZoomActivity activity = controller.get();
                layoutActivity(activity);
                RecyclerView list = activity.findViewById(R.id.continuous_reader);
                RecyclerView.ViewHolder first = list.findViewHolderForAdapterPosition(0);
                assertNotNull(first);
                assertEquals(activity.getString(R.string.bookmark_page_format, 1), first.itemView.getContentDescription());
                android.view.accessibility.AccessibilityNodeInfo info = first.itemView.createAccessibilityNodeInfo();
                boolean hasLabeledAction = false;
                for (android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction action : info.getActionList()) {
                    if (action.getId() == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                        && activity.getString(R.string.reader_tap_action_controls).contentEquals(action.getLabel())) {
                        hasLabeledAction = true;
                    }
                }
                assertTrue(hasLabeledAction);
                first.itemView.performClick();
                assertTrue(androidx.core.view.ViewCompat.performAccessibilityAction(first.itemView,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getDoubleTapTimeout() + 50, TimeUnit.MILLISECONDS);
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));
                assertTrue(androidx.core.view.ViewCompat.performAccessibilityAction(first.itemView,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
                list.setAdapter(null);
                androidx.core.view.ViewCompat.performAccessibilityAction(first.itemView,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null);
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
            }
        }
    }

    @Test
    public void pagerRestorationRebindsTheCurrentPagesTapHandler() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup().visible()) {
                layoutActivity(controller.get());
                ZoomFragment original = (ZoomFragment) controller.get().getSupportFragmentManager().findFragmentByTag("f0");
                assertNotNull(original);
                controller.recreate();
                ZoomActivity restored = controller.get();
                layoutActivity(restored);
                ZoomFragment page = (ZoomFragment) restored.getSupportFragmentManager().findFragmentByTag("f0");
                assertNotNull(page);
                PhotoView photo = preparePhoto(page);
                OnViewTapListener tap = ReflectionHelpers.getField(photo.getAttacher(), "mViewTapListener");
                assertNotNull(tap);
                tap.onViewTap(photo, 150, 250);
                assertTrue(ReflectionHelpers.getField(restored, "isHidden"));
            }
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    public void readerSettingsChoicesAndAdjustmentDialogCanBeReopened() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog sheet = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(sheet.getBehavior().isFitToContents());
                assertEquals(0.5f, sheet.getBehavior().getHalfExpandedRatio(), 0f);
                assertEquals(BottomSheetBehavior.STATE_HALF_EXPANDED, sheet.getBehavior().getState());
                sheet.findViewById(R.id.reader_scale_toggle).performClick();
                AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
                choices.getListView().performItemClick(choices.getListView().getChildAt(2), 2,
                    choices.getListView().getAdapter().getItemId(2));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(activity.getString(R.string.reader_scale_width),
                    ((android.widget.TextView) sheet.findViewById(R.id.reader_scale_selected)).getText().toString());
                assertEquals(ReaderScaleMode.FIT_WIDTH,
                    application.getSharedPreferences("Settings", 0).getInt("reader_scale_mode", -1));

                sheet.findViewById(R.id.reader_adjustments_toggle).performClick();
                AlertDialog adjustments = (AlertDialog) ShadowDialog.getLatestDialog();
                ((Slider) adjustments.findViewById(R.id.reader_brightness)).setValue(140);
                adjustments.findViewById(R.id.reader_adjustments_reset).performClick();
                assertEquals(0, application.getSharedPreferences("Settings", 0).getInt("reader_brightness", -1));
                adjustments.dismiss();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                sheet.findViewById(R.id.reader_adjustments_toggle).performClick();
                adjustments = (AlertDialog) ShadowDialog.getLatestDialog();
                assertEquals(100f, ((Slider) adjustments.findViewById(R.id.reader_brightness)).getValue(), 0f);
                adjustments.dismiss();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                View decor = sheet.getWindow().getDecorView();
                float density = activity.getResources().getDisplayMetrics().density;
                decor.layout(0, 0, Math.round(360 * density), Math.round(640 * density));
                decor.layout(0, 0, Math.round(640 * density), Math.round(320 * density));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(BottomSheetBehavior.STATE_EXPANDED, sheet.getBehavior().getState());
                sheet.dismiss();
            }
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp")
    public void readerSettingsOpenExpandedOnShortScreens() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                controller.get().findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog sheet = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(BottomSheetBehavior.STATE_EXPANDED, sheet.getBehavior().getState());
                sheet.dismiss();
            }
        }
    }

    @Test
    public void readerSettingsApplyImmediatelyAndPersistAcrossRecreation() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ViewPager2 pager = activity.findViewById(R.id.container);
                pager.setCurrentItem(1, false);
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                dialog.findViewById(R.id.reader_vertical).performClick();
                assertEquals(ViewPager2.ORIENTATION_VERTICAL, pager.getOrientation());
                assertEquals(1, pager.getCurrentItem());
                dialog.findViewById(R.id.reader_orientation_portrait).performClick();
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.getRequestedOrientation());
                assertEquals(1, application.getSharedPreferences("Settings", 0)
                    .getInt("reader_orientation", -1));
                dialog.findViewById(R.id.reader_tap_action_none).performClick();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_tap_action_none)).isChecked());
                assertEquals(2, application.getSharedPreferences("Settings", 0)
                    .getInt("reader_tap_action", -1));
                dialog.findViewById(R.id.reader_filter_grayscale).performClick();
                assertEquals(1, application.getSharedPreferences("Settings", 0)
                    .getInt("reader_filter", -1));
                dialog.findViewById(R.id.reader_scale_width).performClick();
                assertEquals(ReaderScaleMode.FIT_WIDTH,
                    application.getSharedPreferences("Settings", 0).getInt("reader_scale_mode", -1));
                ((MaterialSwitch) dialog.findViewById(R.id.reader_auto_crop)).setChecked(true);
                assertTrue(application.getSharedPreferences("Settings", 0)
                    .getBoolean("reader_auto_crop", false));
                ((Slider) dialog.findViewById(R.id.reader_brightness)).setValue(140);
                ((Slider) dialog.findViewById(R.id.reader_contrast)).setValue(70);
                ((Slider) dialog.findViewById(R.id.reader_saturation)).setValue(125);
                assertEquals(40, application.getSharedPreferences("Settings", 0).getInt("reader_brightness", 0));
                assertEquals(-30, application.getSharedPreferences("Settings", 0).getInt("reader_contrast", 0));
                assertEquals(25, application.getSharedPreferences("Settings", 0).getInt("reader_saturation", 0));
                dialog.findViewById(R.id.reader_tap_action_controls).performClick();
                ((MaterialSwitch) dialog.findViewById(R.id.reader_volume_turn)).setChecked(false);
                ((MaterialSwitch) dialog.findViewById(R.id.reader_instant_turn)).setChecked(true);
                assertFalse(Global.isButtonChangePage());
                assertFalse(Global.volumeOverride());
                assertTrue(application.getSharedPreferences("Settings", 0).getBoolean("instant_page_turn", false));
                assertFalse(application.getSharedPreferences("Settings", 0).getBoolean("change_page_buttons", true));
                assertFalse(application.getSharedPreferences("Settings", 0).getBoolean("volume_override", true));
                Global.initFromShared(application);
                assertFalse(Global.isButtonChangePage());
                assertFalse(Global.volumeOverride());
                dialog.dismiss();
                controller.recreate();
                activity = controller.get();
                assertEquals(ViewPager2.ORIENTATION_VERTICAL,
                    ((ViewPager2) activity.findViewById(R.id.container)).getOrientation());
                activity.findViewById(R.id.reader_settings).performClick();
                dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_vertical)).isChecked());
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_filter_grayscale)).isChecked());
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_scale_width)).isChecked());
                assertTrue(((MaterialSwitch) dialog.findViewById(R.id.reader_auto_crop)).isChecked());
                assertEquals(140f, ((Slider) dialog.findViewById(R.id.reader_brightness)).getValue(), 0f);
                assertEquals(70f, ((Slider) dialog.findViewById(R.id.reader_contrast)).getValue(), 0f);
                assertEquals(125f, ((Slider) dialog.findViewById(R.id.reader_saturation)).getValue(), 0f);
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_tap_action_controls)).isChecked());
                assertFalse(((MaterialSwitch) dialog.findViewById(R.id.reader_volume_turn)).isChecked());
                assertTrue(((MaterialSwitch) dialog.findViewById(R.id.reader_instant_turn)).isChecked());
                dialog.dismiss();
            }
        }
    }

    @Test
    public void globalTapSwitchReplacesDefaultActionWithoutChangingGalleryOverrides() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File firstFolder = galleryFolder();
        File secondFolder = galleryFolder();
        assertTrue(new File(firstFolder, ".82128").createNewFile());
        assertTrue(new File(secondFolder, ".82129").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("change_page_buttons", false).putInt("reader_tap_action", 2)
            .putInt("reader_tap_action_82128", 2).commit();
        Global.initFromShared(application);
        try (ActivityController<SettingsActivity> settings = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            androidx.preference.SwitchPreferenceCompat tapTurn = settings.get().fragment.findPreference("change_page_buttons");
            assertNotNull(tapTurn);
            assertFalse(tapTurn.isChecked());
            tapTurn.performClick();
            assertTrue(tapTurn.isChecked());
            assertTrue(Global.isButtonChangePage());
            assertFalse(application.getSharedPreferences("Settings", 0).contains("reader_tap_action"));
            assertEquals(2, application.getSharedPreferences("Settings", 0).getInt("reader_tap_action_82128", -1));
        }
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> first = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, firstFolder)).setup()) {
                assertEquals(2, (int) ReflectionHelpers.callInstanceMethod(first.get(), "effectiveReaderTapAction"));
            }
            try (ActivityController<ZoomActivity> second = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, secondFolder)).setup()) {
                assertEquals(1, (int) ReflectionHelpers.callInstanceMethod(second.get(), "effectiveReaderTapAction"));
            }
        }
    }

    @Test
    public void tapActionSelectionDoesNotChangeOtherGalleries() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File firstFolder = galleryFolder();
        File secondFolder = galleryFolder();
        assertTrue(new File(firstFolder, ".82128").createNewFile());
        assertTrue(new File(secondFolder, ".82129").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putInt("reader_tap_action", 2).putBoolean("change_page_buttons", false).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> first = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, firstFolder)).setup()) {
                ZoomActivity activity = first.get();
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_tap_action_none)).isChecked());
                dialog.findViewById(R.id.reader_tap_action_toggle).performClick();
                AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
                choices.getListView().performItemClick(choices.getListView().getChildAt(0), 0,
                    choices.getListView().getAdapter().getItemId(0));
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_tap_action_edge)).isChecked());
                assertEquals(1, application.getSharedPreferences("Settings", 0).getInt("reader_tap_action_82128", -1));
                assertEquals(2, application.getSharedPreferences("Settings", 0).getInt("reader_tap_action", -1));
                assertFalse(Global.isButtonChangePage());
                dialog.findViewById(R.id.reader_tap_action_none).performClick();
                assertEquals(2, application.getSharedPreferences("Settings", 0).getInt("reader_tap_action_82128", -1));
                dialog.findViewById(R.id.reader_tap_action_controls).performClick();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_tap_action_controls)).isChecked());
                dialog.dismiss();
            }
            try (ActivityController<ZoomActivity> second = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, secondFolder)).setup()) {
                ZoomActivity activity = second.get();
                assertEquals(2, (int) ReflectionHelpers.callInstanceMethod(activity, "effectiveReaderTapAction"));
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_tap_action_none)).isChecked());
                dialog.dismiss();
                application.getSharedPreferences("Settings", 0).edit().remove("reader_tap_action").apply();
                Global.setButtonChangePage(application, true);
                assertEquals(1, (int) ReflectionHelpers.callInstanceMethod(activity, "effectiveReaderTapAction"));
                Global.setButtonChangePage(application, false);
                assertEquals(0, (int) ReflectionHelpers.callInstanceMethod(activity, "effectiveReaderTapAction"));
            }
            try (ActivityController<ZoomActivity> first = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, firstFolder)).setup()) {
                assertEquals(0, (int) ReflectionHelpers.callInstanceMethod(first.get(), "effectiveReaderTapAction"));
            }
        }
    }

    @Test
    public void pagedAppearanceSurvivesViewRecreation() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "appearance-page").commitNow();
                fragment.setScaleMode(ReaderScaleMode.FIT_WIDTH);
                fragment.setFilterMode(2);
                fragment.setAutoCrop(true);
                fragment.setAdjustments(10, 20, -30);
                activity.getSupportFragmentManager().beginTransaction().detach(fragment).commitNow();
                activity.getSupportFragmentManager().beginTransaction().attach(fragment).commitNow();
                assertEquals(ReaderScaleMode.FIT_WIDTH, (int) ReflectionHelpers.getField(fragment, "scaleMode"));
                assertEquals(2, (int) ReflectionHelpers.getField(fragment, "filterMode"));
                assertTrue(ReflectionHelpers.getField(fragment, "autoCrop"));
                assertEquals(10, (int) ReflectionHelpers.getField(fragment, "brightness"));
                assertEquals(20, (int) ReflectionHelpers.getField(fragment, "contrast"));
                assertEquals(-30, (int) ReflectionHelpers.getField(fragment, "saturation"));
            }
        }
    }

    @Test
    public void doublePageAppearanceSurvivesViewAndActivityRecreation() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                DoublePageFragment spread = DoublePageFragment.newInstance(gallery, 1, 2,
                    gallery.getGalleryFolder(), ReaderScaleMode.SMART);
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, spread, "appearance-spread").commitNow();
                spread.setScaleMode(ReaderScaleMode.FIT_WIDTH);
                spread.setFilterMode(2);
                spread.setAutoCrop(true);
                spread.setAdjustments(10, 20, -30);
                activity.getSupportFragmentManager().beginTransaction().detach(spread).commitNow();
                activity.getSupportFragmentManager().beginTransaction().attach(spread).commitNow();
                assertAppearance(spread.pageFragment(1));
                assertAppearance(spread.pageFragment(2));
                controller.recreate();
                spread = (DoublePageFragment) controller.get().getSupportFragmentManager()
                    .findFragmentByTag("appearance-spread");
                assertNotNull(spread);
                assertAppearance(spread.pageFragment(1));
                assertAppearance(spread.pageFragment(2));
            }
        }
    }

    private void assertAppearance(ZoomFragment fragment) {
        assertNotNull(fragment);
        assertEquals(ReaderScaleMode.FIT_WIDTH, (int) ReflectionHelpers.getField(fragment, "scaleMode"));
        assertEquals(2, (int) ReflectionHelpers.getField(fragment, "filterMode"));
        assertTrue(ReflectionHelpers.getField(fragment, "autoCrop"));
        assertEquals(10, (int) ReflectionHelpers.getField(fragment, "brightness"));
        assertEquals(20, (int) ReflectionHelpers.getField(fragment, "contrast"));
        assertEquals(-30, (int) ReflectionHelpers.getField(fragment, "saturation"));
    }

    @Test
    public void validGalleryFilterDoesNotReadInvalidGlobalFallback() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, ".82128").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putString("reader_filter", "invalid").putInt("reader_filter_82128", 2).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                assertEquals(2, (int) ReflectionHelpers.getField(controller.get(), "readerFilterMode"));
            }
        }
    }

    @Test
    public void readerPresetUpdatesControlsAndAllowsFurtherChanges() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                dialog.findViewById(R.id.reader_preset_scan).performClick();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_filter_grayscale)).isChecked());
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_background_white)).isChecked());
                assertTrue(((MaterialSwitch) dialog.findViewById(R.id.reader_auto_crop)).isChecked());
                assertEquals(104f, ((Slider) dialog.findViewById(R.id.reader_brightness)).getValue(), 0f);
                assertEquals(118f, ((Slider) dialog.findViewById(R.id.reader_contrast)).getValue(), 0f);
                assertEquals(0f, ((Slider) dialog.findViewById(R.id.reader_saturation)).getValue(), 0f);
                assertEquals("-100", ((android.widget.TextView) dialog.findViewById(R.id.reader_saturation_value)).getText().toString());
                assertEquals(-100, application.getSharedPreferences("Settings", 0).getInt("reader_saturation", 0));

                dialog.findViewById(R.id.reader_preset_night).performClick();
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_filter_none)).isChecked());
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_background_black)).isChecked());
                assertFalse(((MaterialSwitch) dialog.findViewById(R.id.reader_auto_crop)).isChecked());
                assertEquals(88f, ((Slider) dialog.findViewById(R.id.reader_brightness)).getValue(), 0f);
                assertEquals(108f, ((Slider) dialog.findViewById(R.id.reader_contrast)).getValue(), 0f);
                assertEquals(92f, ((Slider) dialog.findViewById(R.id.reader_saturation)).getValue(), 0f);
                ((Slider) dialog.findViewById(R.id.reader_saturation)).setValue(120);
                assertEquals(20, application.getSharedPreferences("Settings", 0).getInt("reader_saturation", 0));
                dialog.dismiss();
                activity.findViewById(R.id.reader_settings).performClick();
                dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertEquals(120f, ((Slider) dialog.findViewById(R.id.reader_saturation)).getValue(), 0f);
                assertTrue(((android.widget.RadioButton) dialog.findViewById(R.id.reader_background_black)).isChecked());
                dialog.dismiss();
            }
        }
    }

    @Test
    public void readerBackgroundAppliesAndPersistsAcrossRecreation() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                dialog.findViewById(R.id.reader_background_black).performClick();
                assertEquals(android.graphics.Color.BLACK,
                    ((ColorDrawable) activity.findViewById(R.id.container).getBackground()).getColor());
                assertEquals(1, application.getSharedPreferences("Settings", 0)
                    .getInt("reader_background", 0));
                dialog.dismiss();
                controller.recreate();
                activity = controller.get();
                assertEquals(android.graphics.Color.BLACK,
                    ((ColorDrawable) activity.findViewById(R.id.container).getBackground()).getColor());
            }
        }
    }

    @Test
    public void readerBackgroundPreferenceIsScopedPerGalleryWithGlobalFallback() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File darkFolder = galleryFolder();
        File lightFolder = galleryFolder();
        assertTrue(new File(darkFolder, ".83201").createNewFile());
        assertTrue(new File(lightFolder, ".83202").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putInt("reader_background", 3).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> darkController = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, darkFolder)).setup()) {
                ZoomActivity dark = darkController.get();
                GenericGallery darkGallery = ReflectionHelpers.getField(dark, "gallery");
                dark.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                dialog.findViewById(R.id.reader_background_black).performClick();
                assertEquals(1, application.getSharedPreferences("Settings", 0)
                    .getInt("reader_background_" + darkGallery.getId(), -1));
                assertEquals(Color.BLACK,
                    ((ColorDrawable) dark.findViewById(R.id.container).getBackground()).getColor());
                dialog.dismiss();
            }
            try (ActivityController<ZoomActivity> lightController = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, lightFolder)).setup()) {
                ZoomActivity light = lightController.get();
                GenericGallery lightGallery = ReflectionHelpers.getField(light, "gallery");
                assertEquals(Color.WHITE,
                    ((ColorDrawable) light.findViewById(R.id.container).getBackground()).getColor());
                assertFalse(application.getSharedPreferences("Settings", 0)
                    .contains("reader_background_" + lightGallery.getId()));
            }
            try (ActivityController<ZoomActivity> restoredController = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, darkFolder)).setup()) {
                assertEquals(Color.BLACK,
                    ((ColorDrawable) restoredController.get().findViewById(R.id.container).getBackground()).getColor());
            }
        }
    }

    @Test
    public void readerBookmarkTogglesAndUpdatesIcon() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                Menu menu = new MenuBuilder(activity);
                activity.getMenuInflater().inflate(R.menu.menu_zoom, menu);
                MenuItem bookmark = menu.findItem(R.id.bookmark);
                activity.onCreateOptionsMenu(menu);
                assertEquals(R.drawable.ic_bookmark_border,
                    ((Integer) ReflectionHelpers.getField(bookmark, "mIconResId")).intValue());
                int galleryId = ((GenericGallery) ReflectionHelpers.getField(activity, "gallery")).getId();
                activity.onOptionsItemSelected(bookmark);
                if (galleryId > 0) {
                    assertEquals(1, Queries.ResumeTable.pageFromId(galleryId));
                    activity.onCreateOptionsMenu(menu);
                    assertEquals(R.drawable.ic_bookmark,
                        ((Integer) ReflectionHelpers.getField(bookmark, "mIconResId")).intValue());
                    activity.onOptionsItemSelected(bookmark);
                    assertEquals(-1, Queries.ResumeTable.pageFromId(galleryId));
                } else {
                    assertEquals(-1, Queries.ResumeTable.pageFromId(galleryId));
                }
            }
        }
    }

    @Test
    public void bookmarkSheetScrollsAndOpensOrDeletesTheSelectedPage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, ".84002").createNewFile());
        for (int page = 4; page <= 20; page++) assertTrue(new File(folder, page + ".png").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Queries.ReaderBookmarkTable.deleteForGallery(84002);
            for (int page = 1; page <= 20; page++) {
                assertTrue(Queries.ReaderBookmarkTable.upsert(84002, page, "Marker " + page, "Note") > 0);
            }
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReflectionHelpers.callInstanceMethod(activity, "showReaderBookmarks");
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                RecyclerView list = dialog.findViewById(R.id.reader_bookmark_list);
                assertNotNull(list);
                assertEquals(20, list.getAdapter().getItemCount());
                list.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
                list.layout(0, 0, 500, 400);
                list.scrollToPosition(19);
                list.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
                list.layout(0, 0, 500, 400);
                RecyclerView.ViewHolder last = list.findViewHolderForAdapterPosition(19);
                assertNotNull(last);
                assertEquals(list.getWidth() - list.getPaddingLeft() - list.getPaddingRight(), last.itemView.getWidth());
                View delete = ((android.view.ViewGroup) last.itemView).getChildAt(1);
                assertEquals(activity.getString(R.string.reader_bookmark_delete_page, 20), delete.getContentDescription());
                delete.performClick();
                assertEquals(19, list.getAdapter().getItemCount());
                assertEquals(19, Queries.ReaderBookmarkTable.getForGallery(84002).size());
                list.scrollToPosition(18);
                list.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
                list.layout(0, 0, 500, 400);
                RecyclerView.ViewHolder selected = list.findViewHolderForAdapterPosition(18);
                assertNotNull(selected);
                ((android.view.ViewGroup) selected.itemView).getChildAt(0).performClick();
                assertEquals(18, ((ReaderNavigation) ReflectionHelpers.getField(activity, "readerNavigation")).currentPage());
                assertFalse(dialog.isShowing());
            } finally {
                Queries.ReaderBookmarkTable.deleteForGallery(84002);
            }
        }
    }

    @Test
    public void invalidInstantTurnPreferenceFallsBackAndCanBeReplaced() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putString("instant_page_turn", "invalid").commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                MaterialSwitch instant = dialog.findViewById(R.id.reader_instant_turn);
                assertFalse(instant.isChecked());
                instant.setChecked(true);
                assertTrue(application.getSharedPreferences("Settings", 0).getBoolean("instant_page_turn", false));
                dialog.dismiss();
            }
        }
    }

    @Test
    public void pagePreviewMarksCurrentPageAndJumpsToSelectedPage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ViewPager2 pager = activity.findViewById(R.id.container);
                pager.setCurrentItem(1, false);
                activity.findViewById(R.id.reader_page_preview).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                RecyclerView grid = dialog.findViewById(R.id.reader_page_grid);
                assertNotNull(grid);
                assertEquals(3, grid.getAdapter().getItemCount());
                grid.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY));
                grid.layout(0, 0, 900, 1000);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                RecyclerView.ViewHolder current = grid.findViewHolderForAdapterPosition(1);
                RecyclerView.ViewHolder third = grid.findViewHolderForAdapterPosition(2);
                assertNotNull(current);
                assertNotNull(third);
                assertEquals(activity.getString(R.string.reader_preview_current_page, 2),
                    current.itemView.getContentDescription());
                third.itemView.performClick();
                assertEquals(2, pager.getCurrentItem());
                assertFalse(dialog.isShowing());
            }
        }
    }

    @Test
    public void readerNavigationBoundsPageRequests() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ReaderNavigation navigation = ReflectionHelpers.getField(controller.get(), "readerNavigation");
                assertEquals(3, navigation.pageCount());
                navigation.goToPage(99, false);
                assertEquals(2, navigation.currentPage());
                navigation.goToPage(-1, false);
                assertEquals(0, navigation.currentPage());
            }
        }
    }

    @Test
    public void continuousModeSwitchesAndRetainsCurrentPage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ((ViewPager2) activity.findViewById(R.id.container)).setCurrentItem(1, false);
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                dialog.findViewById(R.id.reader_continuous).performClick();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertTrue(navigation instanceof ContinuousReaderNavigation);
                assertEquals(1, navigation.currentPage());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.continuous_reader).getVisibility());
                navigation.goToPage(2, false);
                assertEquals(2, navigation.currentPage());
                dialog.findViewById(R.id.reader_vertical).performClick();
                assertEquals(2, ((ViewPager2) activity.findViewById(R.id.container)).getCurrentItem());
                assertEquals(View.GONE, activity.findViewById(R.id.continuous_reader).getVisibility());
                dialog.findViewById(R.id.reader_continuous).performClick();
                dialog.dismiss();
                navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertEquals(2, navigation.currentPage());
                controller.recreate();
                activity = controller.get();
                navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertTrue(navigation instanceof ContinuousReaderNavigation);
                assertEquals(2, navigation.currentPage());
                navigation.goToPage(1, false);
                activity.findViewById(R.id.reader_settings).performClick();
                dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                dialog.findViewById(R.id.reader_horizontal).performClick();
                dialog.dismiss();
                assertEquals(1, ((ViewPager2) activity.findViewById(R.id.container)).getCurrentItem());
                ReflectionHelpers.callInstanceMethod(activity, "setContinuousMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
                ReflectionHelpers.callInstanceMethod(activity, "changeScrollTypeDialog");
                AlertDialog direction = (AlertDialog) ShadowDialog.getLatestDialog();
                direction.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.container).getVisibility());
                assertEquals(1, ((ViewPager2) activity.findViewById(R.id.container)).getCurrentItem());
            }
        }
    }

    @Test
    public void readerModePreferenceIsScopedPerGalleryWithGlobalFallback() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File continuousFolder = galleryFolder();
        File pagedFolder = galleryFolder();
        assertTrue(new File(continuousFolder, ".83101").createNewFile());
        assertTrue(new File(pagedFolder, ".83102").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", false).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> firstController = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, continuousFolder)).setup()) {
                ZoomActivity first = firstController.get();
                GenericGallery firstGallery = ReflectionHelpers.getField(first, "gallery");
                assertTrue(firstGallery.getId() > 0);
                assertFalse((boolean) ReflectionHelpers.getField(first, "continuousMode"));
                ReflectionHelpers.callInstanceMethod(first, "setContinuousMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
                assertTrue((boolean) ReflectionHelpers.getField(first, "continuousMode"));
                assertTrue(application.getSharedPreferences("Settings", 0)
                    .getBoolean("reader_mode_" + firstGallery.getId(), false));
            }
            try (ActivityController<ZoomActivity> secondController = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, pagedFolder)).setup()) {
                ZoomActivity second = secondController.get();
                GenericGallery secondGallery = ReflectionHelpers.getField(second, "gallery");
                assertTrue(secondGallery.getId() > 0);
                assertFalse((boolean) ReflectionHelpers.getField(second, "continuousMode"));
                assertFalse(application.getSharedPreferences("Settings", 0)
                    .getBoolean("reader_mode_" + secondGallery.getId(), false));
            }
            try (ActivityController<ZoomActivity> restoredController = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, continuousFolder)).setup()) {
                assertTrue((boolean) ReflectionHelpers.getField(restoredController.get(), "continuousMode"));
            }
        }
    }

    @Test
    public void continuousRotationSurvivesRecreationAndDisclosesOriginalExport() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        application.getSharedPreferences("DebugDisplay", 0).edit().putBoolean("mask_images", false).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                layoutActivity(activity);
                RecyclerView list = activity.findViewById(R.id.continuous_reader);
                RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(0);
                assertNotNull(holder);
                holder.itemView.findViewById(R.id.continuous_page_status).setVisibility(View.GONE);
                android.widget.ImageView image = holder.itemView.findViewById(R.id.continuous_page_image);
                image.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888)));
                Menu menu = new MenuBuilder(activity);
                activity.getMenuInflater().inflate(R.menu.menu_zoom, menu);
                activity.onOptionsItemSelected(menu.findItem(R.id.rotate));
                ReaderPageRotations rotations = ReflectionHelpers.getField(activity, "continuousRotations");
                assertEquals(270, rotations.angle(0));
                assertEquals(0, rotations.angle(1));
                assertEquals(View.VISIBLE, holder.itemView.findViewById(R.id.continuous_page_status).getVisibility());

                controller.recreate();
                activity = controller.get();
                rotations = ReflectionHelpers.getField(activity, "continuousRotations");
                assertEquals(270, rotations.angle(0));
                layoutActivity(activity);
                list = activity.findViewById(R.id.continuous_reader);
                holder = list.findViewHolderForAdapterPosition(0);
                assertNotNull(holder);
                holder.itemView.findViewById(R.id.continuous_page_status).setVisibility(View.GONE);
                image = holder.itemView.findViewById(R.id.continuous_page_image);
                image.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888)));
                menu = new MenuBuilder(activity);
                activity.getMenuInflater().inflate(R.menu.menu_zoom, menu);
                activity.onOptionsItemSelected(menu.findItem(R.id.share));
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(dialog.isShowing());
                assertEquals(activity.getString(R.string.reader_export_original_rotation),
                    ((android.widget.TextView) dialog.findViewById(android.R.id.message)).getText().toString());
                assertNull(ReflectionHelpers.getField(activity, "pageExportTask"));
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                assertNull(ReflectionHelpers.getField(activity, "pageExportTask"));
            }
        } finally {
            application.getSharedPreferences("DebugDisplay", 0).edit().clear().commit();
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void continuousSaveUsesSelectedSourceAfterPageChange() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, ".82129").createNewFile());
        try (FileOutputStream output = new FileOutputStream(new File(folder, "2.png"))) {
            assertTrue(Bitmap.createBitmap(8, 12, Bitmap.Config.ARGB_8888)
                .compress(Bitmap.CompressFormat.PNG, 100, output));
            output.write(new byte[]{7, 8, 9});
        }
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        application.getSharedPreferences("DebugDisplay", 0).edit().putBoolean("mask_images", false).commit();
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.READ_EXTERNAL_STORAGE);
        Global.initFromShared(application);
        File previousScreenFolder = Global.SCREENFOLDER;
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                Global.SCREENFOLDER = temporaryFolder.newFolder("screens");
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                layoutActivity(activity);
                RecyclerView list = activity.findViewById(R.id.continuous_reader);
                RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(1);
                assertNotNull(holder);
                holder.itemView.findViewById(R.id.continuous_page_status).setVisibility(View.VISIBLE);
                assertNull(ReflectionHelpers.callInstanceMethod(activity, "continuousPageSource",
                    ReflectionHelpers.ClassParameter.from(int.class, 1)));
                holder.itemView.findViewById(R.id.continuous_page_status).setVisibility(View.GONE);
                android.widget.ImageView image = holder.itemView.findViewById(R.id.continuous_page_image);
                image.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)));
                application.getSharedPreferences("DebugDisplay", 0).edit().putBoolean("mask_images", true).commit();
                assertNull(ReflectionHelpers.callInstanceMethod(activity, "continuousPageSource",
                    ReflectionHelpers.ClassParameter.from(int.class, 1)));
                application.getSharedPreferences("DebugDisplay", 0).edit().putBoolean("mask_images", false).commit();
                Menu menu = new MenuBuilder(activity);
                activity.getMenuInflater().inflate(R.menu.menu_zoom, menu);
                activity.onOptionsItemSelected(menu.findItem(R.id.save_page));
                Future<?> task = ReflectionHelpers.getField(activity, "pageExportTask");
                assertNotNull(task);
                navigation.goToPage(2, false);
                task.get(10, TimeUnit.SECONDS);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                File saved = new File(Global.SCREENFOLDER, "82129-2.png");
                assertArrayEquals(Files.readAllBytes(new File(folder, "2.png").toPath()), Files.readAllBytes(saved.toPath()));
                assertFalse(new File(Global.SCREENFOLDER, "82129-3.png").exists());
                ReflectionHelpers.callInstanceMethod(activity, "exportContinuousPage",
                    ReflectionHelpers.ClassParameter.from(int.class, 1),
                    ReflectionHelpers.ClassParameter.from(Object.class, android.net.Uri.parse("https://example.invalid/page.png")),
                    ReflectionHelpers.ClassParameter.from(boolean.class, true),
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
                assertSame(task, ReflectionHelpers.getField(activity, "pageExportTask"));
                assertEquals(activity.getString(R.string.reader_page_unavailable), ShadowToast.getTextOfLatestToast());

                navigation.goToPage(1, false);
                layoutActivity(activity);
                holder = list.findViewHolderForAdapterPosition(1);
                assertNotNull(holder);
                holder.itemView.findViewById(R.id.continuous_page_status).setVisibility(View.GONE);
                image = holder.itemView.findViewById(R.id.continuous_page_image);
                image.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)));
                assertEquals(1, navigation.currentPage());
                ReflectionHelpers.setField(holder, "source", new PageFile(new File(folder, "1.png"), 1));
                assertNotNull(ReflectionHelpers.callInstanceMethod(activity, "continuousPageSource",
                    ReflectionHelpers.ClassParameter.from(int.class, 1)));
                activity.onOptionsItemSelected(menu.findItem(R.id.share));
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(dialog.isShowing());
                ReflectionHelpers.setField(holder, "source", new PageFile(new File(folder, "2.png"), 2));
                navigation.goToPage(2, false);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Future<?> shareTask = ReflectionHelpers.getField(activity, "pageExportTask");
                assertTrue("Share did not start: " + ShadowToast.getTextOfLatestToast(), shareTask != task);
                task = shareTask;
                task.get(10, TimeUnit.SECONDS);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Intent chooser = Shadows.shadowOf(activity).getNextStartedActivity();
                File[] sharedFiles = new File(application.getCacheDir(), "reader-share").listFiles();
                assertNotNull(sharedFiles);
                assertEquals(1, sharedFiles.length);
                assertArrayEquals(Files.readAllBytes(new File(folder, "1.png").toPath()),
                    Files.readAllBytes(sharedFiles[0].toPath()));
                // AndroidX FileProvider cannot resolve the Windows-hosted Robolectric cache path.
                if (File.separatorChar == '/') {
                    assertNotNull(chooser);
                    assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
                    Intent share = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
                    assertEquals("image/png", share.getType());
                    android.net.Uri shared = share.getParcelableExtra(Intent.EXTRA_STREAM);
                    try (java.io.InputStream stream = activity.getContentResolver().openInputStream(shared)) {
                        assertArrayEquals(Files.readAllBytes(new File(folder, "1.png").toPath()), stream.readAllBytes());
                    }
                }

                ReflectionHelpers.setField(activity, "pendingContinuousSave", 1);
                ReflectionHelpers.setField(activity, "pendingContinuousSource", new File(folder, "1.png"));
                controller.recreate();
                activity = controller.get();
                assertEquals(Integer.valueOf(1), ReflectionHelpers.getField(activity, "pendingContinuousSave"));
                activity.onRequestPermissionsResult(1, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    new int[]{PackageManager.PERMISSION_GRANTED});
                task = ReflectionHelpers.getField(activity, "pageExportTask");
                assertNotNull(task);
                task.get(10, TimeUnit.SECONDS);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                saved = new File(Global.SCREENFOLDER, "82129-2.png");
                assertArrayEquals(Files.readAllBytes(new File(folder, "1.png").toPath()), Files.readAllBytes(saved.toPath()));
            }
        } finally {
            Global.SCREENFOLDER = previousScreenFolder;
            application.getSharedPreferences("DebugDisplay", 0).edit().clear().commit();
        }
    }

    @Test
    public void continuousViewportStaysFixedWhenControlsAreToggled() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                assertEquals(0, activity.getWindow().getAttributes().flags
                    & android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
                int layoutFlags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                assertEquals(layoutFlags, activity.getWindow().getDecorView().getSystemUiVisibility() & layoutFlags);
                View content = activity.findViewById(android.R.id.content);
                content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
                content.layout(0, 0, 1080, 1920);
                View viewport = activity.findViewById(R.id.continuous_reader);
                View toolbar = activity.findViewById(R.id.reader_toolbar_container);
                View controls = activity.findViewById(R.id.master_layout);
                View pageSwitcher = activity.findViewById(R.id.page_switcher);
                assertEquals(0, viewport.getTop());
                assertEquals(1920, viewport.getBottom());
                int visibleHeight = viewport.getHeight();
                assertTrue(visibleHeight > 0);
                toolbar.setVisibility(View.GONE);
                controls.setVisibility(View.GONE);
                pageSwitcher.setVisibility(View.GONE);
                content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
                content.layout(0, 0, 1080, 1920);
                assertEquals(visibleHeight, viewport.getHeight());
                assertEquals(0, viewport.getTop());
                toolbar.setVisibility(View.VISIBLE);
                controls.setVisibility(View.VISIBLE);
                pageSwitcher.setVisibility(View.VISIBLE);
                content.requestLayout();
                content.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
                content.layout(0, 0, 1920, 1080);
                assertEquals(0, viewport.getTop());
                assertEquals(1080, viewport.getBottom());
            }
        }
    }

    @Test
    public void autoScrollWaitsForLoadingAndStopsOnPageError() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                RecyclerView recycler = activity.findViewById(R.id.continuous_reader);
                recycler.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                    @androidx.annotation.NonNull
                    @Override public RecyclerView.ViewHolder onCreateViewHolder(
                        @androidx.annotation.NonNull android.view.ViewGroup parent, int type) {
                        android.widget.FrameLayout page = new android.widget.FrameLayout(activity);
                        page.setLayoutParams(new RecyclerView.LayoutParams(-1, 1200));
                        android.widget.ImageView image = new android.widget.ImageView(activity);
                        image.setId(R.id.continuous_page_image);
                        image.setImageDrawable(new ColorDrawable(Color.BLACK));
                        page.addView(image);
                        android.widget.FrameLayout status = new android.widget.FrameLayout(activity);
                        status.setId(R.id.continuous_page_status);
                        View error = new View(activity);
                        error.setId(R.id.continuous_page_error);
                        error.setVisibility(View.GONE);
                        status.addView(error);
                        page.addView(status);
                        return new RecyclerView.ViewHolder(page) {};
                    }
                    @Override public void onBindViewHolder(@androidx.annotation.NonNull RecyclerView.ViewHolder holder, int position) {}
                    @Override public int getItemCount() { return 3; }
                });
                layoutActivity(activity);
                View page = recycler.getChildAt(0);
                assertNotNull(page);
                Runnable tick = ReflectionHelpers.getField(activity, "autoScrollTask");
                ReflectionHelpers.setField(activity, "autoScrolling", true);
                ReflectionHelpers.setField(activity, "autoScrollLastFrame", android.os.SystemClock.uptimeMillis() - 100);
                int originalTop = page.getTop();
                tick.run();
                assertEquals(originalTop, page.getTop());
                assertTrue((boolean) ReflectionHelpers.getField(activity, "autoScrolling"));

                page.findViewById(R.id.continuous_page_status).setVisibility(View.GONE);
                layoutActivity(activity);
                recycler.getViewTreeObserver().dispatchOnGlobalLayout();
                layoutActivity(activity);
                ReflectionHelpers.setField(activity, "autoScrollLastFrame", android.os.SystemClock.uptimeMillis() - 100);
                tick.run();
                assertTrue(page.getTop() < originalTop);
                originalTop = page.getTop();
                page.findViewById(R.id.continuous_page_status).setVisibility(View.VISIBLE);
                page.findViewById(R.id.continuous_page_error).setVisibility(View.VISIBLE);
                tick.run();
                assertEquals(originalTop, page.getTop());
                assertFalse((boolean) ReflectionHelpers.getField(activity, "autoScrolling"));

                page.findViewById(R.id.continuous_page_status).setVisibility(View.GONE);
                layoutActivity(activity);
                activity.findViewById(R.id.reader_auto_scroll).performClick();
                assertTrue((boolean) ReflectionHelpers.getField(activity, "autoScrolling"));
                ReflectionHelpers.setField(activity, "autoScrollLastFrame", android.os.SystemClock.uptimeMillis() - 100);
                tick.run();
                assertTrue(page.getTop() < originalTop);
                ReflectionHelpers.callInstanceMethod(activity, "stopAutoScroll");

                ContinuousReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPosition(new ReadingPosition(2, 0.4f));
                layoutActivity(activity);
                androidx.recyclerview.widget.LinearLayoutManager layout =
                    (androidx.recyclerview.widget.LinearLayoutManager) recycler.getLayoutManager();
                View target = layout.findViewByPosition(1);
                assertNotNull(target);
                target.findViewById(R.id.continuous_page_status).setVisibility(View.GONE);
                int targetTop = target.getTop();
                ReflectionHelpers.setField(activity, "autoScrolling", true);
                ReflectionHelpers.setField(activity, "autoScrollLastFrame", android.os.SystemClock.uptimeMillis() - 100);
                tick.run();
                assertEquals(targetTop, target.getTop());
                assertEquals(0.4f, navigation.currentPosition().offset, 0.001f);
                layoutActivity(activity);
                recycler.getViewTreeObserver().dispatchOnGlobalLayout();
                layoutActivity(activity);
                recycler.getViewTreeObserver().dispatchOnGlobalLayout();
                layoutActivity(activity);
                target = layout.findViewByPosition(1);
                assertNotNull(target);
                assertEquals(-480, target.getTop());
                ReflectionHelpers.setField(activity, "autoScrollLastFrame", android.os.SystemClock.uptimeMillis() - 100);
                tick.run();
                assertTrue(target.getTop() < -480);
                ReflectionHelpers.callInstanceMethod(activity, "stopAutoScroll");
            }
        }
    }

    @Test
    public void manualNavigationAndPreviewStopAutoScroll() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                ReflectionHelpers.setField(activity, "autoScrolling", true);
                ReflectionHelpers.callInstanceMethod(activity, "changePage",
                    ReflectionHelpers.ClassParameter.from(int.class, 2));
                assertFalse((boolean) ReflectionHelpers.getField(activity, "autoScrolling"));
                assertEquals(2, navigation.currentPage());
                assertEquals(2f, ((Slider) activity.findViewById(R.id.page_slider)).getValue(), 0f);
                assertEquals(activity.getString(R.string.reader_auto_scroll_start),
                    activity.findViewById(R.id.reader_auto_scroll).getContentDescription());

                ReflectionHelpers.setField(activity, "autoScrolling", true);
                activity.findViewById(R.id.reader_page_preview).performClick();
                assertFalse((boolean) ReflectionHelpers.getField(activity, "autoScrolling"));
                assertNotNull(ShadowDialog.getLatestDialog());
                ShadowDialog.getLatestDialog().dismiss();

                ReflectionHelpers.setField(activity, "autoScrolling", true);
                Slider slider = activity.findViewById(R.id.page_slider);
                @SuppressWarnings("unchecked")
                java.util.List<Slider.OnSliderTouchListener> listeners =
                    ReflectionHelpers.getField(slider, "touchListeners");
                listeners.get(0).onStartTrackingTouch(slider);
                assertFalse((boolean) ReflectionHelpers.getField(activity, "autoScrolling"));
            }
        }
    }

    @Test
    public void autoScrollControlIsLimitedToContinuousMode() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                View autoScroll = activity.findViewById(R.id.reader_auto_scroll);
                assertEquals(View.VISIBLE, autoScroll.getVisibility());
                assertTrue(autoScroll.hasOnClickListeners());
                assertTrue(autoScroll.performLongClick());
                assertNotNull(ShadowDialog.getLatestDialog());
                ShadowDialog.getLatestDialog().dismiss();

                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                ReflectionHelpers.callInstanceMethod(activity, "setContinuousMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false),
                    ReflectionHelpers.ClassParameter.from(int.class, navigation.currentPage()));
                assertEquals(View.GONE, autoScroll.getVisibility());
            }
        }
    }

    @Test
    public void togglingReaderControlsKeepsSystemBarLayoutStable() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                int layoutFlags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
                int appearanceFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                View decor = activity.getWindow().getDecorView();
                for (int appearance : new int[]{0, appearanceFlags}) {
                    decor.setSystemUiVisibility(appearance);
                    ReflectionHelpers.callInstanceMethod(activity, "toggleReaderControls");
                    int hidden = decor.getSystemUiVisibility();
                    ReflectionHelpers.callInstanceMethod(activity, "toggleReaderControls");
                    int shown = decor.getSystemUiVisibility();
                    assertEquals(hidden & layoutFlags, shown & layoutFlags);
                    assertEquals(appearance, hidden & appearanceFlags);
                    assertEquals(appearance, shown & appearanceFlags);
                }
            }
        }
    }

    @Test
    public void continuousPageEdgeTapsFollowReaderSetting() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        Global.setButtonChangePage(application, true);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                ReflectionHelpers.callInstanceMethod(activity, "handleReaderPageTap",
                    ReflectionHelpers.ClassParameter.from(float.class, 0.95f));
                assertEquals(2, navigation.currentPage());
                ReflectionHelpers.callInstanceMethod(activity, "handleReaderPageTap",
                    ReflectionHelpers.ClassParameter.from(float.class, 0.05f));
                assertEquals(1, navigation.currentPage());
                Global.setButtonChangePage(application, false);
                boolean wasHidden = ReflectionHelpers.getField(activity, "isHidden");
                ReflectionHelpers.callInstanceMethod(activity, "handleReaderPageTap",
                    ReflectionHelpers.ClassParameter.from(float.class, 0.95f));
                assertEquals(1, navigation.currentPage());
                assertEquals(!wasHidden, (boolean) ReflectionHelpers.getField(activity, "isHidden"));
            }
        }
    }

    @Test
    public void explicitNoActionTapModeLeavesPageAndControlsUnchanged() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true)
            .putInt("reader_tap_action", 2).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                boolean wasHidden = ReflectionHelpers.getField(activity, "isHidden");
                ReflectionHelpers.callInstanceMethod(activity, "handleReaderPageTap",
                    ReflectionHelpers.ClassParameter.from(float.class, 0.95f));
                assertEquals(1, navigation.currentPage());
                assertEquals(wasHidden, (boolean) ReflectionHelpers.getField(activity, "isHidden"));
            }
        }
    }

    @Test
    public void externalReaderKeysTurnPagesAndToggleControls() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                assertTrue(activity.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT,
                    new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
                assertEquals(2, navigation.currentPage());
                assertTrue(activity.onKeyDown(KeyEvent.KEYCODE_PAGE_UP,
                    new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_UP, 1)));
                assertEquals(2, navigation.currentPage());
                assertTrue(activity.onKeyDown(KeyEvent.KEYCODE_SPACE,
                    new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE, 0, KeyEvent.META_SHIFT_ON)));
                assertEquals(1, navigation.currentPage());
                boolean wasHidden = ReflectionHelpers.getField(activity, "isHidden");
                assertTrue(activity.onKeyDown(KeyEvent.KEYCODE_ENTER,
                    new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)));
                assertEquals(!wasHidden, (boolean) ReflectionHelpers.getField(activity, "isHidden"));
                assertTrue(activity.onKeyUp(KeyEvent.KEYCODE_ENTER,
                    new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)));
            }
        }
    }

    @Test
    public void externalLogicalKeysKeepPageOrderInRtl() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean(application.getString(R.string.preference_key_use_rtl), true)
            .putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                activity.onKeyDown(KeyEvent.KEYCODE_PAGE_DOWN,
                    new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN));
                assertEquals(2, navigation.currentPage());
                activity.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT,
                    new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
                assertEquals(1, navigation.currentPage());
            }
        } finally {
            application.getSharedPreferences("Settings", 0).edit().clear().commit();
            Global.initFromShared(application);
        }
    }

    @Test
    public void pageActionsHandleMissingAndUnloadedFragments() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ZoomFragment existing = (ZoomFragment) activity.getSupportFragmentManager().findFragmentByTag("f0");
                if (existing != null) activity.getSupportFragmentManager().beginTransaction().remove(existing).commitNow();
                Menu menu = new MenuBuilder(activity);
                activity.getMenuInflater().inflate(R.menu.menu_zoom, menu);
                for (int id : new int[]{R.id.rotate, R.id.save_page, R.id.share}) {
                    activity.onOptionsItemSelected(menu.findItem(id));
                    assertEquals(activity.getString(R.string.reader_page_unavailable), ShadowToast.getTextOfLatestToast());
                }
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment, "f0").commitNow();
                PhotoView photo = preparePhoto(fragment);
                ReflectionHelpers.setField(fragment, "completedDownload", false);
                assertNull(ReflectionHelpers.callInstanceMethod(activity, "getAvailablePageImage"));
                ReflectionHelpers.setField(fragment, "completedDownload", true);
                assertSame(photo.getDrawable(), ReflectionHelpers.callInstanceMethod(activity, "getAvailablePageImage"));
                activity.getSupportFragmentManager().beginTransaction().detach(fragment).commitNow();
                assertNull(fragment.getDrawable());
                activity.onOptionsItemSelected(menu.findItem(R.id.rotate));
                assertEquals(activity.getString(R.string.reader_page_unavailable), ShadowToast.getTextOfLatestToast());
            }
        }
    }

    @Test
    public void continuedOffsetSurvivesRecreationUntilPageChanges() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, ".82127").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Intent intent = readerIntent(application, folder);
            intent.putExtra(application.getPackageName() + ".PAGE", 2);
            intent.putExtra(application.getPackageName() + ".OFFSET", 0.4f);
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, intent).setup()) {
                controller.pause();
                ReadingPosition saved = loadProgress(82127);
                assertEquals(2, saved.page);
                assertEquals(0.4f, saved.offset, 0.001f);
                controller.resume();
                controller.recreate();
                controller.pause();
                saved = loadProgress(82127);
                assertEquals(2, saved.page);
                assertEquals(0.4f, saved.offset, 0.001f);
                controller.resume();
                ((ViewPager2) controller.get().findViewById(R.id.container)).setCurrentItem(2, false);
                saved = loadProgress(82127);
                assertEquals(3, saved.page);
                assertEquals(0f, saved.offset, 0f);
                ((ViewPager2) controller.get().findViewById(R.id.container)).setCurrentItem(1, false);
                saved = loadProgress(82127);
                assertEquals(2, saved.page);
                assertEquals(0f, saved.offset, 0f);
            }
        }
    }

    @Test
    public void continuousPositionSurvivesRecreationWhileImageIsLoading() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, ".82128").createNewFile());
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Intent intent = readerIntent(application, folder);
            intent.putExtra(application.getPackageName() + ".PAGE", 2);
            intent.putExtra(application.getPackageName() + ".OFFSET", 0.4f);
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, intent).setup()) {
                controller.pause();
                ReadingPosition position = loadProgress(82128);
                assertEquals(2, position.page);
                assertEquals(0.4f, position.offset, 0.001f);
                controller.resume().recreate().pause();
                position = loadProgress(82128);
                assertEquals(2, position.page);
                assertEquals(0.4f, position.offset, 0.001f);
                controller.resume();
                ReaderNavigation navigation = ReflectionHelpers.getField(controller.get(), "readerNavigation");
                navigation.goToPage(2, false);
                position = loadProgress(82128);
                assertEquals(3, position.page);
                assertEquals(0f, position.offset, 0f);
            }
        }
    }

    private ReadingPosition loadProgress(int id) throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<ReadingPosition> position = new AtomicReference<>();
        ReadingProgress.load(id, result -> {
            position.set(result);
            finished.countDown();
        });
        assertTrue(finished.await(5, TimeUnit.SECONDS));
        assertNotNull(position.get());
        return position.get();
    }

    @Test
    public void changingAppearanceDuringLocalRetryKeepsThePendingScan() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, "2.png").delete());
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 1, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "retry-crop-test").commitNow();
                AtomicReference<Runnable> task = new AtomicReference<>();
                ReflectionHelpers.setField(fragment, "retryExecutor", (java.util.concurrent.Executor) task::set);
                Files.copy(new File(folder, "1.png").toPath(), new File(folder, "2.png").toPath());
                fragment.requireView().findViewById(R.id.reader_retry).performClick();
                assertNotNull(task.get());
                fragment.setAutoCrop(true);
                fragment.rotate();
                task.getAndSet(null).run();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                PageFile found = ReflectionHelpers.getField(fragment, "pageFile");
                assertNotNull(found);
                assertEquals(new File(folder, "2.png").getAbsolutePath(), found.getAbsolutePath());
                ImageViewTarget<?> target = ReflectionHelpers.getField(fragment, "target");
                assertNotNull(target.getRequest());
                BaseRequestOptions<?> options = ReflectionHelpers.getField(target.getRequest(), "requestOptions");
                Object transform = options.getTransformations().get(Bitmap.class);
                assertTrue(transform instanceof com.bumptech.glide.load.MultiTransformation);
                java.util.Collection<?> transforms = ReflectionHelpers.getField(transform, "transformations");
                assertTrue(transforms.contains(new Rotate(270)));
                assertTrue(transforms.stream().anyMatch(value -> value instanceof
                    com.theskyc.nreader.components.reader.ReaderAutoCropTransformation));
                assertTrue((boolean) ReflectionHelpers.getField(fragment, "autoCrop"));
            }
        }
    }

    @Test
    public void pagedRetryFindsAFileAddedAfterOpeningAndIgnoresDestroyedView() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        assertTrue(new File(folder, "2.png").delete());
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 1, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "local-retry-test").commitNow();
                AtomicReference<Runnable> task = new AtomicReference<>();
                ReflectionHelpers.setField(fragment, "retryExecutor", (java.util.concurrent.Executor) task::set);
                assertEquals(View.VISIBLE, fragment.requireView().findViewById(R.id.reader_load_error).getVisibility());
                Files.copy(new File(folder, "1.png").toPath(), new File(folder, "2.png").toPath());
                fragment.requireView().findViewById(R.id.reader_retry).performClick();
                assertNotNull(task.get());
                fragment.loadImage(com.bumptech.glide.Priority.IMMEDIATE);
                assertEquals(View.VISIBLE, fragment.requireView().findViewById(R.id.reader_loading).getVisibility());
                task.getAndSet(null).run();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                PageFile found = ReflectionHelpers.getField(fragment, "pageFile");
                assertEquals(new File(folder, "2.png").getAbsolutePath(), found.getAbsolutePath());
                assertNotNull(((ImageViewTarget<?>) ReflectionHelpers.getField(fragment, "target")).getRequest());
                fragment.requireView().findViewById(R.id.reader_retry).performClick();
                assertNotNull(task.get());
                activity.getSupportFragmentManager().beginTransaction().remove(fragment).commitNow();
                task.getAndSet(null).run();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertNull(ReflectionHelpers.getField(fragment, "target"));
            }
        }
    }

    @Test
    public void missingPageShowsRetryAndSuccessfulRetryClearsError() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ZoomFragment fragment = ZoomFragment.newInstance(new LocalGallery(folder, true), 0, null);
                activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment, "missing-page").commitNow();
                View root = fragment.requireView();
                View error = root.findViewById(R.id.reader_load_error);
                View loading = root.findViewById(R.id.reader_loading);
                assertEquals(View.VISIBLE, error.getVisibility());
                assertEquals(activity.getString(R.string.reader_page_load_failed),
                    ((android.widget.TextView) root.findViewById(R.id.reader_load_error_message)).getText().toString());
                assertEquals(View.GONE, loading.getVisibility());
                root.findViewById(R.id.reader_retry).performClick();
                assertEquals(View.VISIBLE, error.getVisibility());

                ReflectionHelpers.setField(fragment, "pageFile", new PageFile(new File(folder, "1.png"), 1));
                root.findViewById(R.id.reader_retry).performClick();
                ImageViewTarget<android.graphics.drawable.Drawable> target = ReflectionHelpers.getField(fragment, "target");
                assertNotNull(target.getRequest());
                target.onLoadStarted(null);
                assertEquals(View.GONE, error.getVisibility());
                assertEquals(View.VISIBLE, loading.getVisibility());
                target.onResourceReady(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)), null);
                assertEquals(View.GONE, error.getVisibility());
                assertEquals(View.GONE, loading.getVisibility());
                target.onLoadFailed(null);
                assertEquals(View.VISIBLE, error.getVisibility());
                target.onLoadCleared(null);
                assertEquals(View.GONE, error.getVisibility());
                assertEquals(View.GONE, loading.getVisibility());
            }
        }
    }

    private void layoutActivity(ZoomActivity activity) {
        View content = activity.findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, 1080, 1920);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private File galleryFolder() throws Exception {
        File folder = temporaryFolder.newFolder();
        byte[] image = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAADwAAAB4CAIAAAAhVwZfAAAA0ElEQVR4nNXOQREAIADDsFL/nocHPlyjIGcbNRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQf4OvLiuwQPt4CorZgAAAABJRU5ErkJggg==", Base64.DEFAULT);
        for (int page = 1; page <= 3; page++) {
            try (FileOutputStream output = new FileOutputStream(new File(folder, page + ".png"))) {
                output.write(image);
            }
        }
        return folder;
    }

    private Intent readerIntent(Application application, File folder) {
        Intent intent = new Intent(application, ZoomActivity.class);
        intent.putExtra(application.getPackageName() + ".GALLERY", new LocalGallery(folder, true));
        return intent;
    }
}
