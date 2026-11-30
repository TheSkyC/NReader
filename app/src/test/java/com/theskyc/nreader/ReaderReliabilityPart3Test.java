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
public class ReaderReliabilityPart3Test extends ReaderReliabilitySupport {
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
                for (int task = 0; task < 100 && navigation.currentPage() != 0; task++) {
                    Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
                }
                assertEquals(0, navigation.currentPage());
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
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                for (int task = 0; task < 100 && navigation.currentPage() != navigation.pageCount() - 1; task++) {
                    Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
                }
                assertEquals(navigation.pageCount() - 1, navigation.currentPage());
                activity.onOptionsItemSelected(menu.findItem(R.id.jump_first_page));
                for (int task = 0; task < 100 && navigation.currentPage() != 0; task++) {
                    Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
                }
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
}
