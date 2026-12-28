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
import com.theskyc.nreader.components.reader.ContinuousReaderView;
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
public class ReaderReliabilityPart6Test extends ReaderReliabilitySupport {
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
                pager.setCurrentItem(2, false);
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
                assertEquals(3, pager.getCurrentItem());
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
                ((ViewPager2) activity.findViewById(R.id.container)).setCurrentItem(2, false);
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
                assertEquals(3, ((ViewPager2) activity.findViewById(R.id.container)).getCurrentItem());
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
                assertEquals(2, ((ViewPager2) activity.findViewById(R.id.container)).getCurrentItem());
                ReflectionHelpers.callInstanceMethod(activity, "setContinuousMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
                navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertEquals(1, navigation.currentPage());
                ReflectionHelpers.callInstanceMethod(activity, "changeScrollTypeDialog");
                AlertDialog direction = (AlertDialog) ShadowDialog.getLatestDialog();
                direction.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                View pager = activity.findViewById(R.id.container);
                for (int task = 0; task < 100 && pager.getVisibility() != View.VISIBLE; task++) {
                    Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
                }
                assertEquals(View.VISIBLE, activity.findViewById(R.id.container).getVisibility());
                assertEquals("Returning from the direction dialog preserves the page", 2,
                    ((ViewPager2) activity.findViewById(R.id.container)).getCurrentItem());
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
                ContinuousReaderView list = activity.findViewById(R.id.continuous_reader);
                RecyclerView.ViewHolder holder = list.getPageAdapter().findPageHolder(0);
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
                holder = list.getPageAdapter().findPageHolder(0);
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
                ContinuousReaderView list = activity.findViewById(R.id.continuous_reader);
                RecyclerView.ViewHolder holder = list.getPageAdapter().findPageHolder(1);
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
                runPendingMainTasks();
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
                holder = list.getPageAdapter().findPageHolder(1);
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
                runPendingMainTasks();
                Future<?> shareTask = ReflectionHelpers.getField(activity, "pageExportTask");
                assertTrue("Share did not start: " + ShadowToast.getTextOfLatestToast(), shareTask != task);
                task = shareTask;
                task.get(10, TimeUnit.SECONDS);
                runPendingMainTasks();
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
                runPendingMainTasks();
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
                assertEquals(View.GONE, toolbar.getVisibility());
                assertEquals(View.GONE, controls.getVisibility());
                assertFalse(pageSwitcher.isShown());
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
}
