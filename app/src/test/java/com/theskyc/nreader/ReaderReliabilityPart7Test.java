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
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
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
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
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
public class ReaderReliabilityPart7Test extends ReaderReliabilitySupport {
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
                // Layout helpers run queued tasks, including future auto-scroll frames.
                ReflectionHelpers.callInstanceMethod(activity, "stopAutoScroll");
                layoutActivity(activity);
                recycler.getViewTreeObserver().dispatchOnGlobalLayout();
                layoutActivity(activity);
                recycler.getViewTreeObserver().dispatchOnGlobalLayout();
                layoutActivity(activity);
                target = layout.findViewByPosition(1);
                assertNotNull(target);
                int restoredTop = target.getTop();
                assertEquals(0.4f, (recycler.getPaddingTop() - restoredTop) / (float) target.getHeight(), 0.02f);
                ReflectionHelpers.setField(activity, "autoScrolling", true);
                ReflectionHelpers.setField(activity, "autoScrollLastFrame", android.os.SystemClock.uptimeMillis() - 100);
                tick.run();
                assertTrue(target.getTop() < restoredTop);
                ReflectionHelpers.callInstanceMethod(activity, "stopAutoScroll");
            }
        }
    }

    @Test
    public void manualNavigationAndPreviewStopAutoScroll() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true)
            .putBoolean("instant_page_turn", true).commit();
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
    public void readerIgnoresForegroundFeedbackWithoutChangingPageTapOrControls() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true)
            .putBoolean("instant_page_turn", true)
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true).commit();
        Global.initFromShared(application);
        Global.setButtonChangePage(application, true);
        FeedbackCenter.onProcessBackground();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                boolean controlsHidden = ReflectionHelpers.getField(activity, "isHidden");
                View content = activity.findViewById(android.R.id.content);
                int children = ((android.view.ViewGroup) content).getChildCount();

                FeedbackCenter.show(activity, new FeedbackMessage("Reader feedback probe",
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                    "reader-probe", 5000, false, null, null));

                assertNull(FeedbackTestSupport.findText(content, "Reader feedback probe"));
                assertEquals(children, ((android.view.ViewGroup) content).getChildCount());
                assertEquals(controlsHidden, (boolean) ReflectionHelpers.getField(activity, "isHidden"));
                tapContinuousPage(activity, 1, 0.95f);
                assertEquals(2, navigation.currentPage());
                assertEquals(controlsHidden, (boolean) ReflectionHelpers.getField(activity, "isHidden"));
            }
        } finally {
            FeedbackCenter.onProcessBackground();
        }
    }

    @Test
    public void continuousPageEdgeTapsFollowReaderSetting() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_continuous_vertical", true)
            .putBoolean("instant_page_turn", true)
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true).commit();
        Global.initFromShared(application);
        Global.setButtonChangePage(application, true);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                tapContinuousPage(activity, 1, 0.95f);
                assertEquals(2, navigation.currentPage());
                tapContinuousPage(activity, 2, 0.05f);
                assertEquals(1, navigation.currentPage());
                Global.setButtonChangePage(application, false);
                boolean wasHidden = ReflectionHelpers.getField(activity, "isHidden");
                tapContinuousPage(activity, 1, 0.95f);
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
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true)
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
                tapContinuousPage(activity, 1, 0.95f);
                assertEquals(1, navigation.currentPage());
                assertEquals(wasHidden, (boolean) ReflectionHelpers.getField(activity, "isHidden"));
            }
        }
    }

    private void tapContinuousPage(ZoomActivity activity, int position, float horizontalFraction) {
        layoutActivity(activity);
        RecyclerView reader = activity.findViewById(R.id.continuous_reader);
        RecyclerView.ViewHolder holder = reader.findViewHolderForAdapterPosition(position);
        assertNotNull(holder);
        View page = holder.itemView;
        float x = page.getWidth() * horizontalFraction;
        float y = page.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0);
        try {
            assertTrue(page.dispatchTouchEvent(down));
            assertTrue(page.dispatchTouchEvent(up));
        } finally {
            down.recycle();
            up.recycle();
        }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getDoubleTapTimeout() + 50L,
            TimeUnit.MILLISECONDS);
    }

    @Test
    public void externalReaderKeysTurnPagesAndToggleControls() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true)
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
    public void volumeKeysFollowPageOrderInRtlWithoutReversingOnOverlap() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true)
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
                KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN);
                KeyEvent up = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP);
                assertTrue(activity.onKeyDown(down.getKeyCode(), down));
                assertEquals(2, navigation.currentPage());
                assertTrue(activity.onKeyDown(up.getKeyCode(), up));
                assertEquals(1, navigation.currentPage());
                assertTrue(activity.onKeyUp(up.getKeyCode(), new KeyEvent(KeyEvent.ACTION_UP, up.getKeyCode())));
                assertTrue(activity.onKeyUp(down.getKeyCode(), new KeyEvent(KeyEvent.ACTION_UP, down.getKeyCode())));
                assertTrue(activity.onKeyDown(down.getKeyCode(), down));
                assertEquals(2, navigation.currentPage());
            }
        } finally {
            application.getSharedPreferences("Settings", 0).edit().clear().commit();
            Global.initFromShared(application);
        }
    }

    @Test
    public void migratedVolumeDirectionStaysFixedWhenReadingDirectionChanges() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        String rtlKey = application.getString(R.string.preference_key_use_rtl);
        android.content.SharedPreferences preferences = application.getSharedPreferences("Settings", 0);
        preferences.edit().clear().putBoolean(rtlKey, true).putBoolean("volumeSide", false)
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true)
            .putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                assertTrue(preferences.getBoolean("reader_reverse_volume_page_turn", false));
                preferences.edit().putBoolean(rtlKey, false).commit();
                Global.initFromShared(application);
                controller.recreate();
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                navigation.goToPage(1, false);
                assertTrue(activity.onKeyDown(KeyEvent.KEYCODE_VOLUME_UP,
                    new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)));
                assertEquals(2, navigation.currentPage());
            }
        } finally {
            preferences.edit().clear().commit();
            Global.initFromShared(application);
        }
    }

    @Test
    public void externalLogicalKeysKeepPageOrderInRtl() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true)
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
}
