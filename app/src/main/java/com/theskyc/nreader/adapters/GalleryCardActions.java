// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.View;

import com.theskyc.nreader.R;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.OnlineFavoriteClient;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.downloader.ArchiveRequestClient;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.async.downloader.DownloadFailure;
import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.async.downloader.StoppedDownload;
import com.theskyc.nreader.components.views.RangeSelector;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.DownloadPreferences;
import com.theskyc.nreader.utility.LogUtility;

import java.util.List;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class GalleryCardActions {
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private GalleryCardActions() {}

    private static boolean active(View anchor) {
        Context context = anchor.getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                Activity activity = (Activity) context;
                return anchor.isAttachedToWindow() && !activity.isFinishing() && !activity.isDestroyed();
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return anchor.isAttachedToWindow();
    }

    private static View feedbackAnchor(View anchor) {
        Context context = anchor.getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return ((Activity) context).findViewById(android.R.id.content);
            context = ((ContextWrapper) context).getBaseContext();
        }
        return anchor;
    }

    static void favorite(View anchor, GenericGallery gallery, boolean remove,
                         BooleanSupplier current, Runnable finished) {
        View feedback = feedbackAnchor(anchor);
        if (remove) {
            executor.execute(() -> {
                try {
                    Queries.FavoriteTable.removeFavorite(gallery.getId());
                    main.post(() -> {
                        if (!active(feedback)) return;
                        if (current.getAsBoolean()) finished.run();
                    });
                } catch (RuntimeException exception) {
                    fail(anchor, current, finished, exception);
                }
            });
        } else if (gallery instanceof Gallery && gallery.isValid() && gallery.getPageCount() > 0) {
            saveFavorite(anchor, (Gallery) gallery, current, finished);
        } else if (gallery instanceof com.theskyc.nreader.api.SimpleGallery && gallery.isValid()) {
            saveFavorite(anchor, gallery, current, finished);
        } else {
            resolve(anchor, gallery, current, resolved -> saveFavorite(anchor, resolved, current, finished), finished);
        }
    }

    static void onlineFavorite(View anchor, int galleryId,
                               BooleanSupplier current,
                               Runnable finished, Consumer<Boolean> updated) {
        OnlineFavoriteClient.toggle(anchor.getContext(), galleryId,
            new OnlineFavoriteClient.Result() {
            @Override
            public void onSuccess(boolean favorited) {
                main.post(() -> {
                    if (!active(anchor) || !current.getAsBoolean()) return;
                    updated.accept(favorited);
                    finished.run();
                });
            }

            @Override
            public void onFailure() {
                fail(anchor, current, finished, null);
            }

            @Override
            public void onRateLimited(long retryAfterMillis) {
                main.post(() -> {
                    if (!active(anchor) || !current.getAsBoolean()) return;
                    finished.run();
                    showFeedback(anchor, rateLimitMessage(anchor.getContext(), retryAfterMillis),
                        "gallery-card-action-rate-limit", FeedbackMessage.Category.ERROR,
                        FeedbackMessage.Priority.NORMAL, 5000, 0, null);
                });
            }
            });
    }

    private static void saveFavorite(View anchor, GenericGallery gallery, BooleanSupplier current, Runnable finished) {
        View feedback = feedbackAnchor(anchor);
        executor.execute(() -> {
            try {
                Queries.FavoriteTable.addFavorite(gallery);
                main.post(() -> {
                    if (!active(feedback)) return;
                    if (current.getAsBoolean()) finished.run();
                });
            } catch (RuntimeException exception) {
                fail(anchor, current, finished, exception);
            }
        });
    }

    private static void resolve(View anchor, GenericGallery gallery, BooleanSupplier current,
                                Consumer<Gallery> result, Runnable finished) {
        executor.execute(() -> {
            try {
                Gallery saved = gallery instanceof Gallery ? (Gallery) gallery
                    : Queries.GalleryTable.galleryFromId(anchor.getContext(), gallery.getId());
                if (saved != null && saved.isValid() && saved.getPageCount() > 0 && !saved.getGalleryData().isIncomplete()) {
                    main.post(() -> {
                        result.accept(saved);
                    });
                    return;
                }
                InspectorV3.galleryInspector(anchor.getContext(), gallery.getId(), new InspectorV3.DefaultInspectorResponse() {
                    @Override
                    public void onSuccess(List<GenericGallery> galleries) {
                        if (galleries.size() != 1 || !(galleries.get(0) instanceof Gallery)
                            || galleries.get(0).getId() != gallery.getId()
                            || !galleries.get(0).isValid() || galleries.get(0).getPageCount() <= 0) {
                            fail(anchor, current, finished, null);
                            return;
                        }
                        main.post(() -> {
                            result.accept((Gallery) galleries.get(0));
                        });
                    }

                    @Override
                    public void onFailure(Exception exception) {
                        fail(anchor, current, finished, exception);
                    }
                }).start();
            } catch (RuntimeException exception) {
                fail(anchor, current, finished, exception);
            }
        });
    }

    private static void fail(View anchor, BooleanSupplier current, Runnable finished, Exception exception) {
        if (exception != null) LogUtility.w("Unable to complete gallery card action", exception);
        main.post(() -> {
            if (!active(anchor) || !current.getAsBoolean()) return;
            finished.run();
            showFeedback(anchor, R.string.unable_to_connect_to_the_site, "gallery-card-action-failure",
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, 5000, 0, null);
        });
    }

    private static void showFeedback(View anchor, int messageId, String key,
            FeedbackMessage.Category category, FeedbackMessage.Priority priority,
            long lifetimeMillis, int actionLabelId, FeedbackMessage.Action action) {
        Context context = anchor.getContext();
        showFeedback(anchor, context.getString(messageId), key, category, priority, lifetimeMillis,
            actionLabelId, action);
    }

    private static void showFeedback(View anchor, String message, String key,
            FeedbackMessage.Category category, FeedbackMessage.Priority priority,
            long lifetimeMillis, int actionLabelId, FeedbackMessage.Action action) {
        Context context = anchor.getContext();
        while (context instanceof ContextWrapper && !(context instanceof GeneralActivity)) {
            context = ((ContextWrapper) context).getBaseContext();
        }
        if (!(context instanceof GeneralActivity)) return;
        GeneralActivity activity = (GeneralActivity) context;
        FeedbackCenter.show(activity, new FeedbackMessage(message, category,
            priority, key, lifetimeMillis, false,
            actionLabelId == 0 ? null : activity.getString(actionLabelId), action));
    }

    private static String rateLimitMessage(Context context, long retryAfterMillis) {
        if (retryAfterMillis > 0 && retryAfterMillis <= 7L * 24 * 60 * 60 * 1000) {
            String time = DateUtils.formatDateTime(context, System.currentTimeMillis() + retryAfterMillis,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME);
            return context.getString(R.string.api_rate_limited_until, time);
        }
        return context.getString(R.string.api_rate_limited);
    }

    static void download(View anchor, GenericGallery gallery, boolean forceOptions,
                         BooleanSupplier current, Runnable finished) {
        Context context = anchor.getContext();
        if (!Global.hasStoragePermission(context)) {
            showFeedback(anchor, R.string.download_error_storage, "download-storage-permission",
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, 5000, 0, null);
            finished.run();
            return;
        }
        View host = feedbackAnchor(anchor);
        Runnable refreshCard = () -> {
            if (current.getAsBoolean()) finished.run();
        };
        if (!forceOptions && !DownloadPreferences.showOptions(context)) {
            boolean preferZip = DownloadPreferences.prefersZip(context);
            if (preferZip && ArchiveRequestClient.canRequestArchive(context)
                && (!(gallery instanceof Gallery) || !gallery.isValid() || gallery.getGalleryData().isIncomplete())) {
                resolve(host, gallery, () -> active(host), resolved -> {
                    DownloadGalleryV2.downloadFullGallery(context, resolved, true);
                    refreshCard.run();
                }, refreshCard);
            } else {
                DownloadGalleryV2.downloadFullGallery(context, gallery, preferZip);
                refreshCard.run();
            }
            return;
        }
        RangeSelector preparing = new RangeSelector(context, gallery.getTitle());
        AtomicBoolean settled = new AtomicBoolean();
        Runnable complete = () -> {
            if (!settled.compareAndSet(false, true)) return;
            if (preparing.isShowing()) preparing.dismiss();
            refreshCard.run();
        };
        preparing.setOnDismissListener(dialog -> complete.run());
        preparing.show();

        BooleanSupplier requestCurrent = () -> !settled.get() && preparing.isShowing() && active(host);
        resolve(host, gallery, requestCurrent, resolved -> {
            if (!requestCurrent.getAsBoolean() || !settled.compareAndSet(false, true)) return;
            preparing.bindGallery(resolved);
            refreshCard.run();
        }, complete);
    }

    static void files(View anchor, GenericGallery gallery, int label, int detail,
                      boolean repair, BooleanSupplier current, Runnable finished) {
        File directory = gallery instanceof com.theskyc.nreader.api.local.LocalGallery
            ? ((com.theskyc.nreader.api.local.LocalGallery) gallery).getDirectory() : null;
        files(anchor, gallery, label, detail, repair, current, finished, directory);
    }

    private static void files(View anchor, GenericGallery gallery, int label, int detail,
                              boolean repair, BooleanSupplier current, Runnable finished, File directory) {
        new GalleryFileActions(anchor, gallery, directory, repair, current);
    }

    static void task(View anchor, GalleryDownloaderV2 downloader) {
        clear(anchor);
        Context context = anchor.getContext();
        String detail = taskDetail(context, downloader);
        ContextActionSheet dialog = new ContextActionSheet(anchor, downloader.getTitle());
        anchor.setTag(R.id.contextual_task_owner, dialog);
        dialog.onClosed(() -> {
            if (anchor.getTag(R.id.contextual_task_owner) == dialog)
                anchor.setTag(R.id.contextual_task_owner, null);
        });
        dialog.detail(detail);
        if (canSwitchToPages(downloader)) {
            action(dialog, R.string.download_switch_to_pages,
                () -> taskCommand(anchor, downloader,
                    () -> {
                        if (!canSwitchToPages(downloader)) return false;
                        DownloadGalleryV2.switchRejectedArchiveToPages(context, downloader);
                        return true;
                    }));
        }
        boolean running = downloader.getStatus() == GalleryDownloaderV2.Status.DOWNLOADING
            || downloader.isWaitingForRetry();
        boolean archiveResumeRetry = downloader.canRetryArchiveResume();
        if (!downloader.hasUnrepresentableRetry() && (downloader.canRetry() || archiveResumeRetry)) {
            action(dialog, running ? R.string.pause_download
                : archiveResumeRetry ? R.string.retry : R.string.start_download, () -> {
                if (running) taskCommand(anchor, downloader, downloader::pauseIfRunning);
                else if (archiveResumeRetry) {
                    confirmTaskRetry(anchor, downloader, downloader::retryArchiveAfterInvalidResume);
                }
                else if (downloader.getFailure() == DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN) {
                    confirmTaskRetry(anchor, downloader, downloader::retryArchiveAfterUnknownOutcome);
                } else {
                    taskCommand(anchor, downloader, () -> {
                        if (!downloader.canRetry() || downloader.hasUnrepresentableRetry()
                            || downloader.getFailure() == DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN) return false;
                        downloader.retry();
                        DownloadQueue.givePriority(downloader);
                        DownloadGalleryV2.startWork(context);
                        return true;
                    });
                }
            });
        }
        if (downloader.canStop())
            action(dialog, R.string.stop_download, () -> stopDownload(context, downloader));
        Gallery gallery = downloader.getGallery();
        if (gallery != null) action(dialog, R.string.context_local_files, () -> taskCommand(anchor, downloader, () -> {
            File folder = downloader.getFolder();
            if (folder == null) folder = downloader.getRepairFolder();
            if (folder == null) return false;
            files(feedbackAnchor(anchor), gallery, R.string.context_local_files,
                0, true, () -> active(feedbackAnchor(anchor)), () -> { }, folder);
            return true;
        }));
        dialog.show();
    }

    static void clear(View anchor) {
        Object owner = anchor.getTag(R.id.contextual_task_owner);
        if (owner instanceof ContextActionSheet) ((ContextActionSheet) owner).dismiss();
        anchor.setTag(R.id.contextual_task_owner, null);
    }

    private static void confirmTaskRetry(View anchor, GalleryDownloaderV2 downloader, BooleanSupplier retry) {
        View host = feedbackAnchor(anchor);
        ContextActionSheet confirmation = new ContextActionSheet(host, downloader.getTitle());
        confirmation.detail(R.string.download_archive_unknown_retry_confirm);
        confirmation.action(R.string.retry, () -> {
            boolean applied = DownloadQueue.runIfCurrent(downloader, () -> {
                if (!retry.getAsBoolean()) return false;
                DownloadQueue.givePriority(downloader);
                DownloadGalleryV2.startWork(host.getContext());
                return true;
            });
            if (applied) confirmation.dismiss();
            else confirmation.detail(R.string.context_state_failed);
        });
        confirmation.action(R.string.cancel, confirmation::dismiss);
        confirmation.show();
    }

    private static void taskCommand(View anchor, GalleryDownloaderV2 downloader, BooleanSupplier command) {
        if (!DownloadQueue.runIfCurrent(downloader, command))
            showFeedback(feedbackAnchor(anchor), R.string.context_state_failed, "expired-download-action",
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, 5000, 0, null);
    }

    static void stopDownload(Context context, GalleryDownloaderV2 downloader) {
        StoppedDownload stopped = DownloadQueue.stopForUndo(downloader);
        if (stopped == null) return;
        downloader.observeCancellation(completed -> {
            boolean undo = completed && stopped.canUndo();
            FeedbackCenter.show(context, new FeedbackMessage(
                context.getString(completed ? R.string.download_stopped : R.string.download_cleanup_failed),
                completed ? FeedbackMessage.Category.NEUTRAL : FeedbackMessage.Category.ERROR,
                completed ? FeedbackMessage.Priority.NORMAL : FeedbackMessage.Priority.IMPORTANT,
                "download-stop-" + downloader.getId(), 5000, false,
                undo ? context.getString(R.string.cover_undo) : null, undo ? stopped::undo : null, stopped::dismiss));
        });
    }

    static void task(Context context, GalleryDownloaderV2 downloader) {
        View anchor = context instanceof Activity
            ? ((Activity) context).findViewById(android.R.id.content)
            : new View(context);
        task(anchor, downloader);
    }

    static int taskLabel(GalleryDownloaderV2 downloader) {
        if (downloader.isWaitingForRetry()) return R.string.download_waiting_retry;
        switch (downloader.getStatus()) {
            case DOWNLOADING: return R.string.start_download;
            case PAUSED: return R.string.cover_download_paused;
            case FAILED: return R.string.download_failed;
            default: return R.string.cover_download_queued;
        }
    }

    static String taskDetail(Context context, GalleryDownloaderV2 downloader) {
        if (downloader.isWaitingForRetry()) return retryDetail(context, downloader);
        if (downloader.getStatus() == GalleryDownloaderV2.Status.DOWNLOADING)
            return downloader.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP
                ? context.getString(downloader.getArchivePhaseLabelResource())
                : context.getString(R.string.cover_download_running, downloader.getPercentage());
        if (downloader.getStatus() == GalleryDownloaderV2.Status.FAILED)
            return context.getString(failureMessage(downloader));
        return context.getString(taskLabel(downloader));
    }

    static String retryDetail(Context context, GalleryDownloaderV2 downloader) {
        long wait = downloader.getRetryWaitMillis();
        long now = System.currentTimeMillis();
        if (wait <= 0 || wait >= Long.MAX_VALUE - now)
            return context.getString(R.string.download_waiting_retry);
        String time = DateUtils.formatDateTime(context, now + wait,
            DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME);
        return context.getString(R.string.download_waiting_retry_until, time);
    }

    static boolean canSwitchToPages(GalleryDownloaderV2 downloader) {
        return downloader.getStatus() == GalleryDownloaderV2.Status.FAILED
            && downloader.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP
            && downloader.getFailure() == DownloadFailure.AUTHENTICATION;
    }

    static int failureMessage(GalleryDownloaderV2 downloader) {
        if (downloader.isArchiveCancellationPending()) return R.string.download_cleanup_failed;
        if (downloader.hasUnrepresentableRetry()) return R.string.download_error_retry_unrepresentable;
        if (canSwitchToPages(downloader)) return R.string.download_zip_account_error;
        switch (downloader.getFailure()) {
            case ARCHIVE_OUTCOME_UNKNOWN: return R.string.download_error_archive_outcome_unknown;
            case AUTHENTICATION: return R.string.download_error_authentication;
            case RATE_LIMIT: return R.string.download_error_rate_limit;
            case STORAGE: return R.string.download_error_storage;
            case ARCHIVE_PUBLICATION_CONFLICT: return R.string.download_error_archive_conflict;
            case NOT_FOUND: return R.string.download_error_not_found;
            case INVALID_DATA: return R.string.download_error_invalid_data;
            default: return R.string.download_error_network;
        }
    }

    private static void action(ContextActionSheet dialog, int label, Runnable callback) {
        action(dialog, label, true, callback);
    }

    private static void action(ContextActionSheet dialog, int label, boolean dismiss, Runnable callback) {
        dialog.action(label, () -> {
            if (dismiss) dialog.dismiss();
            callback.run();
        });
    }
}
