package com.theskyc.nreader;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import androidx.viewpager2.widget.ViewPager2;

import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.reader.ContinuousPageAdapter;
import com.theskyc.nreader.components.reader.ContinuousReaderNavigation;
import com.theskyc.nreader.components.reader.ContinuousReaderView;
import com.theskyc.nreader.components.reader.ReaderPageLoadState;
import com.theskyc.nreader.components.views.ZoomFragment;
import com.theskyc.nreader.github.chrisbanes.photoview.PhotoView;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class ReaderBoundaryDeviceTest {
    private static final int GALLERY_ID = 987654322;
    private static final String DIRECTION_KEY = "zoomScrollType";
    private static final String MODE_KEY = "reader_mode_" + GALLERY_ID;
    private static final String SPREAD_KEY = "reader_spread_mode_" + GALLERY_ID;
    private static final String TAP_KEY = "reader_tap_action_" + GALLERY_ID;

    private Instrumentation instrumentation;
    private Context context;
    private SharedPreferences preferences;
    private String rtlKey;
    private String instantPageTurnKey;
    private boolean previousRtl;
    private Boolean previousInstantPageTurn;
    private int previousDirection;
    private Boolean previousTapZonePreviewSeen;
    private File folder;
    private ZoomActivity activity;

    @Before
    public void setUp() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        new DatabaseHelper(context).getWritableDatabase();
        preferences = context.getSharedPreferences("Settings", 0);
        rtlKey = context.getString(R.string.preference_key_use_rtl);
        instantPageTurnKey = context.getString(R.string.preference_key_instant_page_turn);
        if (preferences.contains(instantPageTurnKey))
            previousInstantPageTurn = preferences.getBoolean(instantPageTurnKey, false);
        previousRtl = preferences.getBoolean(rtlKey, false);
        previousDirection = preferences.getInt(DIRECTION_KEY, ViewPager2.ORIENTATION_HORIZONTAL);
        if (preferences.contains(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY)) {
            previousTapZonePreviewSeen = preferences.getBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, false);
        }
        preferences.edit().putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true).commit();
        folder = Files.createTempDirectory(context.getCacheDir().toPath(), "reader-boundary-").toFile();
        Files.write(new File(folder, "." + GALLERY_ID).toPath(), new byte[0]);
        for (int page = 1; page <= 3; page++) writePage(page, 380);
    }

    private void writePage(int page, int height) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(240, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xff386783 + page * 0x181701);
        try (FileOutputStream output = new FileOutputStream(new File(folder, page + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            bitmap.recycle();
        }
    }

    @After
    public void tearDown() {
        closeReader();
        if (preferences != null) {
            SharedPreferences.Editor editor = preferences.edit().putBoolean(rtlKey, previousRtl)
                .putInt(DIRECTION_KEY, previousDirection).remove(MODE_KEY).remove(SPREAD_KEY).remove(TAP_KEY);
            if (previousTapZonePreviewSeen == null) editor.remove(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY);
            else editor.putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, previousTapZonePreviewSeen);
            if (previousInstantPageTurn == null) editor.remove(instantPageTurnKey);
            else editor.putBoolean(instantPageTurnKey, previousInstantPageTurn);
            editor.commit();
            Global.initFromShared(context);
        }
        if (folder != null) Global.recursiveDelete(folder);
    }

    @Test
    public void horizontalSwipesRevealBoundariesInBothDirections() {
        verifyPagedBoundaries(false, false);
        closeReader();
        verifyPagedBoundaries(false, true);
    }

    @Test
    public void verticalSwipesRevealBoundaries() {
        verifyPagedBoundaries(true, false);
    }

    @Test
    public void tapPreviewUsesReadingDirectionAndReturnsToTheSameSetting() throws Exception {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, false, true, 2);
        awaitPagedImage(2);
        assertFalse(previewIsShowing());
        openTapZonePreview();
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_positions,
            activity.getString(R.string.next_page), activity.getString(R.string.reader_tap_zone_show_controls),
            activity.getString(R.string.prev_page)));
        savePreviewScreenshot("portrait");

        ViewPager2 pager = activity.findViewById(R.id.container);
        onMain(() -> {
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            return true;
        });
        await(() -> onMain(() -> activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE));
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_show_controls));
        try {
            await(() -> onMain(() -> {
                Rect viewport = visibleBounds(pager);
                Rect page = pageBounds(2);
                return viewport.width() > 0 && page.width() >= viewport.width() * .85f
                    && Math.abs(page.centerX() - viewport.centerX()) < viewport.width() * .1f;
            }));
        } catch (AssertionError error) {
            throw new AssertionError("Rotated page " + onMain(() -> pageBounds(2))
                + " should fill viewport " + onMain(() -> visibleBounds(pager)), error);
        } finally {
            savePreviewScreenshot("landscape");
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        try {
            await(() -> settingsEntry() != null);
        } finally {
            savePreviewScreenshot("restored-settings");
        }
        assertFalse(previewIsShowing());
        assertPage(2);
        assertTrue(settingsEntry().performAction(AccessibilityNodeInfo.ACTION_CLICK));
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_show_controls));
        assertFalse(onMain(() -> activity.findViewById(R.id.reader_close_tap_zone_preview).isShown()));
        closePreviewWithAccessibility();
        await(() -> settingsEntry() != null);
        assertPage(2);
        onMain(() -> {
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            return true;
        });
        await(() -> onMain(() -> activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT));
    }

    @Test
    public void tapPreviewExplainsTheWorkBoundary() {
        launch(false, false, false, 1);
        awaitPagedImage(1);
        ViewPager2 pager = activity.findViewById(R.id.container);
        swipe(pager, false, true);
        await(() -> onMain(() -> pagerIdleAt(pager, 0)));
        openTapZonePreview();
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_boundary));
        View close = activity.findViewById(R.id.reader_close_tap_zone_preview);
        await(() -> onMain(() -> activity.hasWindowFocus() && close.isShown() && !visibleBounds(close).isEmpty()));
        Rect button = onMain(() -> visibleBounds(close));
        tap(button.centerX(), button.centerY(), 0);
        await(() -> settingsEntry() != null);
        assertPage(1);
    }

    @Test
    public void tapPreviewDescribesBothPagesInASpread() throws Exception {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, false, false, 2, 1);
        openTapZonePreview();
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_each_page,
            activity.getString(R.string.reader_tap_zone_positions, activity.getString(R.string.prev_page),
                activity.getString(R.string.reader_tap_zone_show_controls), activity.getString(R.string.next_page))));
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_end));
        savePreviewScreenshot("spread");
        assertPage(2);
    }

    @Test
    public void tapPreviewShowsHowToRevealControlsWithTappingDisabledInContinuousMode() throws Exception {
        preferences.edit().putInt(TAP_KEY, 2).commit();
        launch(true, true, false, 2);
        ContinuousReaderView reader = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(reader, 1));
        int offset = onMain(() -> {
            reader.scrollBy(0, reader.getHeight() / 12);
            return reader.computeVerticalScrollOffset();
        });
        openTapZonePreview();
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_positions,
            activity.getString(R.string.reader_tap_action_none), activity.getString(R.string.reader_tap_zone_show_controls),
            activity.getString(R.string.reader_tap_action_none)));
        savePreviewScreenshot("continuous");
        closePreviewWithAccessibility();
        try {
            await(() -> !previewIsShowing());
            await(() -> settingsEntry() != null);
        } finally {
            savePreviewScreenshot("continuous-settings");
        }
        assertEquals(offset, (int) onMain(reader::computeVerticalScrollOffset));
        assertPage(2);
    }

    @Test
    public void tapPreviewAndSettingsSurviveActivityRecreation() {
        launch(false, false, false, 2);
        openTapZonePreview();
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_show_controls));
        ZoomActivity old = activity;
        instrumentation.runOnMainSync(old::recreate);
        await(() -> {
            activity = onMain(() -> ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .stream().filter(candidate -> candidate instanceof ZoomActivity && candidate != old)
                .map(candidate -> (ZoomActivity) candidate).findFirst().orElse(null));
            return activity != null;
        });
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_show_controls));
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        await(() -> settingsEntry() != null);
        assertPage(2);
    }

    @Test
    public void firstReaderPreviewClosesOnAComicTapWithoutChangingPageAndOnlyShowsOnce() {
        preferences.edit().remove(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY).putInt(TAP_KEY, 1).commit();
        launch(false, false, false, 2);
        awaitPreviewDescription(edgeActions(false));
        awaitPagedImage(2);
        Rect page = onMain(() -> pageBounds(2));
        float labelY = onMain(() -> {
            View preview = activity.findViewById(R.id.reader_tap_zone_preview);
            TextView hint = activity.findViewById(R.id.reader_close_tap_zone_preview);
            assertTrue(hint.isShown());
            assertEquals(activity.getString(R.string.reader_tap_zone_continue_hint), hint.getText().toString());
            Rect bounds = visibleBounds(preview);
            View footer = preview.findViewById(R.id.reader_tap_zone_preview_footer);
            return bounds.top + (preview.getPaddingTop() + footer.getTop()) / 2f;
        });
        tap(page.centerX(), labelY, 0);
        SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 50L);
        assertTrue(previewIsShowing());
        float edge = page.left + .9f * page.width();
        float blank = page.top + .32f * page.height();
        tap(edge, blank, 700);
        assertTrue(previewIsShowing());
        assertPage(2);

        tap(page.centerX(), blank, 0);
        await(() -> !previewIsShowing());
        assertTrue(onMain(activity::hasWindowFocus));
        assertFalse(onMain(() -> activity.findViewById(R.id.reader_settings).isShown()));
        assertPage(2);

        tap(page.centerX(), blank, 0);
        await(() -> onMain(() -> activity.findViewById(R.id.reader_settings).isShown()));
        assertPage(2);

        closeReader();
        launch(false, false, false, 1);
        awaitPagedImage(1);
        await(() -> onMain(activity::hasWindowFocus));
        assertFalse(previewIsShowing());
    }

    @Test
    public void manualPreviewEdgeTapTurnsOnePageInReadingDirection() {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, false, true, 2);
        awaitPagedImage(2);
        openTapZonePreview();
        awaitPreviewDescription(edgeActions(true));
        await(() -> onMain(activity::hasWindowFocus));
        Rect page = onMain(() -> pageBounds(2));
        tap(page.left + .1f * page.width(), page.top + .32f * page.height(), 0);
        awaitPagedImage(3);
        await(() -> !previewIsShowing() && onMain(activity::hasWindowFocus));
        assertPage(3);
        assertFalse(onMain(() -> activity.findViewById(R.id.reader_settings).isShown()));
    }

    @Test
    public void automaticPreviewPassesTheWholeSwipeToThePager() {
        preferences.edit().remove(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY).putInt(TAP_KEY, 1).commit();
        launch(false, false, false, 2);
        awaitPagedImage(2);
        awaitPreviewDescription(edgeActions(false));
        swipe(activity.findViewById(R.id.container), false, false, .32f);
        awaitPagedImage(3);
        await(() -> !previewIsShowing() && onMain(activity::hasWindowFocus));
        assertPage(3);
    }

    @Test
    public void continuousTapPreviewCoversTheGapBetweenPages() throws Exception {
        writePage(1, 100);
        writePage(2, 900);
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(true, true, false, 1);
        ContinuousReaderView reader = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(reader, 0) && pageReady(reader, 1) && continuousPageAtTop(reader, 0));
        openTapZonePreview();
        awaitPreviewDescription(edgeActions(false));
        await(() -> onMain(activity::hasWindowFocus));

        Rect gap = onMain(() -> {
            View first = reader.getLayoutManager().findViewByPosition(0);
            View second = reader.getLayoutManager().findViewByPosition(1);
            Rect viewport = visibleBounds(reader);
            return new Rect(viewport.left, visibleBounds(first).bottom, viewport.right, visibleBounds(second).top);
        });
        assertFalse(gap.isEmpty());
        int nextX = gap.left + Math.round(gap.width() * .9f);
        assertTrue("The next-page tint must extend through the gap", onMain(() -> {
            View preview = activity.findViewById(R.id.reader_tap_zone_preview);
            int[] location = new int[2];
            preview.getLocationOnScreen(location);
            Bitmap chart = Bitmap.createBitmap(preview.getWidth(), preview.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                preview.draw(new Canvas(chart));
                int y = gap.centerY() - location[1];
                int edge = chart.getPixel(nextX - location[0], y);
                int center = chart.getPixel(gap.centerX() - location[0], y);
                return Color.alpha(edge) > Color.alpha(center);
            } finally {
                chart.recycle();
            }
        }));

        tap(nextX, gap.centerY(), 0);
        awaitContinuousPageAtTop(reader, 1);
        await(() -> !previewIsShowing());
        assertPage(2);
    }

    @Test
    public void manualPreviewPassesTheSwipeToContinuousReading() throws Exception {
        writePage(2, 1200);
        preferences.edit().putInt(TAP_KEY, 2).commit();
        launch(true, true, false, 2);
        ContinuousReaderView reader = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(reader, 1));
        openTapZonePreview();
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_positions,
            activity.getString(R.string.reader_tap_action_none), activity.getString(R.string.reader_tap_zone_show_controls),
            activity.getString(R.string.reader_tap_action_none)));
        await(() -> onMain(activity::hasWindowFocus));
        int[] scrolledPixels = {0};
        instrumentation.runOnMainSync(() -> reader.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                scrolledPixels[0] += dy;
            }
        }));
        swipe(reader, true, false, .86f);
        await(() -> !previewIsShowing() && onMain(activity::hasWindowFocus));
        assertTrue(onMain(() -> scrolledPixels[0] > 0));
        assertFalse(onMain(() -> activity.findViewById(R.id.reader_settings).isShown()));
    }

    @Test
    public void pagedAndContinuousSwitchesPreviewOnlyAfterClosingSettings() {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, false, false, 2);
        openReaderSettings();
        selectDirection(activity.getString(R.string.reader_continuous_vertical));
        dismissSettingsWithBack();
        awaitPreviewDescription(edgeActions(false));
        closeAutomaticPreview(2);

        openReaderSettings();
        selectDirection(pagedDirection(ViewPager2.ORIENTATION_HORIZONTAL));
        dismissSettingsWithBack();
        awaitPreviewDescription(edgeActions(false));
        closeAutomaticPreview(2);
    }

    @Test
    public void modeChangePreviewUsesTheFinalReadingDirection() {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(true, false, true, 2);
        openReaderSettings();
        selectDirection(pagedDirection(ViewPager2.ORIENTATION_VERTICAL));
        dismissSettingsWithBack();
        awaitPreviewDescription(edgeActions(true));
        closeAutomaticPreview(2);
    }

    @Test
    public void leavingContinuousReadingPreviewsTheNewSpreadPartitions() {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(true, false, false, 2);
        openReaderSettings();
        selectReaderSettingOption(R.id.reader_spread_mode_toggle, activity.getString(R.string.reader_spread_double));
        awaitDirectionInSettings(pagedDirection(ViewPager2.ORIENTATION_HORIZONTAL));
        dismissSettingsWithBack();
        awaitPreviewDescription(activity.getString(R.string.reader_tap_zone_each_page, edgeActions(false)));
        assertPage(2);
    }

    @Test
    public void swipeAxisChangeAndSwitchingBackDoNotPreviewAfterClosingSettings() throws TimeoutException {
        launch(false, false, false, 2);
        openReaderSettings();
        selectDirection(pagedDirection(ViewPager2.ORIENTATION_VERTICAL));
        await(() -> onMain(activity::isVerticalPageTurn));
        dismissSettingsWithBack();
        awaitReaderWithoutPreview();

        openReaderSettings();
        selectDirection(activity.getString(R.string.reader_continuous_vertical));
        selectDirection(pagedDirection(ViewPager2.ORIENTATION_VERTICAL));
        dismissSettingsWithBack();
        awaitReaderWithoutPreview();
        assertPage(2);
    }

    @Test
    public void manuallyPreviewingTheNewModeDoesNotPreviewAgainOnExit() throws TimeoutException {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, false, false, 2);
        openReaderSettings();
        selectDirection(activity.getString(R.string.reader_continuous_vertical));
        clickVisibleReaderSettingsRow(R.id.reader_show_tap_zones);
        awaitPreviewDescription(edgeActions(false));
        closePreviewWithAccessibility();
        await(() -> settingsEntry() != null);
        dismissSettingsWithBack();
        awaitReaderWithoutPreview();
        assertPage(2);
    }

    @Test
    public void modeChangePreviewWaitsForReaderStatusSettingsToClose() {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, false, false, 2);
        openReaderSettings();
        selectDirection(activity.getString(R.string.reader_continuous_vertical));
        clickVisibleReaderSettingsRow(R.id.reader_status_toggle);
        await(() -> activeNode(R.id.reader_status_enabled, true) != null);
        assertFalse(previewIsShowing());
        dismissSettingsWithBack();
        awaitPreviewDescription(edgeActions(false));
        closeAutomaticPreview(2);
    }

    private void closeAutomaticPreview(int page) {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        await(() -> !previewIsShowing() && onMain(activity::hasWindowFocus));
        assertFalse(onMain(() -> activity.findViewById(R.id.reader_settings).isShown()));
        assertPage(page);
    }

    private void dismissSettingsWithBack() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    }

    private void awaitReaderWithoutPreview() throws TimeoutException {
        await(() -> onMain(activity::hasWindowFocus));
        instrumentation.getUiAutomation().waitForIdle(300, 3000);
        assertFalse(previewIsShowing());
    }

    private String edgeActions(boolean rtl) {
        return activity.getString(R.string.reader_tap_zone_positions,
            activity.getString(rtl ? R.string.next_page : R.string.prev_page),
            activity.getString(R.string.reader_tap_zone_show_controls),
            activity.getString(rtl ? R.string.prev_page : R.string.next_page));
    }

    private boolean previewIsShowing() {
        return onMain(() -> activity.findViewById(R.id.reader_tap_zone_preview) != null);
    }

    private void closePreviewWithAccessibility() {
        await(() -> {
            AccessibilityNodeInfo preview = activeNode(R.id.reader_tap_zone_preview, true);
            if (preview == null) return false;
            String label = activity.getString(R.string.reader_close_tap_zone_preview);
            boolean hasCloseAction = preview.getActionList().stream().anyMatch(action ->
                action.getId() == AccessibilityNodeInfo.ACTION_CLICK && label.equals(action.getLabel()));
            return hasCloseAction && preview.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        });
    }

    private String pagedDirection(int orientation) {
        return activity.getResources().getStringArray(R.array.scroll_type)[orientation];
    }

    private void selectDirection(String label) {
        selectReaderSettingOption(R.id.reader_direction_toggle, label);
        awaitDirectionInSettings(label);
    }

    private void awaitDirectionInSettings(String label) {
        String description = activity.getString(R.string.reader_setting_value,
            activity.getString(R.string.change_scroll_type), label);
        await(() -> {
            AccessibilityNodeInfo row = activeNode(R.id.reader_direction_toggle, true);
            return row != null && description.equals(row.getContentDescription());
        });
        assertFalse(previewIsShowing());
    }

    private void selectReaderSettingOption(int rowId, String label) {
        await(() -> {
            AccessibilityNodeInfo row = activeNode(rowId, true);
            return row != null && row.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        });
        await(() -> {
            AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
            if (root == null) return false;
            for (AccessibilityNodeInfo option : root.findAccessibilityNodeInfosByText(label)) {
                if (label.contentEquals(option.getText() == null ? "" : option.getText())
                    && option.isVisibleToUser() && option.isClickable()) {
                    return option.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }
            }
            return false;
        });
    }

    private void openReaderSettings() {
        var automation = instrumentation.getUiAutomation();
        AccessibilityServiceInfo info = automation.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(info);
        onMain(() -> {
            View settings = activity.findViewById(R.id.reader_settings);
            if (!settings.isShown()) activity.toggleReaderControls();
            return settings.performClick();
        });
    }

    private void openTapZonePreview() {
        openReaderSettings();
        clickVisibleReaderSettingsRow(R.id.reader_show_tap_zones);
    }

    private void clickVisibleReaderSettingsRow(int rowId) {
        await(() -> {
            AccessibilityNodeInfo entry = activeNode(rowId, true);
            if (entry != null) return entry.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            AccessibilityNodeInfo scroll = activeNode(R.id.reader_settings_scroll, false);
            if (scroll != null) scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            return false;
        });
    }

    private AccessibilityNodeInfo settingsEntry() {
        return activeNode(R.id.reader_show_tap_zones, true);
    }

    private AccessibilityNodeInfo activeNode(int id, boolean visible) {
        AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
        if (root == null) return null;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(context.getResources().getResourceName(id))) {
            if (!visible || node.isVisibleToUser()) return node;
        }
        return null;
    }

    private void awaitPreviewDescription(String text) {
        await(() -> onMain(() -> {
            View preview = activity.findViewById(R.id.reader_tap_zone_preview);
            CharSequence description = preview == null ? null : preview.getContentDescription();
            return description != null && description.toString().contains(text);
        }));
    }

    private void savePreviewScreenshot(String orientation) throws Exception {
        if (!"true".equals(InstrumentationRegistry.getArguments().getString("captureTapZonePreview"))) return;
        instrumentation.waitForIdleSync();
        SystemClock.sleep(600);
        Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
        if (screenshot == null) return;
        try (FileOutputStream output = new FileOutputStream(new File(context.getCacheDir(),
            "tap-zone-preview-" + orientation + ".png"))) {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, output);
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    public void zoomedEdgeTapPansBeforeTurningInBothReadingDirections() {
        verifyZoomedEdgeTap(false, false);
        closeReader();
        verifyZoomedEdgeTap(false, true);
    }

    @Test
    public void zoomedEdgeTapPansVerticallyBeforeTurning() {
        verifyZoomedEdgeTap(true, true);
    }

    private void verifyZoomedEdgeTap(boolean vertical, boolean rtl) {
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, vertical, rtl, 2);
        ViewPager2 pager = activity.findViewById(R.id.container);
        awaitPagedImage(2);
        await(() -> onMain(() -> activity.hasWindowFocus() && pagerIdleAt(pager, 2)));
        PhotoView photo = onMain(() -> activity.getSupportFragmentManager().findFragmentByTag("f1")
            .requireView().findViewById(R.id.image));
        boolean towardStart = !vertical && rtl;
        instrumentation.runOnMainSync(() -> {
            photo.setScale(1f, false);
            RectF fitted = photo.getDisplayRect();
            float viewport = vertical ? photo.getHeight() : photo.getWidth();
            float fittedSize = vertical ? fitted.height() : fitted.width();
            photo.setScale(1.25f * viewport / fittedSize, towardStart ? photo.getWidth() : 0f, 0f, false);
            assertTrue(distanceToImageEdge(photo, vertical, towardStart) > 1f);
        });
        tapPhotoEdge(photo, rtl);
        await(() -> onMain(() -> distanceToImageEdge(photo, vertical, towardStart) <= 0.5f));
        assertPage(2);
        tapPhotoEdge(photo, rtl);
        await(() -> onMain(() -> pagerIdleAt(pager, 3)));
        assertPage(3);
    }

    private void tapPhotoEdge(PhotoView photo, boolean left) {
        instrumentation.runOnMainSync(() -> {
            float x = photo.getWidth() * (left ? .15f : .85f);
            float y = photo.getHeight() / 2f;
            long time = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0);
            MotionEvent up = MotionEvent.obtain(time, time, MotionEvent.ACTION_UP, x, y, 0);
            try {
                photo.dispatchTouchEvent(down);
                photo.dispatchTouchEvent(up);
            } finally {
                down.recycle();
                up.recycle();
            }
        });
    }

    private float distanceToImageEdge(PhotoView photo, boolean vertical, boolean towardStart) {
        RectF bounds = photo.getDisplayRect();
        if (vertical) return bounds.bottom - photo.getHeight();
        return towardStart ? -bounds.left : bounds.right - photo.getWidth();
    }

    @Test
    public void pagedTapZonesWorkAfterLoadFailureAndWhileRetrying() throws Exception {
        Files.write(new File(folder, "2.png").toPath(), new byte[]{0});
        preferences.edit().putInt(TAP_KEY, 1).commit();
        launch(false, false, false, 2);
        ViewPager2 pager = activity.findViewById(R.id.container);
        await(() -> onMain(() -> activity.hasWindowFocus() && pagerIdleAt(pager, 2)
            && pagedViewShown(2, R.id.reader_retry)));

        Rect failedPage = onMain(() -> pageBounds(2));
        tap(failedPage.left + .9f * failedPage.width(), failedPage.centerY(), 0);
        await(() -> onMain(() -> pagerIdleAt(pager, 3)));
        awaitPagedImage(3);
        assertPage(3);

        Rect loadedPage = onMain(() -> pageBounds(3));
        tap(loadedPage.left + .1f * loadedPage.width(), loadedPage.centerY(), 0);
        await(() -> onMain(() -> pagerIdleAt(pager, 2)));
        assertPage(2);

        Field retryExecutor = ZoomFragment.class.getDeclaredField("retryExecutor");
        retryExecutor.setAccessible(true);
        AtomicReference<Runnable> retryTask = new AtomicReference<>();
        Rect retry = onMain(() -> {
            Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("f1");
            try {
                retryExecutor.set(fragment, (Executor) retryTask::set);
            } catch (IllegalAccessException exception) {
                throw new AssertionError(exception);
            }
            return visibleBounds(fragment.requireView().findViewById(R.id.reader_retry));
        });
        assertFalse(retry.isEmpty());
        tap(retry.centerX(), retry.centerY(), 0);
        await(() -> retryTask.get() != null && onMain(() -> pagedViewShown(2, R.id.reader_loading)));
        assertPage(2);

        Rect loadingPage = onMain(() -> pageBounds(2));
        tap(loadingPage.left + .1f * loadingPage.width(), loadingPage.centerY(), 0);
        await(() -> onMain(() -> pagerIdleAt(pager, 1)));
        awaitPagedImage(1);
        assertPage(1);
    }

    @Test
    public void continuousTapZonesAnimateBothDirectionsAndHonorInstantPageTurning() throws Exception {
        writePage(1, 900);
        writePage(2, 900);
        writePage(3, 100);
        preferences.edit().putInt(TAP_KEY, 1).putBoolean(instantPageTurnKey, false).commit();
        launch(true, true, false, 1);
        ContinuousReaderView reader = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(reader, 0) && continuousPageAtTop(reader, 0));
        await(() -> onMain(activity::hasWindowFocus));

        int[] movingFrames = {0};
        instrumentation.runOnMainSync(() -> reader.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (dy != 0 && recyclerView.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING) movingFrames[0]++;
            }
        }));
        Rect bounds = onMain(() -> visibleBounds(reader));
        float previous = bounds.left + .1f * bounds.width();
        float next = bounds.left + .9f * bounds.width();

        tap(next, bounds.centerY(), 0);
        awaitContinuousPageAtTop(reader, 1);
        assertPage(2);
        int forwardFrames = onMain(() -> movingFrames[0]);
        assertTrue(forwardFrames > 1);

        tap(previous, bounds.centerY(), 0);
        awaitContinuousPageAtTop(reader, 0);
        assertPage(1);
        int animatedFrames = onMain(() -> movingFrames[0]);
        assertTrue(animatedFrames - forwardFrames > 1);

        preferences.edit().putBoolean(instantPageTurnKey, true).commit();
        assertTrue(onMain(() -> activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN))));
        assertPage(2);
        awaitContinuousPageAtTop(reader, 1);
        assertEquals(animatedFrames, (int) onMain(() -> movingFrames[0]));

        preferences.edit().putBoolean(instantPageTurnKey, false).commit();
        assertTrue(onMain(() -> activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN))));
        await(() -> pageReady(reader, 2) && onMain(() ->
            reader.getScrollState() == RecyclerView.SCROLL_STATE_IDLE && !reader.canScrollVertically(1)));
        assertPage(3);
        assertTrue(onMain(() -> movingFrames[0] - animatedFrames > 1));
    }

    private void awaitContinuousPageAtTop(ContinuousReaderView reader, int page) {
        try {
            await(() -> continuousPageAtTop(reader, page));
        } catch (AssertionError error) {
            throw new AssertionError(onMain(() -> {
                RecyclerView.LayoutManager layout = reader.getLayoutManager();
                View target = layout.findViewByPosition(page);
                return "Page " + (page + 1) + " did not reach the top. Selected page: "
                    + ((TextView) activity.findViewById(R.id.pages)).getText() + ", target top: "
                    + (target == null ? "offscreen" : layout.getDecoratedTop(target)) + ", viewport top: "
                    + reader.getPaddingTop() + ", scroll state: " + reader.getScrollState();
            }), error);
        }
    }

    @Test
    public void continuousPageTurnsUseThePendingTargetAndStopOnTouch() throws Exception {
        for (int page = 1; page <= 3; page++) writePage(page, 900);
        preferences.edit().putBoolean(instantPageTurnKey, false).commit();
        launch(true, true, false, 1);
        ContinuousReaderView reader = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(reader, 0) && continuousPageAtTop(reader, 0));
        await(() -> onMain(activity::hasWindowFocus));
        instrumentation.runOnMainSync(() -> {
            activity.changeClosePage(true);
            activity.changeClosePage(true);
        });
        awaitContinuousPageAtTop(reader, 2);
        assertPage(3);

        boolean[] interrupted = {false};
        instrumentation.runOnMainSync(() -> reader.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (dy >= 0 || recyclerView.getScrollState() != RecyclerView.SCROLL_STATE_SETTLING) return;
                reader.removeOnScrollListener(this);
                // Dispatch outside the scroll callback, as a new touch would arrive.
                reader.post(() -> {
                    long time = SystemClock.uptimeMillis();
                    for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL}) {
                        MotionEvent event = MotionEvent.obtain(time, time, action,
                            reader.getWidth() / 2f, reader.getHeight() / 2f, 0);
                        reader.dispatchTouchEvent(event);
                        event.recycle();
                    }
                    interrupted[0] = true;
                });
            }
        }));
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_PAGE_UP);
        await(() -> onMain(() -> interrupted[0] && reader.getScrollState() == RecyclerView.SCROLL_STATE_IDLE));
        assertFalse(continuousPageAtTop(reader, 1));
        assertFalse(continuousPageAtTop(reader, 2));
    }

    private boolean continuousPageAtTop(ContinuousReaderView reader, int page) {
        return onMain(() -> {
            View item = reader.getLayoutManager().findViewByPosition(page);
            return reader.getScrollState() == RecyclerView.SCROLL_STATE_IDLE && item != null
                && reader.getLayoutManager().getDecoratedTop(item) == reader.getPaddingTop();
        });
    }

    @Test
    public void continuousBoundariesFollowTheDragAndSpringBack() throws Exception {
        writePage(3, 1200);
        launch(true, true, false, 1);
        ContinuousReaderView first = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(first, 0));
        Field offsetField = ContinuousReaderView.class.getDeclaredField("boundaryOffset");
        offsetField.setAccessible(true);
        assertEquals(0, boundaryOffset(first, offsetField));
        Rect firstBounds = onMain(() -> visibleBounds(first));
        float firstX = firstBounds.centerX();
        float firstY = firstBounds.centerY();
        float distance = firstBounds.height() * .4f;
        long down = SystemClock.uptimeMillis();
        sendTouch(down, MotionEvent.ACTION_DOWN, firstX, firstY);
        sendTouch(down, MotionEvent.ACTION_MOVE, firstX, firstY + distance / 2);
        sendTouch(down, MotionEvent.ACTION_MOVE, firstX, firstY + distance);
        int startHeight = -boundaryOffset(first, offsetField);
        assertTrue(startHeight > 0);
        sendTouch(down, MotionEvent.ACTION_MOVE, firstX, firstY + distance - startHeight / 2f);
        int halfHeight = -boundaryOffset(first, offsetField);
        assertTrue(halfHeight > 0 && halfHeight < startHeight);
        sendTouch(down, MotionEvent.ACTION_MOVE, firstX, firstY);
        assertEquals(0, boundaryOffset(first, offsetField));
        sendTouch(down, MotionEvent.ACTION_UP, firstX, firstY);
        assertPage(1);
        closeReader();

        launch(true, true, false, 3);
        ContinuousReaderView last = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(last, 2));
        assertEquals(0, boundaryOffset(last, offsetField));
        Field field = ZoomActivity.class.getDeclaredField("readerNavigation");
        field.setAccessible(true);
        ContinuousReaderNavigation navigation = (ContinuousReaderNavigation) field.get(activity);
        assertTrue(onMain(() -> {
            int remaining = navigation.forwardContentScrollRemaining();
            assertTrue(remaining > last.getHeight());
            last.scrollBy(0, remaining - 120);
            assertEquals(0, getBoundaryOffset(last, offsetField));
            return last.fling(0, 2000);
        }));
        await(() -> onMain(() -> last.getScrollState() == RecyclerView.SCROLL_STATE_IDLE
            && navigation.forwardContentScrollRemaining() == 0));
        assertEquals(0, boundaryOffset(last, offsetField));
        ReadingPosition atEnd = onMain(navigation::currentPosition);

        Rect lastBounds = onMain(() -> visibleBounds(last));
        float lastX = lastBounds.centerX();
        float lastY = lastBounds.centerY();
        down = SystemClock.uptimeMillis();
        sendTouch(down, MotionEvent.ACTION_DOWN, lastX, lastY);
        sendTouch(down, MotionEvent.ACTION_MOVE, lastX, lastY - distance / 2);
        sendTouch(down, MotionEvent.ACTION_MOVE, lastX, lastY - distance);
        assertEquals(startHeight, boundaryOffset(last, offsetField));
        sendTouch(down, MotionEvent.ACTION_UP, lastX, lastY - distance);
        await(() -> boundaryOffset(last, offsetField) == 0);
        assertPage(3);
        assertEquals(3, navigation.pageCount());
        assertEquals(atEnd.offset, onMain(navigation::currentPosition).offset, 0.001f);
    }

    private int boundaryOffset(ContinuousReaderView reader, Field field) {
        return onMain(() -> getBoundaryOffset(reader, field));
    }

    private int getBoundaryOffset(ContinuousReaderView reader, Field field) {
        try {
            return field.getInt(reader);
        } catch (IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
    }

    private void verifyPagedBoundaries(boolean vertical, boolean rtl) {
        launch(false, vertical, rtl, 1);
        ViewPager2 pager = activity.findViewById(R.id.container);
        boolean previousPositive = !rtl;
        awaitPagedImage(1);
        swipe(pager, vertical, previousPositive);
        await(() -> onMain(() -> pagerIdleAt(pager, 0) && boundaryVisible(pager, R.string.reader_boundary_start)));
        assertPage(1);
        swipe(pager, vertical, !previousPositive);
        await(() -> onMain(() -> pagerIdleAt(pager, 1)));
        assertPage(1);
        closeReader();

        launch(false, vertical, rtl, 3);
        ViewPager2 last = activity.findViewById(R.id.container);
        assertPage(3);
        awaitPagedImage(3);
        swipe(last, vertical, !previousPositive);
        await(() -> onMain(() -> pagerIdleAt(last, 4) && boundaryVisible(last, R.string.reader_boundary_end)));
        assertPage(3);
        swipe(last, vertical, previousPositive);
        await(() -> onMain(() -> pagerIdleAt(last, 3)));
        assertPage(3);
    }

    private boolean pagerIdleAt(ViewPager2 pager, int position) {
        return pager.getCurrentItem() == position && pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE;
    }

    private void awaitPagedImage(int page) {
        await(() -> onMain(() -> {
            Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("f" + (page - 1));
            return fragment instanceof ZoomFragment
                && ((ZoomFragment) fragment).getPageLoadState() == ReaderPageLoadState.READY;
        }));
    }

    private void launch(boolean continuous, boolean vertical, boolean rtl, int page) {
        launch(continuous, vertical, rtl, page, 0);
    }

    private void launch(boolean continuous, boolean vertical, boolean rtl, int page, int spread) {
        preferences.edit().putBoolean(MODE_KEY, continuous).putInt(SPREAD_KEY, spread)
            .putBoolean(rtlKey, rtl).putInt(DIRECTION_KEY, vertical ? 1 : 0).commit();
        Global.initFromShared(context);
        Intent intent = new Intent(context, ZoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(context.getPackageName() + ".GALLERY", new LocalGallery(folder))
            .putExtra(context.getPackageName() + ".PAGE", page);
        activity = (ZoomActivity) instrumentation.startActivitySync(intent);
        instrumentation.waitForIdleSync();
    }

    private void closeReader() {
        if (activity == null) return;
        instrumentation.runOnMainSync(activity::finish);
        instrumentation.waitForIdleSync();
        activity = null;
    }

    private void assertPage(int page) {
        assertEquals(activity.getString(R.string.page_format, page, 3),
            onMain(() -> ((TextView) activity.findViewById(R.id.pages)).getText().toString()));
    }

    private boolean pageReady(ContinuousReaderView reader, int page) {
        return onMain(() -> {
            ContinuousPageAdapter adapter = reader.getPageAdapter();
            if (adapter == null) return false;
            RecyclerView.ViewHolder holder = adapter.findPageHolder(page);
            return holder != null && adapter.pageLoadState(holder) == ReaderPageLoadState.READY;
        });
    }

    private boolean boundaryVisible(View view, @StringRes int label) {
        if (view.getId() == R.id.reader_boundary_label && view instanceof TextView) {
            return activity.getString(label).contentEquals(((TextView) view).getText())
                && view.getGlobalVisibleRect(new Rect());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                if (boundaryVisible(group.getChildAt(index), label)) return true;
            }
        }
        return false;
    }

    private Rect visibleBounds(View view) {
        Rect bounds = new Rect();
        if (view != null) view.getGlobalVisibleRect(bounds);
        return bounds;
    }

    private Rect pageBounds(int page) {
        Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("f" + (page - 1));
        return visibleBounds(fragment instanceof ZoomFragment ? ((ZoomFragment) fragment).getTapTarget() : null);
    }

    private boolean pagedViewShown(int page, int viewId) {
        Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("f" + (page - 1));
        View pageView = fragment == null ? null : fragment.getView();
        return pageView != null && pageView.findViewById(viewId).isShown();
    }

    private void tap(float x, float y, long holdMillis) {
        long down = SystemClock.uptimeMillis();
        sendTouch(down, MotionEvent.ACTION_DOWN, x, y);
        if (holdMillis > 0) SystemClock.sleep(holdMillis);
        sendTouch(down, MotionEvent.ACTION_UP, x, y);
    }

    private void sendTouch(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        instrumentation.sendPointerSync(event);
        event.recycle();
    }

    private void swipe(View viewport, boolean vertical, boolean positive) {
        swipe(viewport, vertical, positive, .5f);
    }

    private void swipe(View viewport, boolean vertical, boolean positive, float crossAxisPosition) {
        Rect bounds = onMain(() -> {
            Rect rect = new Rect();
            assertTrue(viewport.getGlobalVisibleRect(rect));
            return rect;
        });
        float distance = (vertical ? bounds.height() : bounds.width()) * 0.8f;
        float start = (vertical ? bounds.centerY() : bounds.centerX()) + (positive ? -distance : distance) / 2f;
        float crossAxis = vertical ? bounds.left + bounds.width() * crossAxisPosition
            : bounds.top + bounds.height() * crossAxisPosition;
        long down = SystemClock.uptimeMillis();
        for (int step = 0; step <= 20; step++) {
            float value = start + step * (positive ? distance : -distance) / 20f;
            int action = step == 0 ? MotionEvent.ACTION_DOWN : step == 20 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            sendTouch(down, action, vertical ? crossAxis : value, vertical ? value : crossAxis);
            SystemClock.sleep(16);
        }
    }

    private <T> T onMain(Supplier<T> action) {
        AtomicReference<T> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> result.set(action.get()));
        return result.get();
    }

    private void await(Supplier<Boolean> condition) {
        long deadline = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition.get()) return;
            SystemClock.sleep(40);
        }
        assertTrue("Reader did not reach the expected state", condition.get());
    }
}
