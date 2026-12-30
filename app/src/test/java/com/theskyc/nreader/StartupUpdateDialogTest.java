package com.theskyc.nreader;

import android.app.Application;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.theskyc.nreader.async.UpdateMetadataStore;
import com.theskyc.nreader.async.UpdateReminderStore;
import com.theskyc.nreader.async.VersionChecker;
import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class StartupUpdateDialogTest {
    private static final String VERSION = "99.0.0";
    private static final String APK = "/test/update.apk";
    private ActivityController<AppCompatActivity> controller;
    private AppCompatActivity activity;
    private UpdateStateStore store;
    private StartupUpdateDialog prompt;
    private AlertDialog dialog;

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity.class).setup();
        activity = controller.get();
        activity.setTheme(R.style.AppTheme_Material3);
        store = new UpdateStateStore(activity);
    }

    @After
    public void tearDown() {
        if (prompt != null) prompt.dismiss();
        controller.pause().stop().destroy();
    }

    @Test
    public void downloadStatesExposeProgressAndBackgroundDoesNotCancel() {
        show(UpdateState.available(VERSION, 1L));
        assertLabel(R.id.update_prompt_primary, R.string.update_download);
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.update_prompt_release_notes).getVisibility());
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.update_prompt_size).getVisibility());

        render(UpdateState.queued(VERSION, APK, 4000L, 2L));
        assertLabel(R.id.update_prompt_primary, R.string.update_continue_in_background);
        assertLabel(R.id.update_prompt_secondary, R.string.update_cancel_download);
        LinearProgressIndicator progress = dialog.findViewById(R.id.update_prompt_progress);
        assertTrue(progress.isIndeterminate());
        assertEquals(View.GONE, dialog.findViewById(R.id.update_prompt_release_notes).getVisibility());

        render(UpdateState.downloading(VERSION, APK, 1000L, 4000L, 3L));
        assertFalse(progress.isIndeterminate());
        assertEquals(25, progress.getProgress());
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.update_prompt_detail).getVisibility());

        dialog.findViewById(R.id.update_prompt_primary).performClick();
        assertFalse(prompt.isShowing());
        assertEquals(UpdatePhase.DOWNLOADING, store.load().getPhase());
        assertFalse(new UpdateReminderStore(activity).suppresses(VERSION, System.currentTimeMillis()));
    }

    @Test
    public void backOnlyDefersTheInitialPrompt() {
        show(UpdateState.downloading(VERSION, APK, 1L, 4L, 1L));
        dialog.cancel();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(UpdatePhase.DOWNLOADING, store.load().getPhase());
        assertFalse(new UpdateReminderStore(activity).suppresses(VERSION, System.currentTimeMillis()));

        show(UpdateState.available(VERSION, 2L));
        dialog.cancel();
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(new UpdateReminderStore(activity).suppresses(VERSION, System.currentTimeMillis()));
    }

    @Test
    public void drawerDismissalLeavesTheReminderUntouched() {
        saveRelease("Update notes");
        show(UpdateState.available(VERSION, 1L), StartupUpdateDialog.Origin.DRAWER);
        assertLabel(R.id.update_prompt_secondary, R.string.update_close);
        dialog.cancel();
        assertFalse(new UpdateReminderStore(activity).suppresses(VERSION, System.currentTimeMillis()));

        show(UpdateState.available(VERSION, 2L), StartupUpdateDialog.Origin.DRAWER);
        dialog.findViewById(R.id.update_prompt_secondary).performClick();
        assertFalse(new UpdateReminderStore(activity).suppresses(VERSION, System.currentTimeMillis()));
    }

    @Test
    public void drawerCanShowCachedReleaseDuringAnExistingCheck() {
        saveRelease("Update notes");
        show(UpdateState.checking(1L), StartupUpdateDialog.Origin.DRAWER);
        assertTrue(prompt.isShowing());
        assertLabel(R.id.update_prompt_title, R.string.update_checking);
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.update_prompt_release_notes).getVisibility());
        assertFalse(dialog.findViewById(R.id.update_prompt_primary).isEnabled());
        render(UpdateState.error(VERSION, null, "metadata", 2L));
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.update_prompt_release_notes).getVisibility());
        assertLabel(R.id.update_prompt_primary, R.string.update_view);
        saveRelease("Updated release notes");
        render(UpdateState.available(VERSION, 3L));
        assertTrue(dialog.findViewById(R.id.update_prompt_primary).isEnabled());
        TextView notes = dialog.findViewById(R.id.update_prompt_notes);
        assertEquals("Updated release notes", notes.getText().toString());
        new UpdateMetadataStore(activity).clearSelectedRelease();
        prompt.render(store.load());
        assertFalse(prompt.isShowing());
    }

    @Test
    public void readyAndFailureHaveDistinctActionsAndStalePromptCloses() {
        show(UpdateState.readyToInstall(VERSION, APK, 500L, 1L));
        assertLabel(R.id.update_prompt_primary, R.string.update_install);
        assertLabel(R.id.update_prompt_secondary, R.string.update_close);
        assertEquals(View.GONE, dialog.findViewById(R.id.update_prompt_progress).getVisibility());

        render(UpdateState.error(VERSION, APK, "download", 2L));
        assertLabel(R.id.update_prompt_primary, R.string.update_retry);
        assertLabel(R.id.update_prompt_detail, R.string.update_error_download);

        render(UpdateState.available("99.0.1", 3L));
        assertFalse(prompt.isShowing());
    }

    @Test
    public void downloadButtonStaysInTheDialogAndSurfacesMissingReleaseMetadata() throws Exception {
        show(UpdateState.available(VERSION, 1L));
        dialog.findViewById(R.id.update_prompt_primary).performClick();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
        while (store.load().getPhase() != UpdatePhase.ERROR && System.nanoTime() < deadline) {
            Thread.sleep(10L);
        }
        assertEquals("metadata", store.load().getErrorCode());
        assertTrue(prompt.isShowing());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test
    public void longNotesScrollWithActionsInsideTheDialogBounds() {
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_update_available, null);
        TextView notes = content.findViewById(R.id.update_prompt_notes);
        notes.setText("Release note\n".repeat(100));
        content.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.AT_MOST));
        content.layout(0, 0, content.getMeasuredWidth(), content.getMeasuredHeight());
        ScrollView scroll = content.findViewById(R.id.update_prompt_body);
        MaterialButton secondary = content.findViewById(R.id.update_prompt_secondary);
        View actions = (View) secondary.getParent();
        assertTrue(scroll.canScrollVertically(1));
        assertTrue(actions.getTop() >= scroll.getBottom());
        assertTrue(actions.getTop() + secondary.getBottom() <= content.getHeight());
    }

    private void show(UpdateState state) {
        show(state, StartupUpdateDialog.Origin.STARTUP);
    }

    private void saveRelease(String notes) {
        new UpdateMetadataStore(activity).saveSelectedRelease(VERSION, BuildConfig.VERSION_CODE + 1L,
            "https://example.com/update.apk", notes, false, "a".repeat(64), 4000L);
    }

    private void show(UpdateState state, StartupUpdateDialog.Origin origin) {
        store.save(state);
        VersionChecker checker = new VersionChecker(activity, true, null, false);
        prompt = new StartupUpdateDialog(activity, checker, store, VERSION, "Update notes", 4000L, origin);
        prompt.show(state, () -> {});
        dialog = (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private void render(UpdateState state) {
        store.save(state);
        prompt.render(state);
    }

    private void assertLabel(int viewId, int stringId) {
        TextView text = dialog.findViewById(viewId);
        assertEquals(activity.getString(stringId), text.getText().toString());
    }
}
