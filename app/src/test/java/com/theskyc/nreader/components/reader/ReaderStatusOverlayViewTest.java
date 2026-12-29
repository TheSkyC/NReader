// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 32, application = Application.class)
public class ReaderStatusOverlayViewTest {
    @Test
    public void unchangedWidthDoesNotRequestAnotherLayout() {
        Activity activity = themedActivity();
        CountingFrameLayout parent = new CountingFrameLayout(activity);
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        parent.addView(view, new FrameLayout.LayoutParams(1080, 1920));
        activity.setContentView(parent);
        layout(parent, 1080, 1920);
        parent.layoutRequests = 0;

        view.layout(0, 1, 1080, 1921);

        assertEquals(0, parent.layoutRequests);
    }

    @Test
    public void widthConstraintsFollowSizeAndSafeInsets() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view);
        layout(view, 1080, 1920);
        TextView time = (TextView) ((LinearLayout) view.getChildAt(0)).getChildAt(0);
        int edge = dp(activity, 10);
        assertEquals(1080 - 2 * edge, time.getMaxWidth());

        view.setSafeInsets(Insets.of(50, 0, 30, 0));
        layout(view, 800, 1920);
        assertEquals(800 - 80 - 2 * edge, time.getMaxWidth());
    }

    private static class CountingFrameLayout extends FrameLayout {
        int layoutRequests;

        CountingFrameLayout(Context context) {
            super(context);
        }

        @Override
        public void requestLayout() {
            layoutRequests++;
            super.requestLayout();
        }
    }

    @Test
    public void statusItemsHaveMatchingAdaptiveHeightsAcrossFormatsAndFontScales() {
        Activity activity = themedActivity();
        SharedPreferences preferences = activity.getSharedPreferences("Settings", 0);
        for (float fontScale : new float[]{1f, 2f}) {
            Configuration configuration = new Configuration(activity.getResources().getConfiguration());
            configuration.fontScale = fontScale;
            Context context = new ContextThemeWrapper(activity.createConfigurationContext(configuration),
                com.theskyc.nreader.R.style.AppTheme_Material3);
            for (float textSize : new float[]{10f, 12f, 18f}) {
                for (int style : new int[]{ReaderStatusSettings.STYLE_BACKED, ReaderStatusSettings.STYLE_MINIMAL}) {
                    int previousHeight = -1;
                    for (int format : new int[]{ReaderStatusSettings.BATTERY_ICON_AND_PERCENT,
                        ReaderStatusSettings.BATTERY_ICON_ONLY, ReaderStatusSettings.BATTERY_PERCENT_ONLY}) {
                        preferences.edit().putFloat(ReaderStatusSettings.KEY_TEXT_SIZE, textSize)
                            .putInt(ReaderStatusSettings.KEY_STYLE, style)
                            .putInt(ReaderStatusSettings.KEY_BATTERY_FORMAT, format).apply();
                        ReaderStatusOverlayView view = new ReaderStatusOverlayView(context);
                        view.setTimeValue("21:38");
                        view.setBatteryValue(76, false);
                        view.setProgressValue(12, 48);
                        view.setEditorMode(true, null);
                        layout(view, 1080, 1920);

                        View time = view.getChildAt(ReaderStatusSettings.ITEM_TIME);
                        LinearLayout battery = (LinearLayout) view.getChildAt(ReaderStatusSettings.ITEM_BATTERY);
                        View progress = view.getChildAt(ReaderStatusSettings.ITEM_PROGRESS);
                        assertEquals(time.getHeight(), battery.getHeight());
                        assertEquals(time.getHeight(), progress.getHeight());
                        assertEquals(time.getY(), battery.getY(), 0f);
                        if (style == ReaderStatusSettings.STYLE_BACKED
                            && format == ReaderStatusSettings.BATTERY_ICON_ONLY) {
                            View icon = battery.getChildAt(0);
                            assertEquals(battery.getHeight(), battery.getWidth());
                            assertEquals(battery.getWidth() / 2f,
                                (icon.getLeft() + icon.getRight()) / 2f, 1f);
                        }
                        if (previousHeight >= 0) assertEquals(previousHeight, time.getHeight());
                        previousHeight = time.getHeight();
                        for (int child = 0; child < battery.getChildCount(); child++) {
                            View content = battery.getChildAt(child);
                            if (content.getVisibility() == View.GONE) continue;
                            assertTrue(content.getTop() >= battery.getPaddingTop());
                            assertTrue(content.getBottom() <= battery.getHeight() - battery.getPaddingBottom());
                            assertEquals(battery.getHeight() / 2f,
                                (content.getTop() + content.getBottom()) / 2f, 1f);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void edgeSettingChangesPlacementWithoutLosingCustomCoordinates() {
        Activity activity = themedActivity();
        android.content.SharedPreferences preferences = activity.getSharedPreferences("Settings", 0);
        preferences.edit()
            .putBoolean(ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_PROGRESS, "position_custom"), true)
            .putFloat(ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_PROGRESS, "position_x"), 1f)
            .putFloat(ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_PROGRESS, "position_y"), 1f)
            .apply();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        view.setWindowInsets(Insets.of(0, 100, 40, 80), Insets.of(0, 30, 0, 0),
            Insets.NONE, Collections.emptyList());
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setProgressValue(12, 48);
        view.setHostState(true, false, false, false, false, false);
        layout(view, 1080, 1920);
        int edge = dp(activity, 10);
        View time = view.getChildAt(ReaderStatusSettings.ITEM_TIME);
        View progress = view.getChildAt(ReaderStatusSettings.ITEM_PROGRESS);
        assertEquals(30 + edge, time.getY(), 0.01f);
        assertEquals(1920 - edge, progress.getY() + progress.getHeight(), 0.01f);

        preferences.edit().putBoolean(ReaderStatusSettings.KEY_NEAR_EDGES, false).apply();
        view.setSettings(ReaderStatusSettings.load(preferences));
        layout(view, 1080, 1920);
        assertEquals(100 + edge, time.getY(), 0.01f);
        assertEquals(1920 - 80 - edge, progress.getY() + progress.getHeight(), 0.01f);
        assertEquals(1080 - 40 - edge, progress.getX() + progress.getWidth(), 0.01f);
        assertEquals(1f, preferences.getFloat(
            ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_PROGRESS, "position_y"), -1f), 0f);

        preferences.edit().putBoolean(ReaderStatusSettings.KEY_NEAR_EDGES, true).apply();
        view.setSettings(ReaderStatusSettings.load(preferences));
        view.setWindowInsets(Insets.of(70, 0, 40, 0), Insets.of(70, 0, 0, 0),
            Insets.NONE, Collections.emptyList());
        layout(view, 1920, 1080);
        assertEquals(edge, time.getY(), 0.01f);
        assertTrue(time.getX() >= 70 + edge);
    }

    @Test
    public void editorUsesScaledReaderInsetsForSelectedSetting() {
        Activity activity = themedActivity();
        android.content.SharedPreferences preferences = activity.getSharedPreferences("Settings", 0);
        preferences.edit().putBoolean(ReaderStatusSettings.KEY_NEAR_EDGES, false).apply();
        ReaderStatusOverlayView reader = new ReaderStatusOverlayView(activity);
        reader.setWindowInsets(Insets.of(0, 100, 0, 80), Insets.of(0, 30, 0, 0),
            Insets.NONE, Collections.emptyList());
        layout(reader, 1000, 2000);
        ReaderStatusOverlayView preview = new ReaderStatusOverlayView(activity);
        reader.copyPreviewStateTo(preview, null);
        layout(preview, 500, 1000);
        layout(preview, 500, 1000);
        assertEquals(50 + dp(activity, 6),
            preview.getChildAt(ReaderStatusSettings.ITEM_TIME).getY(), 0.01f);
    }

    @Test
    public void draggingToThePreviewTopClearsTheCutoutOnEitherSide() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView reader = new ReaderStatusOverlayView(activity);
        Insets cutoutInset = Insets.of(0, 120, 0, 0);
        reader.setWindowInsets(cutoutInset, cutoutInset, Insets.NONE,
            Collections.singletonList(new Rect(440, 0, 560, 120)));
        reader.setTimeValue("21:38");
        layout(reader, 1000, 2000);

        ReaderStatusOverlayView preview = new ReaderStatusOverlayView(activity);
        activity.setContentView(preview);
        reader.copyPreviewStateTo(preview, null);
        layout(preview, 500, 1000);
        int time = ReaderStatusSettings.ITEM_TIME;
        preview.setPosition(time, 0.2f, 0.3f);
        float startX = preview.boundsForItem(time).centerX();
        float startY = preview.boundsForItem(time).centerY();
        float top = dp(activity, 7) + preview.boundsForItem(time).height() / 2f;
        dispatch(preview, MotionEvent.ACTION_DOWN, startX, startY);

        dispatch(preview, MotionEvent.ACTION_MOVE, 250, top);
        assertEquals(60f, preview.boundsForItem(time).top, 0.01f);
        dispatch(preview, MotionEvent.ACTION_MOVE, 125, top);
        assertEquals(dp(activity, 6), preview.boundsForItem(time).top, 0.01f);
        dispatch(preview, MotionEvent.ACTION_MOVE, 375, top);
        assertEquals(dp(activity, 6), preview.boundsForItem(time).top, 0.01f);
        dispatch(preview, MotionEvent.ACTION_UP, 375, top);
    }

    @Test
    public void defaultItemsFitTheSafeAreaAndDoNotOverlap() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        view.setSafeInsets(Insets.of(24, 32, 18, 28));
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setProgressValue(12, 48);
        view.setHostState(true, false, false, false, false, false);
        layout(view, 1080, 1920);

        View time = view.getChildAt(ReaderStatusSettings.ITEM_TIME);
        View battery = view.getChildAt(ReaderStatusSettings.ITEM_BATTERY);
        View progress = view.getChildAt(ReaderStatusSettings.ITEM_PROGRESS);
        assertEquals(View.VISIBLE, time.getVisibility());
        assertEquals(View.VISIBLE, battery.getVisibility());
        assertEquals(View.VISIBLE, progress.getVisibility());
        assertTrue(time.getX() + time.getWidth() < battery.getX());
        assertEquals((24 + 1080 - 18) / 2f, progress.getX() + progress.getWidth() / 2f, 0.5f);
        assertEquals(1920 - 28 - dp(activity, 10), progress.getY() + progress.getHeight(), 0.01f);
        assertFalse(view.hasOverlappingItems());
    }

    @Test
    public void stackedDefaultItemsStaySeparatedBelowACutout() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        int width = dp(activity, 50);
        int cutoutBottom = dp(activity, 55);
        Insets cutout = Insets.of(0, cutoutBottom, 0, 0);
        view.setWindowInsets(cutout, cutout, Insets.NONE,
            Collections.singletonList(new Rect(width / 2, 0, width, cutoutBottom)));
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setHostState(true, false, false, false, false, false);
        layout(view, width, dp(activity, 280));

        View time = view.getChildAt(ReaderStatusSettings.ITEM_TIME);
        View battery = view.getChildAt(ReaderStatusSettings.ITEM_BATTERY);
        assertEquals(cutoutBottom, time.getY(), 0.01f);
        assertTrue(battery.getY() >= time.getY() + time.getHeight() + dp(activity, 4));
        assertFalse(view.hasOverlappingItems());
    }

    @Test
    public void invalidProgressAndBatteryAreNeverPresentedAsZero() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        view.setTimeValue("21:38");
        view.setBatteryValue(-1, false);
        view.setProgressValue(0, 0);
        view.setHostState(true, false, false, false, false, false);

        assertEquals(View.INVISIBLE, view.getChildAt(ReaderStatusSettings.ITEM_BATTERY).getVisibility());
        assertEquals(View.INVISIBLE, view.getChildAt(ReaderStatusSettings.ITEM_PROGRESS).getVisibility());
        assertEquals("", ((TextView) ((LinearLayout) view.getChildAt(ReaderStatusSettings.ITEM_PROGRESS))
            .getChildAt(0)).getText().toString());
    }

    @Test
    public void savedCustomPositionIsUsedInTheEditorPreview() {
        Activity activity = themedActivity();
        activity.getSharedPreferences("Settings", 0).edit()
            .putBoolean(ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_TIME, "position_custom"), true)
            .putFloat(ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_TIME, "position_x"), 0.25f)
            .putFloat(ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_TIME, "position_y"), 0.75f)
            .apply();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setProgressValue(12, 48);
        view.setEditorMode(true, null);
        layout(view, 1080, 1920);

        float[] position = view.normalizedPositionFor(ReaderStatusSettings.ITEM_TIME);

        assertEquals(0.25f, position[0], 0.02f);
        assertEquals(0.75f, position[1], 0.02f);
    }

    @Test
    public void timeValueRefreshMakesTheEnabledItemVisible() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        view.setHostState(true, false, false, false, false, false);

        assertEquals(View.INVISIBLE, view.getChildAt(ReaderStatusSettings.ITEM_TIME).getVisibility());

        view.setTimeValue("21:38");

        assertEquals(View.VISIBLE, view.getChildAt(ReaderStatusSettings.ITEM_TIME).getVisibility());
    }

    @Test
    public void controlsAndModalSurfacesSuppressEveryItem() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        view.setTimeValue("21:38");
        view.setBatteryValue(60, true);
        view.setProgressValue(3, 8);
        view.setHostState(true, true, false, false, false, false);
        for (int index = 0; index < 3; index++)
            assertEquals(View.INVISIBLE, view.getChildAt(index).getVisibility());
        view.setHostState(true, false, true, false, false, false);
        for (int index = 0; index < 3; index++)
            assertEquals(View.INVISIBLE, view.getChildAt(index).getVisibility());
    }

    @Test
    public void draggingSnapsToTheCenterAndCanLeaveTheGuide() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view);
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setProgressValue(12, 48);
        view.setEditorMode(true, null);
        layout(view, 500, 700);

        int time = ReaderStatusSettings.ITEM_TIME;
        view.setPosition(time, 0.2f, 0.5f);
        float startX = view.boundsForItem(time).centerX();
        float startY = view.boundsForItem(time).centerY();
        dispatch(view, MotionEvent.ACTION_DOWN, startX, startY);
        dispatch(view, MotionEvent.ACTION_MOVE, 250 + dp(activity, 3), startY);
        assertEquals(250f, view.boundsForItem(time).centerX(), 0.01f);

        dispatch(view, MotionEvent.ACTION_MOVE, 250 + dp(activity, 28), startY);
        assertEquals(250f + dp(activity, 28), view.boundsForItem(time).centerX(), 0.01f);
        dispatch(view, MotionEvent.ACTION_UP, 250 + dp(activity, 28), startY);
    }

    @Test
    public void draggingBesideBatteryTakesPriorityOverCentering() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view);
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setProgressValue(12, 48);
        view.setEditorMode(true, null);
        layout(view, 500, 700);

        int time = ReaderStatusSettings.ITEM_TIME;
        int battery = ReaderStatusSettings.ITEM_BATTERY;
        int gap = dp(activity, 6);
        int edge = dp(activity, 10);
        float center = view.getWidth() / 2f;
        float timeWidth = view.boundsForItem(time).width();
        float batteryWidth = view.boundsForItem(battery).width();
        float batteryLeft = center + timeWidth / 2f + gap + dp(activity, 5);
        view.setPosition(battery, (batteryLeft - edge) / (view.getWidth() - 2 * edge - batteryWidth), 0.4f);
        view.setPosition(time, 0.2f, 0.4f);
        float startX = view.boundsForItem(time).centerX();
        float startY = view.boundsForItem(time).centerY();
        float row = view.boundsForItem(battery).centerY();
        dispatch(view, MotionEvent.ACTION_DOWN, startX, startY);
        dispatch(view, MotionEvent.ACTION_MOVE, center, row + dp(activity, 3));

        assertEquals(gap, view.boundsForItem(battery).left - view.boundsForItem(time).right, 0.01f);
        assertEquals(row, view.boundsForItem(time).centerY(), 0.01f);
        assertFalse(view.hasOverlappingItems());

        float awayY = row + dp(activity, 28);
        dispatch(view, MotionEvent.ACTION_MOVE, center, awayY);
        assertEquals(center, view.boundsForItem(time).centerX(), 0.01f);
        assertEquals(awayY, view.boundsForItem(time).centerY(), 0.01f);

        float beyondBattery = view.boundsForItem(battery).right + gap + timeWidth / 2f;
        dispatch(view, MotionEvent.ACTION_MOVE, beyondBattery + dp(activity, 3), row);
        assertEquals(gap, view.boundsForItem(time).left - view.boundsForItem(battery).right, 0.01f);
        assertEquals(row, view.boundsForItem(time).centerY(), 0.01f);
        dispatch(view, MotionEvent.ACTION_UP, beyondBattery, row);
    }

    @Test
    public void movingApartKeepsTheSelectedItemNearItsCorner() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view);
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setProgressValue(12, 48);
        view.setEditorMode(true, null);
        layout(view, 500, 700);

        int time = ReaderStatusSettings.ITEM_TIME;
        int battery = ReaderStatusSettings.ITEM_BATTERY;
        view.setPosition(time, 1f, 0f);
        view.setPosition(battery, 1f, 0f);
        assertEquals(time, view.overlappingItems()[0]);
        assertEquals(battery, view.overlappingItems()[1]);

        ReaderStatusSettings.Position free = view.freePositionFor(time);
        view.setPosition(time, free.x, free.y);
        assertFalse(view.hasOverlappingItems());
        assertTrue(view.boundsForItem(time).centerX() > 250f);
        assertTrue(view.boundsForItem(time).centerY() < 350f);
        assertEquals(1f, view.editorPositionFor(battery).x, 0f);
        assertEquals(0f, view.editorPositionFor(battery).y, 0f);
    }

    @Test
    public void previewAppearanceShrinksWithoutShrinkingItsTouchTargets() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view);
        view.setTimeValue("21:38");
        view.setBatteryValue(76, false);
        view.setProgressValue(12, 48);
        view.setEditorMode(true, null);
        layout(view, 500, 700);

        int time = ReaderStatusSettings.ITEM_TIME;
        int battery = ReaderStatusSettings.ITEM_BATTERY;
        int progress = ReaderStatusSettings.ITEM_PROGRESS;
        TextView clock = (TextView) ((LinearLayout) view.getChildAt(time)).getChildAt(0);
        View batteryIcon = ((LinearLayout) view.getChildAt(battery)).getChildAt(0);
        View progressBadge = view.getChildAt(progress);
        float originalClockTextSize = clock.getTextSize();
        int originalIconWidth = batteryIcon.getLayoutParams().width;
        int originalProgressHeight = progressBadge.getMinimumHeight();
        view.setPreviewAppearanceScale(0.65f);
        layout(view, 500, 700);
        view.setPosition(progress, 0.5f, 0.5f);

        assertEquals(originalClockTextSize * 0.65f, clock.getTextSize(), 0.01f);
        assertTrue(batteryIcon.getLayoutParams().width < originalIconWidth);
        assertTrue(progressBadge.getMinimumHeight() < originalProgressHeight);
        float x = view.boundsForItem(progress).centerX();
        float y = view.boundsForItem(progress).centerY() - dp(activity, 20);
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0);
        try {
            assertTrue(view.dispatchTouchEvent(down));
        } finally {
            down.recycle();
            dispatch(view, MotionEvent.ACTION_CANCEL, x, y);
        }
    }

    @Test
    public void bottomPresetKeepsItemsApartInACompactPreview() {
        Activity activity = themedActivity();
        ReaderStatusOverlayView view = new ReaderStatusOverlayView(activity);
        activity.setContentView(view);
        view.setTimeValue("21:38");
        view.setBatteryValue(100, false);
        view.setProgressValue(115, 256);
        view.setEditorMode(true, null);
        layout(view, dp(activity, 150), dp(activity, 300));

        view.arrangeOnEdge(true);

        assertFalse(view.hasOverlappingItems());
        for (int item = ReaderStatusSettings.ITEM_TIME; item <= ReaderStatusSettings.ITEM_PROGRESS; item++) {
            assertTrue(view.editorPositionFor(item).custom);
            assertTrue(view.boundsForItem(item).centerY() > view.getHeight() / 2f);
        }
    }

    @Test
    public void statusItemsPassReaderTouchesThroughUntilEditorModeIsEnabled() {
        Activity activity = themedActivity();
        FrameLayout root = new FrameLayout(activity);
        View readerSurface = new View(activity);
        int[] deliveredUps = {0};
        readerSurface.setOnTouchListener((target, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) deliveredUps[0]++;
            return true;
        });
        root.addView(readerSurface, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        ReaderStatusOverlayView overlay = new ReaderStatusOverlayView(activity);
        overlay.setTimeValue("21:38");
        overlay.setBatteryValue(60, false);
        overlay.setProgressValue(3, 8);
        overlay.setHostState(true, false, false, false, false, false);
        root.addView(overlay, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        activity.setContentView(root);
        layout(root, 1080, 1920);

        View time = overlay.getChildAt(ReaderStatusSettings.ITEM_TIME);
        float x = time.getX() + time.getWidth() / 2f;
        float y = time.getY() + time.getHeight() / 2f;
        dispatch(root, MotionEvent.ACTION_DOWN, x, y);
        dispatch(root, MotionEvent.ACTION_UP, x, y);

        assertEquals(1, deliveredUps[0]);
        overlay.setEditorMode(true, null);
        dispatch(root, MotionEvent.ACTION_DOWN, x, y);
        dispatch(root, MotionEvent.ACTION_UP, x, y);
        assertEquals(1, deliveredUps[0]);
    }

    private Activity themedActivity() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(com.theskyc.nreader.R.style.AppTheme_Material3);
        return activity;
    }

    private void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private void dispatch(View root, int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        root.dispatchTouchEvent(event);
        event.recycle();
    }
}
