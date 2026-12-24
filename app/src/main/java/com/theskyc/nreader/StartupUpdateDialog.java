package com.theskyc.nreader;

import android.content.Context;
import android.content.Intent;
import android.text.format.Formatter;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.theskyc.nreader.async.UpdateDownloadManager;
import com.theskyc.nreader.async.UpdateReminderStore;
import com.theskyc.nreader.async.VersionChecker;
import com.theskyc.nreader.async.update.UpdateDownloadRecord;
import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

final class StartupUpdateDialog {
    private static final Executor DOWNLOAD_ACTIONS = Executors.newSingleThreadExecutor();

    private final AppCompatActivity activity;
    private final VersionChecker checker;
    private final UpdateStateStore store;
    private final String version;
    private final AlertDialog dialog;
    private final TextView title;
    private final TextView size;
    private final View releaseNotes;
    private final TextView detail;
    private final LinearProgressIndicator progress;
    private final MaterialButton primary;
    private final MaterialButton secondary;
    private boolean submitting;
    private boolean cancelling;
    private boolean validating;
    @StringRes private int titleResource;

    StartupUpdateDialog(AppCompatActivity activity, VersionChecker checker, UpdateStateStore store,
                        String version, @Nullable String notes, long sizeBytes) {
        this.activity = activity;
        this.checker = checker;
        this.store = store;
        this.version = version;
        boolean blackTheme = activity.getSharedPreferences("Settings", Context.MODE_PRIVATE)
            .getBoolean(activity.getString(R.string.preference_key_black_theme), false);
        Context context = new ContextThemeWrapper(activity,
            blackTheme ? R.style.AppTheme_Material3_Black : R.style.AppTheme_Material3);
        View content = LayoutInflater.from(context).inflate(R.layout.dialog_update_available, null);
        title = content.findViewById(R.id.update_prompt_title);
        size = content.findViewById(R.id.update_prompt_size);
        releaseNotes = content.findViewById(R.id.update_prompt_release_notes);
        detail = content.findViewById(R.id.update_prompt_detail);
        progress = content.findViewById(R.id.update_prompt_progress);
        primary = content.findViewById(R.id.update_prompt_primary);
        secondary = content.findViewById(R.id.update_prompt_secondary);
        TextView target = content.findViewById(R.id.update_prompt_version);
        TextView current = content.findViewById(R.id.update_prompt_current_version);
        TextView notesText = content.findViewById(R.id.update_prompt_notes);
        target.setText(context.getString(R.string.update_notification_version, version));
        current.setText(context.getString(R.string.update_current_version_format, BuildConfig.VERSION_NAME));
        if (sizeBytes > 0L) {
            size.setText(context.getString(R.string.update_size_format, Formatter.formatFileSize(context, sizeBytes)));
        }
        notesText.setText(notes == null || notes.trim().isEmpty()
            ? context.getString(R.string.update_no_release_notes) : notes.trim());
        dialog = new MaterialAlertDialogBuilder(context)
            .setBackground(context.getDrawable(R.drawable.update_prompt_background))
            .setView(content)
            .create();
        dialog.setOnCancelListener(ignored -> {
            UpdateState state = store.load();
            if (!submitting && state.getPhase() == UpdatePhase.AVAILABLE && version.equals(state.getVersion())) {
                remindLater();
            }
        });
    }

    String getVersion() {
        return version;
    }

    boolean isShowing() {
        return dialog.isShowing();
    }

    void show(UpdateState state, Runnable onDismiss) {
        dialog.setOnDismissListener(ignored -> onDismiss.run());
        render(state);
        dialog.show();
    }

    void dismiss() {
        dialog.dismiss();
    }

    static boolean canShow(UpdateState state, String version) {
        if (!version.equals(state.getVersion())) return false;
        switch (state.getPhase()) {
            case AVAILABLE:
            case QUEUED:
            case DOWNLOADING:
            case VERIFYING:
            case READY_TO_INSTALL:
            case INSTALLING:
            case ERROR:
                return true;
            default:
                return false;
        }
    }

