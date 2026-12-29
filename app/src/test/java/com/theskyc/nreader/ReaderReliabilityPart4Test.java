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
public class ReaderReliabilityPart4Test extends ReaderReliabilitySupport {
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
                assertEquals(View.GONE, activity.findViewById(R.id.reader_toolbar_container).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.master_layout).getVisibility());
                assertTrue(androidx.core.view.ViewCompat.performAccessibilityAction(photo,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
                assertTrue(androidx.core.view.ViewCompat.performAccessibilityAction(photo,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));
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
                ContinuousReaderView list = activity.findViewById(R.id.continuous_reader);
                RecyclerView.ViewHolder first = list.getPageAdapter().findPageHolder(0);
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
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
                AtomicReference<Boolean> elapsed = new AtomicReference<>(false);
                new android.os.Handler(Looper.getMainLooper()).postDelayed(
                    () -> elapsed.set(true), ViewConfiguration.getDoubleTapTimeout() + 50);
                org.robolectric.shadows.ShadowSystemClock.advanceBy(
                    ViewConfiguration.getDoubleTapTimeout() + 50, TimeUnit.MILLISECONDS);
                for (int task = 0; task < 100 && !elapsed.get(); task++) {
                    Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
                }
                assertTrue("Timed out waiting for the pending tap", elapsed.get());
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
                assertTrue(androidx.core.view.ViewCompat.performAccessibilityAction(first.itemView,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));
                list.setAdapter(null);
                androidx.core.view.ViewCompat.performAccessibilityAction(first.itemView,
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null);
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));
            }
        }
    }

    @Test
    public void pagerRestorationRebindsTheCurrentPagesTapHandler() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true).commit();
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
                assertFalse(ReflectionHelpers.getField(restored, "isHidden"));
                controller.recreate();
                assertFalse(ReflectionHelpers.getField(controller.get(), "isHidden"));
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
                assertTrue(sheet.getBehavior().isFitToContents());
                assertEquals(BottomSheetBehavior.STATE_EXPANDED, sheet.getBehavior().getState());
                sheet.findViewById(R.id.reader_scale_toggle).performClick();
                AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
                selectDialogChoice(choices, 2);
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
                pager.setCurrentItem(2, false);
                activity.findViewById(R.id.reader_settings).performClick();
                BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                dialog.findViewById(R.id.reader_vertical).performClick();
                assertEquals(ViewPager2.ORIENTATION_VERTICAL, pager.getOrientation());
                assertEquals(2, pager.getCurrentItem());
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
                MaterialSwitch volume = dialog.findViewById(R.id.reader_volume_turn);
                MaterialSwitch reverse = dialog.findViewById(R.id.reader_volume_reverse);
                TextView summary = dialog.findViewById(R.id.reader_volume_direction_summary);
                assertTrue(reverse.isEnabled());
                assertFalse(reverse.isChecked());
                assertEquals(activity.getString(R.string.next_page_volume_down), summary.getText().toString());
                reverse.performClick();
                assertEquals(activity.getString(R.string.next_page_volume_up), summary.getText().toString());
                volume.setChecked(false);
                assertFalse(reverse.isEnabled());
                assertTrue(reverse.isChecked());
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
                reverse = dialog.findViewById(R.id.reader_volume_reverse);
                summary = dialog.findViewById(R.id.reader_volume_direction_summary);
                assertFalse(reverse.isEnabled());
                assertTrue(reverse.isChecked());
                assertEquals(activity.getString(R.string.next_page_volume_up), summary.getText().toString());
                ((MaterialSwitch) dialog.findViewById(R.id.reader_volume_turn)).setChecked(true);
                assertTrue(reverse.isEnabled());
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
                selectDialogChoice(choices, 0);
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
}
