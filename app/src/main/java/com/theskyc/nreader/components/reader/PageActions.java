package com.theskyc.nreader.components.reader;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.R;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.ReaderBookmark;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.DebugImageMask;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Shared page operations; renderer callbacks always receive the captured logical page. */
public final class PageActions {
    public interface Renderer {
        ReaderPageLoadState state(int page);
        boolean rotate(int page);
        void retry(int page);
    }

    private static final ExecutorService WORKER = Executors.newFixedThreadPool(2);
    private final FragmentActivity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ActivityResultLauncher<String[]> permission;
    private Session session;
    private Session permissionSession;
    private boolean permissionGranted;
    private boolean permissionResolved;
    private boolean permissionInFlight;
    private boolean restoredPermission;

    public PageActions(FragmentActivity activity) {
        this.activity = activity;
        Bundle restored = activity.getSavedStateRegistry().consumeRestoredStateForKey("page-actions");
        restoredPermission = restored != null && restored.getBoolean("permission");
        permissionInFlight = restored != null && restored.getBoolean("inFlight");
        permissionResolved = restored != null && restored.getBoolean("resolved");
        activity.getSavedStateRegistry().registerSavedStateProvider("page-actions", () -> {
            Bundle state = new Bundle();
            state.putBoolean("permission", permissionSession != null || restoredPermission);
            state.putBoolean("inFlight", permissionInFlight);
            state.putBoolean("resolved", permissionResolved);
            return state;
        });
        permission = activity.registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            Global.initStorage(activity);
            permissionGranted = Global.hasStoragePermission(activity);
            permissionResolved = true;
            permissionInFlight = false;
            resumePermission();
        });
        activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override public void onResume(LifecycleOwner owner) { resumePermission(); }
            @Override public void onDestroy(LifecycleOwner owner) {
                if (session != null) session.close();
                permissionSession = null;
            }
        });
    }

    public void show(View anchor, PageActionTarget target, Renderer renderer, Runnable settings) {
        show(anchor, target, renderer, settings, null);
    }

    public void show(View anchor, PageActionTarget target, Renderer renderer, Runnable settings, Runnable preview) {
        restoredPermission = false;
        permissionSession = null;
        if (session != null) session.close();
        session = new Session(anchor, target, renderer, settings, preview);
        session.show();
    }

    public void clear(View anchor) {
        if (session != null && session.anchor == anchor) {
            permissionSession = null;
            session.close();
        }
    }

    private void resumePermission() {
        if (restoredPermission && permissionResolved && activity.getLifecycle().getCurrentState()
            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            restoredPermission = false;
            ContextActionSheet unavailable = new ContextActionSheet(activity.findViewById(android.R.id.content),
                activity.getString(R.string.context_save_original));
            unavailable.detail(R.string.reader_page_unavailable);
            unavailable.action(android.R.string.ok, unavailable::dismiss);
            unavailable.show();
            return;
        }
        if (permissionSession == null || !permissionResolved || !activity.getLifecycle().getCurrentState()
            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return;
        Session pending = permissionSession;
        permissionSession = null;
        permissionResolved = false;
        if (session != pending) return;
        show(activity.findViewById(android.R.id.content), pending.target, pending.renderer, pending.settings,
            pending.preview);
        if (permissionGranted) session.export(false, false);
        else {
            session.initialDetail = false;
            session.sheet.detail(R.string.download_error_storage);
        }
    }

    private final class Session {
        final PageActionTarget target;
        final View anchor;
        final Renderer renderer;
        final Runnable settings;
        final Runnable preview;
        final ContextActionSheet sheet;
        final MaterialButton bookmark, save, share, rotate, retry;
        Future<?> read, export;
        ReaderBookmark existing;
        AlertDialog editor;
        boolean bookmarkReady;
        boolean bookmarkSaving;
        boolean exporting;
        boolean initialDetail = true;
        boolean closed;
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                if (closed) return;
                boolean current = target.isCurrent();
                ReaderPageLoadState state = renderer.state(target.page);
                rotate.setEnabled(current && !exporting && state == ReaderPageLoadState.READY);
                retry.setEnabled(current && !exporting && state == ReaderPageLoadState.FAILED);
                if (!current) {
                    sheet.detail(R.string.reader_page_unavailable);
                    bookmark.setEnabled(false);
                    save.setEnabled(false);
                    share.setEnabled(false);
                }
                main.postDelayed(this, 250);
            }
        };

        Session(View anchor, PageActionTarget target, Renderer renderer, Runnable settings, Runnable preview) {
            this.anchor = anchor;
            this.target = target;
            this.renderer = renderer;
            this.settings = settings;
            this.preview = preview;
            sheet = new ContextActionSheet(anchor, activity.getString(R.string.context_page_actions, target.page));
            if (preview != null) sheet.action(R.string.viewer_preview_image, () -> {
                if (target.isCurrent()) preview.run();
                sheet.dismiss();
            });
            bookmark = sheet.action(R.string.reader_bookmark_add, this::editBookmark);
            bookmark.setEnabled(false);
            save = sheet.action(R.string.context_save_original, () -> export(false, false));
            share = sheet.action(R.string.context_share_original, this::shareOptions);
            rotate = sheet.action(R.string.rotate_image, () -> {
                if (!target.isCurrent() || !renderer.rotate(target.page)) sheet.detail(R.string.reader_page_unavailable);
                else sheet.dismiss();
            });
            retry = sheet.action(R.string.retry, () -> {
                initialDetail = false;
                if (target.isCurrent()) renderer.retry(target.page);
                sheet.detail(R.string.reader_page_loading);
            });
            if (settings != null) sheet.action(R.string.reader_settings_title, () -> { sheet.dismiss(); settings.run(); });
            sheet.onClosed(() -> {
                closed = true;
                main.removeCallbacks(refresh);
                if (read != null) read.cancel(true);
                if (export != null) export.cancel(true);
                if (editor != null) editor.dismiss();
            });
        }

        void show() {
            sheet.show();
            refresh.run();
            WORKER.execute(target::captureSource);
            if (target.galleryId <= 0) sheet.detail(R.string.reader_bookmarks_unavailable);
            else {
                sheet.detail(R.string.reader_page_loading);
                read = WORKER.submit(() -> {
                    try {
                        ReaderBookmark found = null;
                        for (ReaderBookmark item : Queries.ReaderBookmarkTable.getForGallery(target.galleryId))
                            if (item.page == target.page) { found = item; break; }
                        ReaderBookmark result = found;
                        main.post(() -> {
                            if (closed || !target.isCurrent()) return;
                            existing = result;
                            bookmarkReady = true;
                            bookmark.setText(result == null ? R.string.reader_bookmark_add : R.string.context_edit_bookmark);
                            bookmark.setEnabled(true);
                            if (!exporting && initialDetail) sheet.detail(activity.getString(R.string.bookmark_page_format, target.page));
                        });
                    } catch (RuntimeException error) { failure(error, R.string.context_state_failed); }
                });
            }
        }

        void close() { sheet.dismiss(); }

        void editBookmark() {
            if (closed || editor != null || bookmarkSaving || !bookmarkReady || !target.isCurrent()) return;
            View fields = activity.getLayoutInflater().inflate(R.layout.dialog_reader_bookmark, null);
            EditText title = fields.findViewById(R.id.reader_bookmark_title);
            EditText note = fields.findViewById(R.id.reader_bookmark_note);
            String defaultTitle = activity.getString(R.string.reader_bookmark_default_title, target.page);
            title.setText(existing == null ? defaultTitle : existing.title);
            note.setText(existing == null ? "" : existing.note);
            AlertDialog submittedEditor = new MaterialAlertDialogBuilder(activity).setTitle(bookmark.getText()).setView(fields)
                .setPositiveButton(R.string.ok, null).setNegativeButton(R.string.cancel, null).create();
            editor = submittedEditor;
            submittedEditor.setOnShowListener(ignored -> submittedEditor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                if (bookmarkSaving) return;
                String enteredTitle = title.getText().toString().trim();
                String name = enteredTitle.isEmpty() ? defaultTitle : enteredTitle;
                String text = note.getText().toString();
                bookmarkSaving = true;
                bookmark.setEnabled(false);
                submittedEditor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                WORKER.execute(() -> {
                    try {
                        long id = target.isCurrent() ? Queries.ReaderBookmarkTable.upsertIfCurrent(
                            target.galleryId, target.page, name, text, target.restoreGeneration) : -1;
                        main.post(() -> {
                            bookmarkSaving = false;
                            if (closed) return;
                            boolean ownsEditor = editor == submittedEditor;
                            if (ownsEditor) {
                                submittedEditor.dismiss();
                            }
                            bookmark.setEnabled(target.isCurrent());
                            if (id > 0) {
                                existing = new ReaderBookmark(id, target.galleryId, target.page, name, text, 0, 0);
                                bookmark.setText(R.string.context_edit_bookmark);
                                if (ownsEditor) sheet.dismiss();
                            } else sheet.detail(R.string.context_state_failed);
                        });
                    } catch (RuntimeException error) {
                        main.post(() -> {
                            bookmarkSaving = false;
                            if (closed) return;
                            if (editor == submittedEditor) {
                                submittedEditor.dismiss();
                            }
                            bookmark.setEnabled(target.isCurrent());
                        });
                        failure(error, R.string.context_state_failed);
                    }
                });
            }));
            showEditor();
        }

        void shareOptions() {
            if (closed || editor != null || exporting) return;
            if (target.link == null) { export(true, false); return; }
            editor = new MaterialAlertDialogBuilder(activity).setTitle(R.string.send_with_title)
                .setMessage(R.string.caption_send_with_title)
                .setPositiveButton(R.string.yes, (dialog, which) -> export(true, true))
                .setNegativeButton(R.string.no, (dialog, which) -> export(true, false)).create();
            showEditor();
        }

        void showEditor() {
            sheet.hide();
            AlertDialog shownEditor = editor;
            shownEditor.setOnDismissListener(ignored -> {
                if (editor != shownEditor) return;
                editor = null;
                if (!closed && session == this && anchor.isAttachedToWindow() && activity.getLifecycle().getCurrentState()
                    .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) sheet.show();
            });
            shownEditor.show();
        }

        void export(boolean sharing, boolean withText) {
            if (closed || exporting) return;
            initialDetail = false;
            if (!target.isCurrent() || DebugImageMask.isEnabled(activity)) {
                sheet.detail(R.string.reader_page_unavailable);
                return;
            }
            if (!sharing && !Global.hasStoragePermission(activity)) {
                if (permissionInFlight) return;
                permissionSession = this;
                permissionInFlight = true;
                permissionGranted = false;
                permissionResolved = false;
                permission.launch(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE});
                return;
            }
            File destination = sharing ? new File(activity.getCacheDir(), "reader-share") : Global.SCREENFOLDER;
            if (destination == null) { sheet.detail(R.string.download_error_storage); return; }
            exporting = true;
            save.setEnabled(false);
            share.setEnabled(false);
            sheet.detail(R.string.reader_page_loading);
            android.content.Context app = activity.getApplicationContext();
            export = WORKER.submit(() -> {
                try {
                    target.captureSource();
                    if (!target.sourceAvailable()) throw new IOException("Captured page is unavailable");
                    ReaderPageExport.Result result = ReaderPageExport.prepare(app, target.source, destination,
                        target.galleryId + "-" + target.page, true);
                    if (!target.sourceAvailable() || Thread.currentThread().isInterrupted() || DebugImageMask.isEnabled(app)) {
                        result.file.delete();
                        throw new IOException("Captured page changed during export");
                    }
                    main.post(() -> {
                        if (closed || session != this || !sheet.isShowing() || !activity.getLifecycle().getCurrentState()
                            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                            || !target.isCurrent() || DebugImageMask.isEnabled(app)) {
                            result.file.delete();
                            exporting = false;
                            save.setEnabled(target.isCurrent());
                            share.setEnabled(target.isCurrent());
                            return;
                        }
                        exporting = false;
                        save.setEnabled(true);
                        share.setEnabled(true);
                        if (!sharing) { sheet.detail(R.string.export_finished); return; }
                        try {
                            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".provider", result.file);
                            Intent intent = new Intent(Intent.ACTION_SEND).setType(result.mimeType)
                                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            if (withText) intent.putExtra(Intent.EXTRA_TEXT, target.link);
                            activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share_with)));
                            sheet.dismiss();
                        } catch (RuntimeException error) { failure(error, R.string.send_image_error); }
                    });
                } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                catch (IOException | RuntimeException error) { failure(error, R.string.reader_page_unavailable); }
            });
        }

        void failure(Exception error, int message) {
            LogUtility.w("Unable to complete captured page action", error);
            main.post(() -> {
                if (closed) return;
                initialDetail = false;
                exporting = false;
                save.setEnabled(target.isCurrent());
                share.setEnabled(target.isCurrent());
                sheet.detail(message);
            });
        }
    }
}
