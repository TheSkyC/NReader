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
public class ReaderReliabilityPart5Test extends ReaderReliabilitySupport {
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
                assertEquals(R.drawable.ic_nav_bookmark,
                    ((Integer) ReflectionHelpers.getField(bookmark, "mIconResId")).intValue());
                int galleryId = ((GenericGallery) ReflectionHelpers.getField(activity, "gallery")).getId();
                activity.onOptionsItemSelected(bookmark);
                if (galleryId > 0) {
                    assertEquals(1, Queries.ResumeTable.pageFromId(galleryId));
                    activity.onCreateOptionsMenu(menu);
                    assertEquals(R.drawable.ic_toolbar_bookmark_fill,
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
}
