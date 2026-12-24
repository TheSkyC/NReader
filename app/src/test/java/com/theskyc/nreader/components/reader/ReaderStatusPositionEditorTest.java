package com.theskyc.nreader.components.reader;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.Looper;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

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
