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
public class ReaderReliabilityPart8Test extends ReaderReliabilitySupport {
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
}