    void render(UpdateState state) {
        if (!canShow(state, version)) {
            dismiss();
            return;
        }
        UpdatePhase phase = state.getPhase();
        boolean available = phase == UpdatePhase.AVAILABLE && !submitting;
        releaseNotes.setVisibility(available ? View.VISIBLE : View.GONE);
        size.setVisibility(available && size.length() > 0 ? View.VISIBLE : View.GONE);
        dialog.setCancelable(!validating);
        if (submitting || phase == UpdatePhase.QUEUED || phase == UpdatePhase.DOWNLOADING
            || phase == UpdatePhase.VERIFYING) {
            renderDownload(state);
            return;
        }
        hideProgress();
        if (available) {
            setTitle(R.string.update_available);
            setAction(primary, R.string.update_download, this::startDownload);
            setAction(secondary, R.string.update_remind_later, this::remindLater);
        } else if (validating || phase == UpdatePhase.INSTALLING) {
            setTitle(validating ? R.string.update_verifying : R.string.update_installing);
            showProgress(false, 0);
            setAction(primary, 0, null);
            setAction(secondary, 0, null);
        } else if (phase == UpdatePhase.READY_TO_INSTALL) {
            setTitle(R.string.update_ready_to_install);
            setAction(primary, R.string.update_install, this::install);
            setAction(secondary, R.string.update_close, this::dismiss);
        } else {
            setTitle(R.string.update_error);
            int error = UpdateUi.errorMessage(state.getErrorCode());
            detail.setText(error);
            detail.setVisibility(View.VISIBLE);
            boolean checkAgain = error == R.string.update_error_metadata;
            setAction(primary, checkAgain ? R.string.update_view : R.string.update_retry,
                checkAgain ? this::openUpdateCenter : this::startDownload);
            setAction(secondary, R.string.update_close, this::dismiss);
        }
    }

    private void renderDownload(UpdateState state) {
        UpdatePhase phase = state.getPhase();
        boolean downloading = phase == UpdatePhase.DOWNLOADING;
        boolean knownProgress = downloading && state.hasKnownProgress();
        setTitle(downloading ? R.string.update_downloading
            : phase == UpdatePhase.VERIFYING ? R.string.update_verifying : R.string.update_queued);
        showProgress(knownProgress,
            knownProgress ? (int) (state.getDownloadedBytes() * 100L / state.getTotalBytes()) : 0);
        detail.setVisibility(knownProgress ? View.VISIBLE : View.GONE);
        if (knownProgress) {
            Context context = detail.getContext();
            detail.setText(context.getString(R.string.update_progress_format,
                Formatter.formatFileSize(context, state.getDownloadedBytes()),
                Formatter.formatFileSize(context, state.getTotalBytes())));
        }
        setAction(primary, R.string.update_continue_in_background, this::dismiss);
        setAction(secondary, R.string.update_cancel_download,
            submitting || cancelling || phase == UpdatePhase.VERIFYING ? null : this::cancelDownload);
    }

    private void showProgress(boolean knownProgress, int percent) {
        if (progress.isIndeterminate() == knownProgress) {
            progress.setVisibility(View.GONE);
            progress.setIndeterminate(!knownProgress);
        }
        progress.setVisibility(View.VISIBLE);
        if (knownProgress) progress.setProgressCompat(percent, true);
    }

    private void hideProgress() {
        progress.setVisibility(View.GONE);
        detail.setVisibility(View.GONE);
    }

    private void setTitle(@StringRes int label) {
        if (titleResource == label) return;
        titleResource = label;
        title.setText(label);
    }

    private void startDownload() {
        submitting = true;
        render(store.load());
        runDownloadAction(() -> checker.startSelectedDownload(version), () -> submitting = false);
    }

    private void cancelDownload() {
        UpdateDownloadRecord record = store.loadDownloadRecord();
        if (record == null || !version.equals(record.getVersion())) return;
        Context app = activity.getApplicationContext();
        cancelling = true;
        render(store.load());
        runDownloadAction(() -> UpdateDownloadManager.cancel(app, record), () -> cancelling = false);
    }

    private void runDownloadAction(Runnable action, Runnable onComplete) {
        DOWNLOAD_ACTIONS.execute(() -> {
            try {
                action.run();
            } finally {
                activity.runOnUiThread(() -> {
                    onComplete.run();
                    refresh();
                });
            }
        });
    }

    private void install() {
        validating = checker.installReadyUpdate(version, () -> {
            validating = false;
            refresh();
        });
        refresh();
    }

    private void refresh() {
        if (isShowing()) render(store.load());
    }

    private void openUpdateCenter() {
        dismiss();
        activity.startActivity(new Intent(activity, UpdateCenterActivity.class));
    }

    private void remindLater() {
        new UpdateReminderStore(activity).remindLater(System.currentTimeMillis());
        dismiss();
    }

    private static void setAction(MaterialButton button, @StringRes int label, @Nullable Runnable action) {
        button.setVisibility(label == 0 ? View.GONE : View.VISIBLE);
        if (label != 0) button.setText(label);
        button.setEnabled(action != null);
        button.setOnClickListener(action == null ? null : ignored -> action.run());
    }
}
