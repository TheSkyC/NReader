package com.theskyc.nreader.components.reader;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.graphics.Insets;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 32, application = Application.class)
public class ReaderStatusPositionEditorTest {
    @Test
    public void completionSavesTheDraftPositionsTogether() {
        Activity activity = createActivity();
        SharedPreferences preferences = activity.getSharedPreferences("Settings", 0);
        int[] saves = {0};
        ReaderStatusPositionEditor.show(activity, preferences, null, () -> saves[0]++);
        BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();

        dialog.findViewById(R.id.reader_status_corner_top_left).performClick();
        dialog.findViewById(R.id.reader_status_position_battery).performClick();
        dialog.findViewById(R.id.reader_status_corner_bottom_left).performClick();
        assertFalse(ReaderStatusSettings.load(preferences).timePosition.custom);
        assertFalse(ReaderStatusSettings.load(preferences).batteryPosition.custom);

        dialog.findViewById(R.id.reader_status_position_done).performClick();
        ReaderStatusSettings saved = ReaderStatusSettings.load(preferences);
        assertTrue(saved.timePosition.custom);
        assertEquals(0f, saved.timePosition.y, 0f);
        assertTrue(saved.batteryPosition.custom);
        assertEquals(1f, saved.batteryPosition.y, 0f);
        assertFalse(saved.progressPosition.custom);
        assertEquals(1, saves[0]);
    }

    @Test
    public void draggingAcrossAnOverlapKeepsTheSheetControlsStableUntilRelease() {
        Activity activity = createActivity();
        SharedPreferences preferences = activity.getSharedPreferences("Settings", 0);
        ReaderStatusPositionEditor.show(activity, preferences, null, () -> {});
        BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
        ReaderStatusOverlayView preview = dialog.findViewById(R.id.reader_status_position_preview);
        View warning = dialog.findViewById(R.id.reader_status_overlap_panel);
        preview.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY));
        preview.layout(0, 0, 500, 700);
        dialog.findViewById(R.id.reader_status_corner_top_left).performClick();

        RectF time = preview.boundsForItem(ReaderStatusSettings.ITEM_TIME);
        RectF battery = preview.boundsForItem(ReaderStatusSettings.ITEM_BATTERY);
        dispatch(preview, MotionEvent.ACTION_DOWN, time.centerX(), time.centerY());
        dispatch(preview, MotionEvent.ACTION_MOVE, battery.centerX(), battery.centerY());
        assertTrue(preview.hasOverlappingItems());
        assertEquals(View.GONE, warning.getVisibility());

        dispatch(preview, MotionEvent.ACTION_MOVE, time.centerX(), time.centerY());
        assertFalse(preview.hasOverlappingItems());
        assertEquals(View.GONE, warning.getVisibility());

        dispatch(preview, MotionEvent.ACTION_MOVE, battery.centerX(), battery.centerY());
        dispatch(preview, MotionEvent.ACTION_UP, battery.centerX(), battery.centerY());
        assertEquals(View.VISIBLE, warning.getVisibility());
    }

    private void dispatch(ReaderStatusOverlayView preview, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(0, 0, action, x, y, 0);
        preview.dispatchTouchEvent(event);
        event.recycle();
    }

    @Test
    public void safeAreaHintAppearsOnlyWhenThePreviewReservesSpace() {
        Activity activity = createActivity();
        SharedPreferences preferences = activity.getSharedPreferences("Settings", 0);
        ReaderStatusPositionEditor.show(activity, preferences, null, () -> {});
        BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
        ReaderStatusOverlayView preview = dialog.findViewById(R.id.reader_status_position_preview);
        View hint = dialog.findViewById(R.id.reader_status_position_safe_area);
        preview.layout(0, 0, 500, 700);
        assertEquals(View.GONE, hint.getVisibility());

        Insets topInset = Insets.of(0, 40, 0, 0);
        preview.setWindowInsets(topInset, topInset, Insets.NONE,
            Collections.singletonList(new Rect(220, 0, 280, 40)));
        preview.layout(0, 0, 500, 701);
        assertEquals(View.VISIBLE, hint.getVisibility());

        preview.setWindowInsets(Insets.NONE, Insets.NONE, Insets.NONE, Collections.emptyList());
        preview.layout(0, 0, 500, 700);
        assertEquals(View.GONE, hint.getVisibility());
    }

    @Test
    public void leavingTheEditorDiscardsDraftReset() {
        Activity activity = createActivity();
        SharedPreferences preferences = activity.getSharedPreferences("Settings", 0);
        SharedPreferences.Editor editor = preferences.edit();
        ReaderStatusSettings.writePosition(editor, ReaderStatusSettings.ITEM_TIME,
            ReaderStatusSettings.Position.custom(0.25f, 0.75f));
        editor.apply();

        ReaderStatusPositionEditor.show(activity, preferences, null, () -> {});
        BottomSheetDialog dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
        dialog.findViewById(R.id.reader_status_reset_selected).performClick();
        dialog.getOnBackPressedDispatcher().onBackPressed();
        androidx.appcompat.app.AlertDialog confirmation =
            (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
        confirmation.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();

        assertFalse(dialog.isShowing());
        assertEquals(0.75f, ReaderStatusSettings.load(preferences).timePosition.y, 0f);
    }

    private Activity createActivity() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.AppTheme_Material3);
        return activity;
    }
}
