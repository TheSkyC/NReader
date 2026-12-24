// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.ApiRateLimiter;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.files.GalleryMetadataWriter;
import com.theskyc.nreader.files.PageFile;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import java.io.File;
import java.io.StringWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.Call;

public class GalleryDownloaderV2 {
    private static final int MAX_ARCHIVE_429_RETRIES = 1;
    // Keep aligned with archive_operation.window_seconds in api-rate-policy.json.
    private static final long ARCHIVE_429_FALLBACK_MILLIS = TimeUnit.MINUTES.toMillis(5);
    public static final String DUPLICATE_EXTENSION = ".DUP";
    public static final Pattern ID_FILE = Pattern.compile("^\\.\\d{1,6}$");
    private final Context context;
    private final int id;
    private final CopyOnWriteArraySet<DownloadObserver> observers = new CopyOnWriteArraySet<>();
    private final List<PageContainer> urls = new ArrayList<>();
    private volatile Status status = Status.NOT_STARTED;
    private volatile DownloadFailure failure = DownloadFailure.NONE;
    private volatile Call activeCall;
    private volatile InspectorV3 activeInspector;
    private final Object lifecycleLock = new Object();
    private static final ExecutorService cleanupExecutor = Executors.newSingleThreadExecutor();
    private boolean working;
    private boolean deleteOnCancel;
    private boolean cancelCleanupComplete;
    private DeferredDownloadCleanup.Lease deferredCleanup;
    private boolean deferredCleanupScheduled;
    private final List<Runnable> cancelCleanupCallbacks = new ArrayList<>();
    private final List<java.util.function.Consumer<Boolean>> cancellationObservers = new ArrayList<>();
    private boolean restartRequested;
    private String retryAfter;
    private long retryAfterMillis;
    private String title;
    private String pathTitle;
    private Uri thumbnail;
    private int start = -1, end = -1;
    private Gallery gallery;
    private volatile File folder;
    private boolean initialized = false;
    private final long taskGeneration = DownloadTaskStore.generation();
    private String taskId = java.util.UUID.randomUUID().toString().replace("-", "");
    private boolean persistenceEnabled;
    private String metadata;
    private long queueOrder = System.currentTimeMillis();
    private int metadataAttempts;
    private int archive429Retries;
    private int retryPage = -1;
    private int pageAttempts;
    private boolean metadataAttemptInFlight;
    private boolean pageAttemptInFlight;
    private boolean captureCanceledRetry;
    private volatile long retryAt;
    private volatile long retryElapsedUntil;
    private long retryDuration;
    private long retryElapsedStart;
    private long retryRecordedDeadline;
    private int retryBoot = -1;
    private String retryInstallation;
    private boolean retryClockVerified;
    private boolean restoredStateChanged;
    private boolean archiveResumeBlocked;
    private volatile boolean archiveCancellationPending;
    private boolean yieldedForFairness;
    private long revision;
    private File repairFolder;
    private List<Integer> repairPages;
    private com.theskyc.nreader.files.DownloadRepairTarget repairTarget;

    void setRepairTarget(com.theskyc.nreader.files.DownloadRepairTarget target) { repairTarget = target; }
    boolean isRepairTargetCurrent() { return repairTarget == null || repairTarget.isCurrent(); }
    private DownloadMode downloadMode = DownloadMode.PAGES;
    private ArchivePhase archivePhase = ArchivePhase.NONE;
    private String archiveStaging;
    private boolean archiveReplaced;
    private String archiveAttemptId;
    private int archiveVerifiedPages;
    private int archiveTotalPages;

    public GalleryDownloaderV2(Context context, @Nullable String title, @Nullable Uri thumbnail, int id) {
        this.context = context.getApplicationContext();
        this.id = id;
        this.thumbnail = thumbnail;
        this.title = title == null ? context.getString(R.string.download_gallery) : title;
        this.pathTitle = Gallery.getPathTitle(this.title, context.getString(R.string.download_gallery));
    }

    public GalleryDownloaderV2(Context context, Gallery gallery, int start, int end) {
        this(context, gallery.getTitle(), gallery.getCover(), gallery.getId());
        this.start = start;
        this.end = end;
        setGallery(gallery);
    }

    private static File findFolder(File downloadfolder, String pathTitle, int id) {
        File folder = new File(downloadfolder, pathTitle);
        if (usableFolder(folder, id)) return folder;
        int i = 1;
        do {
            folder = new File(downloadfolder, pathTitle + DUPLICATE_EXTENSION + (i++));
        } while (!usableFolder(folder, id));
        return folder;
    }

    private static boolean usableFolder(File file, int id) {
        if (!file.exists()) return true;//folder not exists
        if (new File(file, "." + id).exists()) return true;//same id
        File[] files = file.listFiles((dir, name) -> ID_FILE.matcher(name).matches());
        if (files != null && files.length > 0) return false;//has id but not equal
        LocalGallery localGallery = new LocalGallery(file);//read id from metadata
        return localGallery.getId() == id;
    }

    public boolean hasData() {
        return gallery != null;
    }

    public void removeObserver(DownloadObserver observer) {
        observers.remove(observer);
    }

    public File getFolder() {
        return folder;
    }

    public void configureRepair(File folder, List<Integer> pages) {
        synchronized (lifecycleLock) {
            if (folder == null || pages == null || pages.isEmpty()) throw new IllegalArgumentException("Invalid repair target");
            repairFolder = folder;
            repairPages = new ArrayList<>(pages);
        }
    }

    public boolean isRepairTask() { return repairFolder != null && repairPages != null; }

    public enum DownloadMode { PAGES, ARCHIVE_ZIP }

    public enum ArchivePhase {
        NONE, QUEUED, WAITING_QUOTA, REQUESTING_ARCHIVE, TRANSFERRING,
        VALIDATING, PUBLISHING, FINISHED, PAUSED, FAILED, CANCELED,
        REQUEST_OUTCOME_UNKNOWN
    }

    public void configureArchiveDownload() {
        synchronized (lifecycleLock) {
            if (gallery == null || isRepairTask() || !gallery.isValid()
                || gallery.getGalleryData().isIncomplete() || gallery.getPageCount() <= 0
                || gallery.getPageCount() != gallery.getGalleryData().getPages().size())
                throw new IllegalStateException("Archive download requires a complete gallery");
            if (status != Status.NOT_STARTED) throw new IllegalStateException("Archive download can only be configured before starting");
            downloadMode = DownloadMode.ARCHIVE_ZIP;
            archivePhase = ArchivePhase.QUEUED;
            archiveStaging = java.util.UUID.randomUUID().toString().replace("-", "");
            archiveVerifiedPages = 0;
            archiveTotalPages = gallery.getPageCount();
            metadata = serializeMetadata(true);
        }
    }

    public DownloadMode getDownloadMode() { return downloadMode; }

    public ArchivePhase getArchivePhase() { return archivePhase; }

    public boolean canRetry() { return !archiveResumeBlocked && !archiveCancellationPending; }

    public boolean isArchiveCancellationPending() { return archiveCancellationPending; }

    public boolean canStop() { return status != Status.CANCELED && status != Status.FINISHED; }

    public boolean canRetryArchiveResume() {
        synchronized (lifecycleLock) {
            return !archiveCancellationPending && archiveResumeBlocked && downloadMode == DownloadMode.ARCHIVE_ZIP
                && status == Status.FAILED && failure == DownloadFailure.INVALID_DATA
                && (archivePhase == ArchivePhase.TRANSFERRING
                    || archivePhase == ArchivePhase.VALIDATING)
                && archiveAttemptId != null && archiveStaging != null;
        }
    }

    public int getArchivePhaseLabelResource() {
        switch (archivePhase) {
            case REQUESTING_ARCHIVE: return R.string.cover_archive_requesting;
            case TRANSFERRING: return R.string.cover_archive_transferring;
            case VALIDATING: return R.string.cover_archive_validating;
            case PUBLISHING: return R.string.cover_archive_publishing;
            default: return R.string.cover_download_queued;
        }
    }

    @Nullable public String getArchiveStaging() { return archiveStaging; }

    public int getArchiveVerifiedPages() { return archiveVerifiedPages; }

    public int getArchiveTotalPages() { return archiveTotalPages; }

    public File getRepairFolder() { return repairFolder; }

    public List<Integer> getRepairPages() {
        return repairPages == null ? null : new ArrayList<>(repairPages);
    }

    public Gallery getGallery() {
        return gallery;
    }

    private void setGallery(Gallery gallery) {
        synchronized (lifecycleLock) {
            this.gallery = gallery;
            title = gallery.getTitle();
            pathTitle = gallery.getPathTitle();
            thumbnail = gallery.getThumbnail();
            if (start == -1) start = 0;
            if (end == -1) end = gallery.getPageCount() - 1;
            start = Math.max(0, Math.min(start, gallery.getPageCount() - 1));
            end = Math.max(start, Math.min(end, gallery.getPageCount() - 1));
            metadata = serializeMetadata(downloadMode == DownloadMode.ARCHIVE_ZIP);
            if (working) {
                metadataAttempts = 0;
                metadataAttemptInFlight = false;
                persist();
            }
        }
    }

    private String serializeMetadata(boolean archiveSnapshot) {
        StringWriter writer = new StringWriter();
        try {
            if (archiveSnapshot) gallery.archiveJsonWrite(writer);
            else gallery.jsonWrite(writer);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Unable to serialize download metadata", exception);
        }
        return writer.toString();
    }

    void persist() {
        synchronized (lifecycleLock) {
            if (!persistenceEnabled) return;
            if (status == Status.CANCELED || status == Status.FINISHED) {
                return;
            }
            ContentValues values = snapshot();
            if (downloadMode == DownloadMode.ARCHIVE_ZIP
                && archivePhase != ArchivePhase.NONE && archivePhase != ArchivePhase.QUEUED) {
                final ArchivePhase savedPhase = archivePhase;
                final String savedAttempt = archiveAttemptId;
                final String savedStatus = values.getAsString("state");
                final String savedFailure = values.getAsString("failure");
                DownloadTaskStore.execute(() -> {
                    try {
                        boolean saved;
                        if (archivePhaseNeedsAttempt(savedPhase)) {
                            String binding = savedAttempt == null ? null
                                : DownloadTaskStore.archiveAttemptBinding(taskGeneration, id, taskId, savedAttempt);
                            saved = DownloadTaskStore.updateArchiveTaskStatus(taskGeneration, id,
                                taskId, savedAttempt, binding, savedStatus, savedFailure, savedPhase.name(),
                                savedPhase == ArchivePhase.REQUEST_OUTCOME_UNKNOWN ? "UNKNOWN" : "REQUESTING");
                        } else {
                            saved = DownloadTaskStore.saveNow(taskGeneration, values);
                        }
                        if (!saved) persistenceFailed(new IllegalStateException("Unable to save archive task state"));
                    } catch (RuntimeException exception) {
                        persistenceFailed(exception);
                    }
                });
                return;
            }
            DownloadTaskStore.execute(() -> {
                try {
                    DownloadTaskStore.saveNow(taskGeneration, values);
                } catch (RuntimeException exception) {
                    persistenceFailed(exception);
                }
            });
        }
    }

    void enablePersistence() {
        persistenceEnabled = true;
    }

    boolean persistNow() {
        if (!persistenceEnabled) return true;
        try {
            if (downloadMode == DownloadMode.ARCHIVE_ZIP && archivePhase == ArchivePhase.QUEUED
                && status == Status.DOWNLOADING && archiveAttemptId != null
                && DownloadTaskStore.isArchiveOutcomeUnknown(taskGeneration, id, taskId)) {
                String binding = DownloadTaskStore.archiveAttemptBinding(taskGeneration, id, taskId, archiveAttemptId);
                return DownloadTaskStore.updateArchiveTaskStatus(taskGeneration, id, taskId, archiveAttemptId,
                    binding, status.name(), failure.name(), archivePhase.name(), "UNKNOWN");
            }
            if (downloadMode == DownloadMode.ARCHIVE_ZIP
                && archivePhase != ArchivePhase.NONE && archivePhase != ArchivePhase.QUEUED
                && archivePhase != ArchivePhase.WAITING_QUOTA && archivePhase != ArchivePhase.FAILED
                && archivePhase != ArchivePhase.PAUSED) {
                String binding = archiveAttemptId == null ? null
                    : DownloadTaskStore.archiveAttemptBinding(taskGeneration, id, taskId, archiveAttemptId);
                return DownloadTaskStore.updateArchiveTaskStatus(taskGeneration, id, taskId,
                    archiveAttemptId, binding, status.name(), failure.name(), archivePhase.name(),
                    archivePhase == ArchivePhase.REQUEST_OUTCOME_UNKNOWN ? "UNKNOWN" : "REQUESTING");
            }
            return DownloadTaskStore.saveNow(taskGeneration, snapshot());
        } catch (RuntimeException exception) {
            persistenceFailed(exception);
            return false;
        }
    }

    boolean createNow() {
        if (!persistenceEnabled) return true;
        try {
            ContentValues values = snapshot();
            if (!DownloadTaskStore.createNow(taskGeneration, values)) return false;
            if ("UNKNOWN".equals(values.getAsString("archive_state"))) {
                archiveAttemptId = values.getAsString("archive_attempt_id");
                archivePhase = ArchivePhase.REQUEST_OUTCOME_UNKNOWN;
                status = Status.FAILED;
                failure = DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN;
            }
            return true;
        } catch (DownloadTaskStore.QueueFullException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            persistenceFailed(exception);
            return false;
        }
    }

    private void persistenceFailed(RuntimeException exception) {
        synchronized (lifecycleLock) {
            if (status == Status.FINISHED || status == Status.CANCELED) return;
            status = Status.FAILED;
            failure = DownloadFailure.STORAGE;
            cancelRequests();
        }
        LogUtility.e("Unable to save download task state", exception);
        onPause();
    }

    public ContentValues snapshot() {
        synchronized (lifecycleLock) {
            ContentValues values = new ContentValues();
            values.put("id_gallery", id);
            values.put("task_id", taskId);
            values.put("range_start", start);
            values.put("range_end", end);
            values.put("title", title);
            values.put("thumbnail", thumbnail == null ? null : thumbnail.toString());
            values.put("metadata", metadata);
            values.put("target_path", repairFolder == null ? null : repairFolder.getAbsolutePath());
            values.put("repair_pages", repairPages == null ? null : android.text.TextUtils.join(",", repairPages));
            values.put("state", status.name());
            values.put("failure", failure.name());
            values.put("queue_order", queueOrder);
            values.put("revision", ++revision);
            values.put("metadata_attempts", metadataAttempts);
            values.put("page_number", retryPage);
            values.put("page_attempts", pageAttempts);
            values.put("attempt_in_flight", metadataAttemptInFlight ? 1 : pageAttemptInFlight ? 2 : 0);
            values.put("download_mode", downloadMode.name());
            values.put("archive_phase", archivePhase.name());
            values.put("archive_429_retries", archive429Retries);
            values.put("archive_staging", archiveStaging);
            values.put("archive_verified_pages", archiveVerifiedPages);
            values.put("archive_total_pages", archiveTotalPages);
            values.put("retry_at", retryAt);
            values.put("retry_duration", retryDuration);
            values.put("retry_elapsed_start", retryElapsedStart);
            values.put("retry_elapsed_deadline", retryRecordedDeadline);
            values.put("retry_boot", retryBoot);
            values.put("retry_installation", retryInstallation);
            return values;
        }
    }

    static GalleryDownloaderV2 restore(Context context, Cursor cursor) {
        int id = cursor.getInt(cursor.getColumnIndexOrThrow("id_gallery"));
        String title = cursor.getString(cursor.getColumnIndexOrThrow("title"));
        String thumbnail = cursor.getString(cursor.getColumnIndexOrThrow("thumbnail"));
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(context, title, thumbnail == null ? null : Uri.parse(thumbnail), id);
        downloader.taskId = cursor.getString(cursor.getColumnIndexOrThrow("task_id"));
        downloader.start = cursor.getInt(cursor.getColumnIndexOrThrow("range_start"));
        downloader.end = cursor.getInt(cursor.getColumnIndexOrThrow("range_end"));
        int modeColumn = cursor.getColumnIndex("download_mode");
        if (modeColumn >= 0) downloader.downloadMode = DownloadMode.valueOf(cursor.getString(modeColumn));
        int phaseColumn = cursor.getColumnIndex("archive_phase");
        if (phaseColumn >= 0) downloader.archivePhase = ArchivePhase.valueOf(cursor.getString(phaseColumn));
        boolean archivePublicationRecovery = downloader.downloadMode == DownloadMode.ARCHIVE_ZIP
            && (downloader.archivePhase == ArchivePhase.TRANSFERRING
                || downloader.archivePhase == ArchivePhase.VALIDATING
                || downloader.archivePhase == ArchivePhase.PUBLISHING);
        String json = cursor.getString(cursor.getColumnIndexOrThrow("metadata"));
        Gallery saved;
        if (json == null) {
            saved = archivePublicationRecovery ? null : Queries.GalleryTable.galleryFromId(context, id);
        } else {
            try {
                saved = new Gallery(context, json, null, false);
            } catch (IOException | RuntimeException exception) {
                if (!archivePublicationRecovery)
                    LogUtility.w("Saved download metadata is invalid for gallery " + id + "; fetching fresh metadata");
                else LogUtility.w("Saved archive metadata is invalid for gallery " + id
                    + "; preserving the task without resuming publication");
                saved = null;
            }
        }
        boolean savedGalleryUsable = saved != null && saved.isValid() && saved.getId() == id
            && saved.getPageCount() > 0 && saved.getPageCount() == saved.getGalleryData().getPages().size();
        if (savedGalleryUsable)
            downloader.setGallery(saved);
        boolean invalidArchiveResume = archivePublicationRecovery && !savedGalleryUsable;
        if (invalidArchiveResume)
            LogUtility.w("Saved archive metadata is unavailable for gallery " + id
                + "; preserving the task without resuming publication");
        // Gallery.jsonWrite intentionally omits page URLs. Keep the task ID-only when
        // that compact metadata cannot resume page creation; the normal metadata fetch
        // will repopulate the full Gallery before downloading.
        Status savedStatus = Status.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("state")));
        downloader.status = savedStatus == Status.DOWNLOADING ? Status.NOT_STARTED : savedStatus;
        downloader.failure = DownloadFailure.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("failure")));
        downloader.queueOrder = cursor.getLong(cursor.getColumnIndexOrThrow("queue_order"));
        int revisionColumn = cursor.getColumnIndex("revision");
        downloader.revision = revisionColumn < 0 ? 0 : cursor.getLong(revisionColumn);
        int targetColumn = cursor.getColumnIndex("target_path");
        int pagesColumn = cursor.getColumnIndex("repair_pages");
        if (targetColumn >= 0 && !cursor.isNull(targetColumn)) {
            File target = new File(cursor.getString(targetColumn));
            String encodedPages = pagesColumn >= 0 && !cursor.isNull(pagesColumn) ? cursor.getString(pagesColumn) : null;
            List<Integer> pages = new ArrayList<>();
            if (encodedPages != null && !encodedPages.isEmpty()) {
                for (String value : encodedPages.split(",")) pages.add(Integer.parseInt(value));
            }
            downloader.configureRepair(target, pages);
        }
        downloader.metadataAttempts = cursor.getInt(cursor.getColumnIndexOrThrow("metadata_attempts"));
        downloader.retryPage = cursor.getInt(cursor.getColumnIndexOrThrow("page_number"));
        downloader.pageAttempts = cursor.getInt(cursor.getColumnIndexOrThrow("page_attempts"));
        int archiveRetryColumn = cursor.getColumnIndex("archive_429_retries");
        if (archiveRetryColumn >= 0) downloader.archive429Retries = cursor.getInt(archiveRetryColumn);
        int archiveAttemptColumn = cursor.getColumnIndex("archive_attempt_id");
        if (archiveAttemptColumn >= 0 && !cursor.isNull(archiveAttemptColumn))
            downloader.archiveAttemptId = cursor.getString(archiveAttemptColumn);
        int stagingColumn = cursor.getColumnIndex("archive_staging");
        if (stagingColumn >= 0) downloader.archiveStaging = cursor.isNull(stagingColumn) ? null : cursor.getString(stagingColumn);
        int verifiedColumn = cursor.getColumnIndex("archive_verified_pages");
        if (verifiedColumn >= 0) downloader.archiveVerifiedPages = cursor.getInt(verifiedColumn);
        int totalColumn = cursor.getColumnIndex("archive_total_pages");
        if (totalColumn >= 0) downloader.archiveTotalPages = cursor.getInt(totalColumn);
        if (downloader.downloadMode == DownloadMode.ARCHIVE_ZIP
            && DownloadTaskStore.isArchiveOutcomeUnknown(downloader.taskGeneration, id, downloader.taskId)) {
            downloader.archivePhase = ArchivePhase.REQUEST_OUTCOME_UNKNOWN;
            downloader.status = Status.FAILED;
            downloader.failure = DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN;
            downloader.restoredStateChanged = true;
        }
        if (invalidArchiveResume) {
            downloader.status = Status.FAILED;
            downloader.failure = DownloadFailure.INVALID_DATA;
            downloader.archiveResumeBlocked = true;
            downloader.restoredStateChanged = true;
        }
        int inFlight = cursor.getInt(cursor.getColumnIndexOrThrow("attempt_in_flight"));
        if (inFlight == 1) {
            if (downloader.metadataAttempts > 0) downloader.metadataAttempts--;
            downloader.restoredStateChanged = true;
        } else if (inFlight == 2) {
            if (downloader.pageAttempts > 0) downloader.pageAttempts--;
            downloader.restoredStateChanged = true;
        }
        downloader.retryAt = cursor.getLong(cursor.getColumnIndexOrThrow("retry_at"));
        downloader.retryDuration = cursor.getLong(cursor.getColumnIndexOrThrow("retry_duration"));
        downloader.retryElapsedStart = cursor.getLong(cursor.getColumnIndexOrThrow("retry_elapsed_start"));
        downloader.retryRecordedDeadline = cursor.getLong(cursor.getColumnIndexOrThrow("retry_elapsed_deadline"));
        downloader.retryBoot = cursor.getInt(cursor.getColumnIndexOrThrow("retry_boot"));
        downloader.retryInstallation = cursor.getString(cursor.getColumnIndexOrThrow("retry_installation"));
        if (downloader.hasUnrepresentableRetry()) downloader.status = Status.FAILED;
        long elapsed = android.os.SystemClock.elapsedRealtime();
        downloader.retryElapsedUntil = saturatedAdd(elapsed, remaining(downloader.retryAt, System.currentTimeMillis()));
        if (downloader.retryAt > 0 && !downloader.hasUnrepresentableRetry()) {
            RetryClockIdentity.Identity identity = RetryClockIdentity.read(context);
            RetryClock.Recovery recovery = identity == null ? null : RetryClock.recover(downloader.retryDuration,
                downloader.retryElapsedStart, downloader.retryRecordedDeadline, downloader.retryBoot,
                downloader.retryInstallation, elapsed, identity.boot, identity.installation);
            if (recovery != null) {
                downloader.retryElapsedStart = recovery.startedAt;
                downloader.retryRecordedDeadline = recovery.deadline;
                downloader.retryElapsedUntil = recovery.deadline;
                downloader.retryBoot = identity.boot;
                downloader.retryInstallation = identity.installation;
                downloader.retryClockVerified = true;
                downloader.restoredStateChanged |= recovery.rebased;
                downloader.retryAt = saturatedAdd(System.currentTimeMillis(), remaining(recovery.deadline, elapsed));
            } else {
                downloader.retryAt = Long.MAX_VALUE;
                downloader.retryElapsedUntil = Long.MAX_VALUE;
                downloader.status = Status.FAILED;
                downloader.restoredStateChanged = true;
            }
        }
        int canceledColumn = cursor.getColumnIndex("archive_cancel_requested");
        if (canceledColumn >= 0 && cursor.getInt(canceledColumn) != 0) {
            downloader.archiveCancellationPending = true;
            downloader.status = Status.CANCELED;
        }
        downloader.enablePersistence();
        return downloader;
    }

    public boolean persistRestoredState() {
        if (archiveCancellationPending || !restoredStateChanged) return true;
        if (!persistNow()) return false;
        restoredStateChanged = false;
        return true;
    }

    public void recoverArchiveCancellation() {
        if (archiveCancellationPending) cleanupExecutor.execute(this::cleanupCanceled);
    }

    void prioritize() {
        synchronized (lifecycleLock) {
            queueOrder = -System.currentTimeMillis();
            persist();
        }
    }

    boolean moveToQueueTail() {
        synchronized (lifecycleLock) {
            long nextOrder = DownloadTaskStore.moveToQueueEnd(taskGeneration, id, taskId);
            if (nextOrder < 0) return false;
            queueOrder = nextOrder;
            return true;
        }
    }

    void abandon() {
        synchronized (lifecycleLock) {
            status = Status.PAUSED;
            restartRequested = false;
            cancelRequests();
        }
    }

    private int getTotalPage() {
        return Math.max(1, end - start + 1);
    }

    public int getPercentage() {
        if (downloadMode == DownloadMode.ARCHIVE_ZIP)
            return archiveTotalPages <= 0 ? 0 : Math.min(100, archiveVerifiedPages * 100 / archiveTotalPages);
        if (gallery == null || !initialized) return 0;
        return ((getTotalPage() - urls.size()) * 100) / getTotalPage();
    }

    private void onStart() {
        com.theskyc.nreader.async.database.GalleryStateRepository.invalidateLocalFiles();
        for (DownloadObserver observer : observers) observer.triggerStartDownload(this);
    }

    private void onEnd() {
        boolean removed;
        synchronized (DownloadQueue.class) {
            synchronized (lifecycleLock) {
                if (!isRunning()) return;
                removed = !persistenceEnabled || DownloadTaskStore.removeNow(taskGeneration, id, taskId);
                if (removed) {
                    status = Status.FINISHED;
                    DownloadQueue.remove(this, false);
                } else {
                    status = Status.FAILED;
                    failure = DownloadFailure.STORAGE;
                    persist();
                }
            }
        }
        if (!removed) {
            onPause();
            return;
        }
        com.theskyc.nreader.async.database.GalleryStateRepository.invalidateLocalFiles();
        for (DownloadObserver observer : observers) observer.triggerEndDownload(this);
    }

    private void onUpdate() {
        if (downloadMode == DownloadMode.ARCHIVE_ZIP) {
            for (DownloadObserver observer : observers)
                observer.triggerUpdateProgress(this, archiveVerifiedPages, Math.max(1, archiveTotalPages));
            return;
        }
        int total = getTotalPage();
        int reach = total - urls.size();
        for (DownloadObserver observer : observers)
            observer.triggerUpdateProgress(this, reach, total);
    }

    private void onCancel() {
        com.theskyc.nreader.async.database.GalleryStateRepository.invalidateLocalFiles();
        for (DownloadObserver observer : observers) observer.triggerCancelDownload(this);
    }

    private void onPause() {
        com.theskyc.nreader.async.database.GalleryStateRepository.invalidateLocalFiles();
        for (DownloadObserver observer : observers) observer.triggerPauseDownload(this);
    }

    public LocalGallery localGallery() {
        if ((status != Status.FINISHED && status != Status.CANCELED) || folder == null || !folder.isDirectory()) return null;
        return new LocalGallery(folder);
    }

    public String getTitle() {
        return title;
    }

    public void addObserver(DownloadObserver observer) {
        if (observer == null) return;
        observers.add(observer);
    }

    public int getId() {
        return id;
    }

    Context getApplicationContext() {
        return context;
    }

    public int getStart() {
        return start;
    }

    public int getEnd() {
        return end;
    }

    boolean coversRequest(GalleryDownloaderV2 request) {
        if (status == Status.CANCELED || status == Status.FINISHED) return false;
        if (downloadMode != request.downloadMode) return false;
        if (!Objects.equals(repairFolder, request.repairFolder) || !Objects.equals(repairPages, request.repairPages)) return false;
        int requestedStart = Math.max(0, request.start);
        int requestedEnd = request.end >= 0 ? request.end
            : gallery == null ? Integer.MAX_VALUE : gallery.getPageCount() - 1;
        return Math.max(0, start) <= requestedStart && (end < 0 || end >= requestedEnd);
    }

    boolean replaceRejectedArchiveWith(GalleryDownloaderV2 pages) {
        synchronized (lifecycleLock) {
            if (status != Status.FAILED || downloadMode != DownloadMode.ARCHIVE_ZIP
                || failure != DownloadFailure.AUTHENTICATION) return false;
            pages.queueOrder = queueOrder;
            if (!DownloadTaskStore.replaceRejectedArchive(taskGeneration, taskId, pages.snapshot())) return false;
            pages.enablePersistence();
            archiveReplaced = true;
            status = Status.CANCELED;
            restartRequested = false;
            persistenceEnabled = false;
            cancelRequests();
            return true;
        }
    }

    void onArchiveReplaced() {
        if (archiveStaging != null) {
            try {
                ArchiveTransferClient.discardStaging(Global.DOWNLOADFOLDER, archiveStaging);
            } catch (IOException exception) {
                LogUtility.w("Unable to discard replaced archive staging for gallery " + id);
            }
        }
        onCancel();
    }

    @NonNull
    public String getPathTitle() {
        return pathTitle;
    }

    @NonNull
    public String getTruePathTitle() {
        return title;
    }

    /**
     * @return true if the download has been completed, false otherwise
     */
    public boolean downloadGalleryData() {
        if (this.gallery != null) return true;
        while (metadataAttempts < DownloadRetryPolicy.MAX_ATTEMPTS && isRunning()) {
            synchronized (lifecycleLock) {
                if (!isRunning()) return false;
                metadataAttempts++;
                metadataAttemptInFlight = true;
            }
            if (!persistNow()) return false;
            InspectorV3 inspector = InspectorV3.galleryInspector(context, id, null);
            inspector.trackNetworkExchanges();
            retryAfter = null;
            retryAfterMillis = 0;
            synchronized (lifecycleLock) {
                if (!isRunning()) return false;
                activeInspector = inspector;
            }
            try {
                if (inspector.createDocument()) {
                    inspector.parseDocument();
                    if (inspector.getGalleries() != null && !inspector.getGalleries().isEmpty()) {
                        Gallery result = (Gallery) inspector.getGalleries().get(0);
                        if (result.isValid() && result.getPageCount() > 0 && isRunning()) {
                            setGallery(result);
                            return true;
                        }
                    }
                    failure = DownloadFailure.INVALID_DATA;
                } else {
                    failure = DownloadFailure.fromHttpCode(inspector.getResponseCode());
                    retryAfter = inspector.getRetryAfter();
                }
            } catch (IOException exception) {
                if (exception instanceof ApiRateLimitException) {
                    failure = DownloadFailure.RATE_LIMIT;
                    ApiRateLimitException limited = (ApiRateLimitException) exception;
                    retryAfterMillis = Math.max(0, limited.getRetryAfterMillis());
                    if (limited.isLocal() && !inspector.hasStartedNetworkExchange()) {
                        synchronized (lifecycleLock) {
                            if (metadataAttemptInFlight && metadataAttempts > 0) metadataAttempts--;
                            metadataAttemptInFlight = false;
                        }
                    }
                } else {
                    failure = inspector.getResponseCode() == 429 ? DownloadFailure.RATE_LIMIT : DownloadFailure.NETWORK;
                    if (inspector.getResponseCode() == 429) retryAfter = inspector.getRetryAfter();
                }
                LogUtility.w("Download metadata request failed for gallery " + id);
            } catch (Exception exception) {
                failure = DownloadFailure.INVALID_DATA;
                LogUtility.w("Download metadata is invalid for gallery " + id);
            } finally {
                activeInspector = null;
            }
            if (!retryAfterFailure(metadataAttempts)) break;
        }
        fail();
        return false;
    }

    public Uri getThumbnail() {
        return thumbnail;
    }

    public boolean canBeFetched() {
        return status == Status.NOT_STARTED && retryWaitMillis() == 0;
    }

    public boolean isWaitingForRetry() {
        return status == Status.NOT_STARTED && retryWaitMillis() > 0;
    }

    public boolean hasUnrepresentableRetry() {
        return retryAt == Long.MAX_VALUE;
    }

    boolean requireManualRetry() {
        synchronized (lifecycleLock) {
            if (status != Status.NOT_STARTED || !isWaitingForRetry()) return false;
            status = Status.FAILED;
            if (!persistNow()) {
                status = Status.NOT_STARTED;
                return false;
            }
        }
        onPause();
        return true;
    }

    boolean persistRetryWait() {
        synchronized (lifecycleLock) {
            return !isWaitingForRetry() || persistNow();
        }
    }

    long retryWaitMillis() {
        if (retryClockVerified) return remaining(retryElapsedUntil, android.os.SystemClock.elapsedRealtime());
        return Math.max(remaining(retryAt, System.currentTimeMillis()),
            remaining(retryElapsedUntil, android.os.SystemClock.elapsedRealtime()));
    }

    public long getRetryWaitMillis() {
        return retryWaitMillis();
    }

    private static long remaining(long deadline, long now) {
        if (deadline <= now) return 0;
        long difference = deadline - now;
        return difference < 0 ? Long.MAX_VALUE : difference;
    }

    private static long saturatedAdd(long time, long delay) {
        return time > Long.MAX_VALUE - delay ? Long.MAX_VALUE : time + delay;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        if (status == Status.CANCELED) {
            cancel(true);
            return;
        }
        synchronized (lifecycleLock) {
            if (this.status == Status.CANCELED || this.status == Status.FINISHED) return;
            this.status = status;
            if (status == Status.PAUSED) {
                restartRequested = false;
                cancelRequests();
            }
            persist();
        }
        if (status == Status.PAUSED) {
            onPause();
        }
    }

    public boolean pauseIfRunning() {
        synchronized (lifecycleLock) {
            if (status != Status.DOWNLOADING && !isWaitingForRetry()) return status == Status.PAUSED;
            status = Status.PAUSED;
            restartRequested = false;
            cancelRequests();
            persist();
        }
        onPause();
        return true;
    }

    void requeueIfRunning() {
        synchronized (lifecycleLock) {
            if (status != Status.DOWNLOADING) return;
            status = Status.NOT_STARTED;
            restartRequested = false;
            if (metadataAttemptInFlight && metadataAttempts > 0) metadataAttempts--;
            if (pageAttemptInFlight && pageAttempts > 0) pageAttempts--;
            metadataAttemptInFlight = false;
            pageAttemptInFlight = false;
            cancelRequests();
            persist();
        }
        onPause();
    }

    public DownloadFailure getFailure() {
        return failure;
    }

    public void retry() {
        synchronized (lifecycleLock) {
            if (status == Status.CANCELED || status == Status.FINISHED || status == Status.DOWNLOADING
                || status == Status.NOT_STARTED || hasUnrepresentableRetry()
                || failure == DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN || !canRetry()) return;
            if (downloadMode == DownloadMode.ARCHIVE_ZIP
                && (archivePhase == ArchivePhase.REQUESTING_ARCHIVE
                    || archivePhase == ArchivePhase.REQUEST_OUTCOME_UNKNOWN
                    || DownloadTaskStore.hasUnsettledArchiveAttempt(taskGeneration, id, taskId))) return;
            boolean waiting = retryWaitMillis() > 0;
            boolean failed = status == Status.FAILED;
            if (working) restartRequested = true;
            if (!waiting) failure = DownloadFailure.NONE;
            status = Status.NOT_STARTED;
            if (!waiting || failed) {
                metadataAttempts = 0;
                pageAttempts = 0;
                if (downloadMode == DownloadMode.ARCHIVE_ZIP && failed) {
                    archive429Retries = 0;
                    archivePhase = ArchivePhase.QUEUED;
                }
            }
            if (!waiting) {
                retryAt = 0;
                retryElapsedUntil = 0;
            }
            persist();
        }
        onPause();
    }

    public boolean retryArchiveAfterUnknownOutcome() {
        if (archiveCancellationPending || downloadMode != DownloadMode.ARCHIVE_ZIP
            || (status != Status.FAILED && status != Status.PAUSED)
            || archivePhase != ArchivePhase.REQUEST_OUTCOME_UNKNOWN) return false;
        String previousAttempt = DownloadTaskStore.archiveAttemptId(taskGeneration, id, taskId);
        if (previousAttempt == null) return false;
        synchronized (lifecycleLock) {
            if ((status != Status.FAILED && status != Status.PAUSED)
                || archivePhase != ArchivePhase.REQUEST_OUTCOME_UNKNOWN) return false;
            if (!DownloadTaskStore.queueExplicitArchiveRetry(taskGeneration, id, taskId,
                previousAttempt)) return false;
            archiveAttemptId = previousAttempt;
            status = Status.NOT_STARTED;
            failure = DownloadFailure.NONE;
            archivePhase = ArchivePhase.QUEUED;
            if (working) restartRequested = true;
            metadataAttempts = 0;
            pageAttempts = 0;
        }
        onPause();
        return true;
    }

    public boolean retryArchiveAfterInvalidResume() {
        final String previousAttempt;
        final String phase;
        final String staging;
        synchronized (lifecycleLock) {
            if (!canRetryArchiveResume()) return false;
            previousAttempt = archiveAttemptId;
            phase = archivePhase.name();
            staging = archiveStaging;
        }
        try {
            ArchiveTransferClient.discardStaging(Global.DOWNLOADFOLDER, staging);
        } catch (IOException exception) {
            LogUtility.w("Unable to discard invalid archive staging for gallery " + id);
            return false;
        }
        if (!DownloadTaskStore.markInvalidArchiveResumeUnknown(taskGeneration, id, taskId,
            previousAttempt, phase)) return false;
        synchronized (lifecycleLock) {
            if (!archiveResumeBlocked || !previousAttempt.equals(archiveAttemptId)) return false;
            archiveResumeBlocked = false;
            archivePhase = ArchivePhase.REQUEST_OUTCOME_UNKNOWN;
            status = Status.FAILED;
            failure = DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN;
            archiveVerifiedPages = 0;
        }
        return retryArchiveAfterUnknownOutcome();
    }

    public void cancel(boolean deleteFiles) {
        cancel(deleteFiles, null);
    }

    @Nullable
    StoppedDownload stopForUndo() {
        synchronized (lifecycleLock) {
            if (status == Status.FINISHED || status == Status.CANCELED) return null;
            Status previousStatus = status;
            RetryState retryState = stoppedRetryState(previousStatus);
            captureCanceledRetry = true;
            cancel(false);
            StoppedDownload stopped = new StoppedDownload(context, this, taskGeneration,
                deferredCleanup, cleanupExecutor, previousStatus, retryState);
            if (cancelCleanupComplete) stopped.ready(folder);
            else cancelCleanupCallbacks.add(() -> stopped.ready(folder));
            return stopped;
        }
    }

    static final class RetryState {
        private final Status status;
        private final DownloadFailure failure;
        private final int metadataAttempts;
        private final int retryPage;
        private final int pageAttempts;
        private final long retryAt;
        private final long retryElapsedUntil;
        private final long retryDuration;
        private final long retryElapsedStart;
        private final long retryRecordedDeadline;
        private final int retryBoot;
        private final String retryInstallation;
        private final boolean retryClockVerified;
        private final int archive429Retries;

        private RetryState(GalleryDownloaderV2 downloader, Status previousStatus) {
            status = previousStatus;
            failure = downloader.failure;
            metadataAttempts = downloader.metadataAttempts;
            retryPage = downloader.retryPage;
            pageAttempts = downloader.pageAttempts;
            retryAt = downloader.retryAt;
            retryElapsedUntil = downloader.retryElapsedUntil;
            retryDuration = downloader.retryDuration;
            retryElapsedStart = downloader.retryElapsedStart;
            retryRecordedDeadline = downloader.retryRecordedDeadline;
            retryBoot = downloader.retryBoot;
            retryInstallation = downloader.retryInstallation;
            retryClockVerified = downloader.retryClockVerified;
            archive429Retries = downloader.archive429Retries;
        }
    }

    @Nullable
    RetryState stoppedRetryState(Status previousStatus) {
        synchronized (lifecycleLock) {
            return retryWaitMillis() > 0 ? new RetryState(this, previousStatus) : null;
        }
    }

    void restoreRetryState(@Nullable RetryState saved) {
        if (saved == null) return;
        synchronized (lifecycleLock) {
            status = saved.retryAt == Long.MAX_VALUE ? Status.FAILED
                : saved.status == Status.FAILED || saved.status == Status.PAUSED ? saved.status : Status.NOT_STARTED;
            failure = saved.failure;
            metadataAttempts = saved.metadataAttempts;
            retryPage = saved.retryPage;
            pageAttempts = saved.pageAttempts;
            retryAt = saved.retryAt;
            retryElapsedUntil = saved.retryElapsedUntil;
            retryDuration = saved.retryDuration;
            retryElapsedStart = saved.retryElapsedStart;
            retryRecordedDeadline = saved.retryRecordedDeadline;
            retryBoot = saved.retryBoot;
            retryInstallation = saved.retryInstallation;
            retryClockVerified = saved.retryClockVerified;
            archive429Retries = saved.archive429Retries;
            if (downloadMode == DownloadMode.ARCHIVE_ZIP && retryAt > 0) archivePhase = ArchivePhase.WAITING_QUOTA;
        }
    }

    public void cancel(boolean deleteFiles, Runnable afterCleanup) {
        boolean runCallback = false;
        synchronized (lifecycleLock) {
            if (status == Status.FINISHED) return;
            if (afterCleanup != null) {
                DeferredDownloadCleanup.discard(id, deferredCleanup);
                if (cancelCleanupComplete) runCallback = true;
                else cancelCleanupCallbacks.add(afterCleanup);
            }
            if (status != Status.CANCELED) {
                deleteOnCancel = deleteFiles;
                if (!deleteFiles && afterCleanup == null && !isRepairTask()
                    && downloadMode != DownloadMode.ARCHIVE_ZIP)
                    deferredCleanup = DeferredDownloadCleanup.register(id);
                status = Status.CANCELED;
                restartRequested = false;
                cancelRequests();
                if (downloadMode == DownloadMode.ARCHIVE_ZIP) {
                    archiveCancellationPending = true;
                    if (working && persistenceEnabled)
                        DownloadTaskStore.execute(() -> DownloadTaskStore.markArchiveCancellation(taskGeneration, id, taskId));
                }
                persist();
                if (!working) cleanupExecutor.execute(this::cleanupCanceled);
            }
        }
        if (runCallback) afterCleanup.run();
    }

    public void observeCancellation(java.util.function.Consumer<Boolean> observer) {
        boolean completed;
        synchronized (lifecycleLock) {
            completed = cancelCleanupComplete;
            if (!completed && status == Status.CANCELED && !archiveReplaced) {
                cancellationObservers.add(observer);
                return;
            }
        }
        observer.accept(completed);
    }

    private void notifyCancellationObservers(boolean completed) {
        List<java.util.function.Consumer<Boolean>> observers;
        synchronized (lifecycleLock) {
            observers = new ArrayList<>(cancellationObservers);
            cancellationObservers.clear();
        }
        for (java.util.function.Consumer<Boolean> observer : observers) observer.accept(completed);
    }

    private void cancelRequests() {
        Call call = activeCall;
        if (call != null) call.cancel();
        InspectorV3 inspector = activeInspector;
        if (inspector != null) inspector.cancelRequest();
    }

    private void observeArchiveCall(Call call) {
        synchronized (lifecycleLock) {
            if (call == null) {
                activeCall = null;
            } else if (isRunning()) {
                activeCall = call;
            } else {
                call.cancel();
            }
        }
    }

    private void cleanupCanceled() {
        if (taskGeneration != DownloadTaskStore.generation()) {
            notifyCancellationObservers(false);
            return;
        }
        boolean archive = downloadMode == DownloadMode.ARCHIVE_ZIP;
        boolean filesClean = !archive || !persistenceEnabled
            || DownloadTaskStore.markArchiveCancellation(taskGeneration, id, taskId);
        if (archive && filesClean) {
            try {
                if (archiveStaging != null) {
                    if (folder == null)
                        ArchivePublisher.discardIncomplete(id, archiveStaging);
                    ArchiveTransferClient.discardStaging(Global.DOWNLOADFOLDER, archiveStaging);
                }
            } catch (IOException | java.nio.file.DirectoryIteratorException | SecurityException exception) {
                LogUtility.w("Unable to discard canceled archive files for gallery " + id, exception);
                filesClean = false;
            }
        } else if (!archive) {
            if (folder == null) folder = Global.findGalleryFolder(context, id);
            if (deleteOnCancel && !isRepairTask()) filesClean = Global.deleteLocalGallery(folder);
        }
        if (!filesClean || persistenceEnabled && !(archive
            ? DownloadTaskStore.removeCanceledArchive(taskGeneration, id, taskId)
            : DownloadTaskStore.removeNow(taskGeneration, id, taskId))) {
            synchronized (lifecycleLock) {
                status = Status.FAILED;
                failure = DownloadFailure.STORAGE;
                DeferredDownloadCleanup.discard(id, deferredCleanup);
                cancelCleanupCallbacks.clear();
                if (!archive) persist();
            }
            onPause();
            notifyCancellationObservers(false);
            return;
        }
        DownloadQueue.remove(this, false);
        onCancel();
        List<Runnable> callbacks;
        synchronized (lifecycleLock) {
            cancelCleanupComplete = true;
            callbacks = new ArrayList<>(cancelCleanupCallbacks);
            cancelCleanupCallbacks.clear();
        }
        for (Runnable callback : callbacks) callback.run();
        notifyCancellationObservers(true);
    }

    public void deleteLocalFiles() {
        DeferredDownloadCleanup.Lease lease;
        synchronized (lifecycleLock) {
            if (status != Status.CANCELED || isRepairTask()) return;
            if (!cancelCleanupComplete) {
                cancelCleanupCallbacks.add(this::deleteLocalFiles);
                return;
            }
            if (deferredCleanupScheduled) return;
            lease = deferredCleanup;
            deferredCleanupScheduled = true;
        }
        if (lease == null) return;
        cleanupExecutor.execute(() -> DeferredDownloadCleanup.finish(id, lease, () -> {
            if (taskGeneration != DownloadTaskStore.generation()) return;
            if (folder == null) folder = Global.findGalleryFolder(context, id);
            Global.recursiveDelete(folder);
            com.theskyc.nreader.async.database.GalleryStateRepository.invalidateLocalFiles();
        }));
    }

    public void runDownload() {
        runDownload(() -> false);
    }

    void runDownload(BooleanSupplier stopRequested) {
        runDownload(stopRequested, () -> false);
    }

    void runDownload(BooleanSupplier stopRequested, BooleanSupplier yieldRequested) {
        synchronized (lifecycleLock) {
            if (!canBeFetched() || working || stopRequested.getAsBoolean()) return;
            working = true;
            yieldedForFairness = false;
            status = Status.DOWNLOADING;
            retryAt = 0;
            retryElapsedUntil = 0;
            retryDuration = 0;
            retryElapsedStart = 0;
            retryRecordedDeadline = 0;
            retryBoot = -1;
            retryInstallation = null;
            retryClockVerified = false;
        }
        try {
            if (persistNow() && downloadGalleryData() && isRunning()) {
                if (downloadMode == DownloadMode.ARCHIVE_ZIP) downloadArchive(stopRequested);
                else download(yieldRequested);
            }
        } catch (RuntimeException exception) {
            failure = DownloadFailure.STORAGE;
            fail();
            LogUtility.e("Download task failed for gallery " + id + ": "
                + exception.getClass().getSimpleName());
        } finally {
            boolean canceled;
            synchronized (lifecycleLock) {
                working = false;
                metadataAttemptInFlight = false;
                pageAttemptInFlight = false;
                canceled = status == Status.CANCELED && !archiveReplaced;
                if (!canceled && restartRequested) {
                    restartRequested = false;
                    status = Status.NOT_STARTED;
                    if (retryWaitMillis() == 0) {
                        failure = DownloadFailure.NONE;
                        retryAt = 0;
                    }
                    persist();
                }
            }
            if (canceled) cleanupCanceled();
            else if (status == Status.DOWNLOADING) setStatus(Status.PAUSED);
        }
    }

    boolean wasYieldedForFairness() {
        return yieldedForFairness;
    }

    private boolean isRunning() {
        return status == Status.DOWNLOADING && taskGeneration == DownloadTaskStore.generation() && !Thread.currentThread().isInterrupted();
    }

    private void fail() {
        synchronized (lifecycleLock) {
            if (!isRunning()) return;
            status = Status.FAILED;
            if (downloadMode == DownloadMode.ARCHIVE_ZIP) archivePhase =
                failure == DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN
                    ? ArchivePhase.REQUEST_OUTCOME_UNKNOWN : ArchivePhase.FAILED;
            persist();
        }
        onPause();
    }

    private boolean retryAfterFailure(int attempt) {
        boolean notifyPause;
        synchronized (lifecycleLock) {
            boolean running = isRunning();
            boolean stoppedForUndo = status == Status.CANCELED && captureCanceledRetry;
            if (!failure.retryable && running) {
                metadataAttemptInFlight = false;
                pageAttemptInFlight = false;
            }
            if (!failure.retryable || taskGeneration != DownloadTaskStore.generation()
                || (!running && !stoppedForUndo && status != Status.PAUSED && status != Status.NOT_STARTED)) return false;
            long now = System.currentTimeMillis();
            long serverDelay = Math.max(retryAfterMillis, ApiRateLimiter.parseRetryAfter(retryAfter, now));
            if (!running && serverDelay <= 0) return false;
            metadataAttemptInFlight = false;
            pageAttemptInFlight = false;
            long delay = !running ? Math.max(serverDelay, retryWaitMillis())
                : attempt >= DownloadRetryPolicy.MAX_ATTEMPTS
                    ? Math.max(0, serverDelay) : Math.max(serverDelay,
                        DownloadRetryPolicy.delayMillis(attempt, retryAfter, now));
            long elapsed = android.os.SystemClock.elapsedRealtime();
            boolean unrepresentable = delay >= Long.MAX_VALUE - now || delay >= Long.MAX_VALUE - elapsed;
            retryAt = unrepresentable ? Long.MAX_VALUE : delay == 0 ? 0 : now + delay;
            retryElapsedUntil = unrepresentable ? Long.MAX_VALUE : delay == 0 ? 0 : elapsed + delay;
            RetryClockIdentity.Identity identity = delay > 0 && !unrepresentable
                ? RetryClockIdentity.read(context) : null;
            retryDuration = identity == null ? 0 : delay;
            retryElapsedStart = identity == null ? 0 : elapsed;
            retryRecordedDeadline = identity == null ? 0 : retryElapsedUntil;
            retryBoot = identity == null ? -1 : identity.boot;
            retryInstallation = identity == null ? null : identity.installation;
            retryClockVerified = identity != null;
            if (unrepresentable && !stoppedForUndo) status = Status.FAILED;
            else if (running && attempt < DownloadRetryPolicy.MAX_ATTEMPTS) status = Status.NOT_STARTED;
            if (stoppedForUndo) return false;
            if (!persistNow()) return false;
            notifyPause = unrepresentable || (running && attempt < DownloadRetryPolicy.MAX_ATTEMPTS);
        }
        if (notifyPause) onPause();
        return false;
    }

    public void download() {
        download(() -> false);
    }

    private void download(BooleanSupplier yieldRequested) {
        try {
            initDownload();
        } catch (IOException exception) {
            failure = DownloadFailure.STORAGE;
            fail();
            return;
        }
        if (!isRunning()) return;
        onStart();
        while (!urls.isEmpty() && isRunning()) {
            PageContainer page = urls.get(0);
            if (retryPage != page.page) {
                retryPage = page.page;
                pageAttempts = 0;
            }
            boolean saved = false;
            while (pageAttempts < DownloadRetryPolicy.MAX_ATTEMPTS && isRunning()) {
                synchronized (lifecycleLock) {
                    if (!isRunning()) return;
                    pageAttempts++;
                    pageAttemptInFlight = true;
                }
                if (!persistNow()) return;
                if (savePage(page)) {
                    synchronized (lifecycleLock) { pageAttemptInFlight = false; }
                    saved = true;
                    break;
                }
                if (!retryAfterFailure(pageAttempts)) break;
            }
            if (!isRunning()) return;
            if (!saved) {
                fail();
                return;
            }
            urls.remove(page);
            pageAttempts = 0;
            persist();
            onUpdate();
            if (yieldRequested.getAsBoolean() && isRunning()) {
                synchronized (lifecycleLock) {
                    yieldedForFairness = true;
                    restartRequested = true;
                }
                return;
            }
        }
        if (isRunning()) onEnd();
    }

    private void downloadArchive(BooleanSupplier stopRequested) {
        if (gallery == null || start != 0 || end != gallery.getPageCount() - 1) {
            failure = DownloadFailure.INVALID_DATA;
            fail();
            return;
        }
        if (archivePhase == ArchivePhase.REQUEST_OUTCOME_UNKNOWN) {
            String previousAttempt = DownloadTaskStore.archiveAttemptId(taskGeneration, id, taskId);
            if (previousAttempt == null) {
                failure = DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN;
                fail();
                return;
            }
            archiveAttemptId = previousAttempt;
        }
        if (archiveStaging == null) {
            archiveStaging = java.util.UUID.randomUUID().toString().replace("-", "");
            archiveTotalPages = gallery.getPageCount();
        }
        File staging;
        try {
            staging = ArchiveTransferClient.stagingDirectory(Global.DOWNLOADFOLDER, archiveStaging);
        } catch (IOException exception) {
            failure = DownloadFailure.STORAGE;
            fail();
            return;
        }
        if (!ArchiveTransferClient.hasEnoughSpace(staging.getUsableSpace(), 0)) {
            failure = DownloadFailure.STORAGE;
            fail();
            return;
        }
        onStart();
        final boolean resumeProcessing = archivePhase == ArchivePhase.TRANSFERRING
            || archivePhase == ArchivePhase.VALIDATING || archivePhase == ArchivePhase.PUBLISHING;
        if (!resumeProcessing && !setArchivePhase(ArchivePhase.REQUESTING_ARCHIVE, 0, gallery.getPageCount())) {
            failure = DownloadFailure.STORAGE;
            fail();
            return;
        }
        Set<String> hosts = ArchiveTransferClient.trustedHosts();
        BooleanSupplier current = () -> isRunning() && !stopRequested.getAsBoolean();
        final boolean[] published = {false};
        try {
            if (resumeProcessing) {
                String attemptBinding = archiveAttemptId == null ? null
                    : DownloadTaskStore.archiveAttemptBinding(taskGeneration, id, taskId, archiveAttemptId);
                AccountRepository repository = AccountRuntime.repository();
                long authGeneration = AuthStore.identityGeneration();
                long accountGeneration = repository == null ? -1 : repository.identityGeneration();
                String currentBinding = currentArchiveBinding();
                if (archiveAttemptId == null || attemptBinding == null || currentBinding == null
                    || !attemptBinding.equals(currentBinding)
                    || !DownloadTaskStore.isArchiveAttemptCurrent(taskGeneration, id, taskId,
                        archiveAttemptId, attemptBinding) || repository == null)
                    throw new IOException("Archive publication attempt is no longer available");
                final String expectedBinding = attemptBinding;
                final String expectedAttempt = archiveAttemptId;
                BooleanSupplier resumeCurrent = ArchiveResumeGuard.capture(current, authGeneration,
                    AuthStore::identityGeneration, accountGeneration,
                    repository::identityGeneration, expectedBinding, () -> {
                        synchronized (repository) {
                            try {
                                return repository.ensureArchiveBinding(accountGeneration);
                            } catch (IOException exception) {
                                return null;
                            }
                        }
                    }, () -> AccountRuntime.repository() == repository
                        && DownloadTaskStore.isArchiveAttemptCurrent(taskGeneration, id, taskId,
                            expectedAttempt, expectedBinding));
                publishArchiveFromStaging(staging, archiveAttemptId, resumeCurrent);
                published[0] = true;
            } else {
                String previousAttempt = DownloadTaskStore.isArchiveOutcomeUnknown(taskGeneration, id, taskId)
                    ? archiveAttemptId : null;
                ArchiveRequestClient.request(context, taskGeneration, id, taskId, previousAttempt, current,
                    new ArchiveRequestClient.ResponseConsumer() {
                        @Override
                        public void accept(@NonNull okhttp3.HttpUrl url, long expiresAtSeconds, @NonNull String attemptId,
                                           @NonNull BooleanSupplier requestCurrent) throws IOException {
                            if (!hosts.contains(url.host().toLowerCase(Locale.US)))
                                throw new IOException("Archive host is not trusted");
                            if (expiresAtSeconds <= System.currentTimeMillis() / 1000 + 5)
                                throw new IOException("Archive URL expires too soon");
                            ArchiveTransferClient.resetTransferFiles(staging);
                            if (!setArchivePhase(attemptId, ArchivePhase.TRANSFERRING, 0, gallery.getPageCount()))
                                throw new IOException("Unable to persist archive transfer state");
                            ArchiveTransferClient.Policy policy = ArchiveTransferClient.Policy.of(hosts);
                            File archive = ArchiveTransferClient.download(url, staging, policy, requestCurrent,
                                GalleryDownloaderV2.this::observeArchiveCall);
                            if (!ArchiveZipInspector.hasZipSignature(archive)) throw new IOException("Archive format is invalid");
                            publishArchiveFromStaging(staging, attemptId, requestCurrent);
                            published[0] = true;
                        }

                        @Override
                        public boolean completesAttempt() {
                            return published[0];
                        }
                    }, this::observeArchiveCall);
            }
            if (!published[0]) throw new IOException("Archive was not published");
            if (resumeProcessing) {
                String binding = currentArchiveBinding();
                if (binding == null || archiveAttemptId == null
                    || !DownloadTaskStore.completeArchiveAttempt(taskGeneration, id, taskId,
                        archiveAttemptId, binding))
                    throw new IOException("Unable to complete archive publication attempt");
            }
            archivePhase = ArchivePhase.FINISHED;
            Global.recursiveDelete(staging);
            onEnd();
        } catch (IOException exception) {
            if (!isRunning()) return;
            if (resumeProcessing && archiveAttemptId != null)
                DownloadTaskStore.markArchiveOutcomeUnknown(taskGeneration, id, taskId, archiveAttemptId);
            boolean unknown = DownloadTaskStore.isArchiveOutcomeUnknown(taskGeneration, id, taskId);
            archivePhase = unknown ? ArchivePhase.REQUEST_OUTCOME_UNKNOWN : ArchivePhase.FAILED;
            if (unknown) {
                failure = DownloadFailure.ARCHIVE_OUTCOME_UNKNOWN;
            } else if (exception instanceof ArchiveRequestException) {
                ArchiveRequestException response = (ArchiveRequestException) exception;
                failure = DownloadFailure.fromHttpCode(response.statusCode);
                retryAfter = response.retryAfter;
                long parsedRetryAfter = ApiRateLimiter.parseRetryAfter(retryAfter, System.currentTimeMillis());
                retryAfterMillis = parsedRetryAfter > 0 ? parsedRetryAfter : ARCHIVE_429_FALLBACK_MILLIS;
                if (response.statusCode == 429 && scheduleArchiveRateLimitRetry()) return;
            } else if (exception instanceof ArchivePublicationException) {
                ArchivePublicationException publication = (ArchivePublicationException) exception;
                if (publication.kind == ArchivePublicationException.Kind.CANCELED) return;
                failure = publication.kind == ArchivePublicationException.Kind.CONFLICT
                    ? DownloadFailure.ARCHIVE_PUBLICATION_CONFLICT : DownloadFailure.STORAGE;
            } else if (exception instanceof ArchiveTransferClient.InsufficientStorageException) {
                failure = DownloadFailure.STORAGE;
            } else if (resumeProcessing) {
                failure = DownloadFailure.STORAGE;
            } else {
                failure = DownloadFailure.NETWORK;
            }
            fail();
        }
    }

    private boolean scheduleArchiveRateLimitRetry() {
        if (archive429Retries >= MAX_ARCHIVE_429_RETRIES) return false;
        archive429Retries++;
        archivePhase = ArchivePhase.WAITING_QUOTA;
        retryAfterFailure(1);
        return status == Status.NOT_STARTED && isWaitingForRetry();
    }

    private void publishArchiveFromStaging(File staging, String attemptId, BooleanSupplier current) throws IOException {
        File archive = new File(staging, "archive.zip");
        if (!archive.isFile() || !ArchiveZipInspector.hasZipSignature(archive))
            throw new IOException("Archive format is invalid");
        if (!setArchivePhase(attemptId, ArchivePhase.VALIDATING, 0, gallery.getPageCount()))
            throw new IOException("Unable to persist archive validation state");
        List<String> extensions = new ArrayList<>(gallery.getPageCount());
        for (int page = 0; page < gallery.getPageCount(); page++) {
            String name = gallery.getHighPage(page).getLastPathSegment();
            int dot = name == null ? -1 : name.lastIndexOf('.');
            if (dot < 0 || dot == name.length() - 1) throw new IOException("Gallery page format is invalid");
            extensions.add(name.substring(dot + 1).toLowerCase(Locale.US));
        }
        List<File> pages = ArchiveZipInspector.extractPages(archive, staging,
            gallery.getPageCount(), id, extensions);
        if (!setArchivePhase(attemptId, ArchivePhase.PUBLISHING, 0, gallery.getPageCount()))
            throw new IOException("Unable to persist archive publish state");
        if (!current.getAsBoolean()) throw new IOException("Archive publish was canceled");
        folder = ArchivePublisher.publish(gallery, pages, id, current, count -> {
            archiveVerifiedPages = count;
            onUpdate();
        }, archiveStaging);
        archiveVerifiedPages = pages.size();
        onUpdate();
    }

    private boolean setArchivePhase(ArchivePhase phase, int verifiedPages, int totalPages) {
        synchronized (lifecycleLock) {
            if (!isRunning()) return false;
            archivePhase = phase;
            archiveVerifiedPages = Math.max(0, verifiedPages);
            archiveTotalPages = Math.max(archiveVerifiedPages, totalPages);
        }
        onUpdate();
        return true;
    }

    private boolean setArchivePhase(String attemptId, ArchivePhase phase, int verifiedPages, int totalPages) {
        synchronized (lifecycleLock) {
            if (!isRunning()) return false;
            archiveAttemptId = attemptId;
            archivePhase = phase;
            archiveVerifiedPages = Math.max(0, verifiedPages);
            archiveTotalPages = Math.max(archiveVerifiedPages, totalPages);
        }
        boolean saved = DownloadTaskStore.updateArchivePhase(taskGeneration, id, taskId, attemptId,
            currentArchiveBinding(), phase.name(), archiveVerifiedPages, archiveTotalPages, archiveStaging);
        if (saved) onUpdate();
        return saved;
    }

    private static boolean archivePhaseNeedsAttempt(ArchivePhase phase) {
        return phase == ArchivePhase.REQUESTING_ARCHIVE || phase == ArchivePhase.TRANSFERRING
            || phase == ArchivePhase.VALIDATING || phase == ArchivePhase.PUBLISHING
            || phase == ArchivePhase.REQUEST_OUTCOME_UNKNOWN;
    }

    @Nullable
    private String currentArchiveBinding() {
        com.theskyc.nreader.settings.AccountRepository repository =
            com.theskyc.nreader.settings.AccountRuntime.repository();
        if (repository == null) return null;
        synchronized (repository) {
            try {
                return repository.ensureArchiveBinding(repository.identityGeneration());
            } catch (IOException exception) {
                return null;
            }
        }
    }

    private boolean isCorrupted(File file) {
        String path = file.getAbsolutePath();
        String imagePath = path.endsWith(".part") ? path.substring(0, path.length() - 5) : path;
        if (imagePath.endsWith(".jpg") || imagePath.endsWith(".jpeg")) {
            return Global.isJPEGCorrupted(path);
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 256;
        Bitmap bitmap = BitmapFactory.decodeFile(path, options);
        boolean x = bitmap == null;
        if (!x) bitmap.recycle();
        return x;
    }

    private boolean savePage(PageContainer page) {
        if (page == null) return true;
        if (repairTarget != null && !repairTarget.isCurrent()) {
            failure = DownloadFailure.STORAGE;
            return false;
        }
        retryAfter = null;
        retryAfterMillis = 0;
        File filePath = new File(folder, page.getPageName());
        if (repairPages != null) {
            try {
                PageFile existing = new GalleryFolder(folder).getPage(page.page);
                if (existing != null && Files.isSymbolicLink(existing.toPath())) {
                    failure = DownloadFailure.STORAGE;
                    return false;
                }
                if (com.theskyc.nreader.files.DownloadIntegrity.isReadablePage(existing)) {
                    failure = DownloadFailure.NONE;
                    return true;
                }
                if (existing != null) filePath = existing;
            } catch (IllegalArgumentException | SecurityException unavailable) {
                failure = DownloadFailure.STORAGE;
                return false;
            }
        }
        if (Files.isSymbolicLink(filePath.toPath())) {
            failure = DownloadFailure.STORAGE;
            return false;
        }
        boolean replaceCorruptTarget = false;
        if (repairPages == null && filePath.exists()) {
            if (!isCorrupted(filePath)) return true;
            replaceCorruptTarget = true;
        }
        File temporaryFile = new File(folder, filePath.getName() + ".part");
        if (Files.isSymbolicLink(temporaryFile.toPath())
            || temporaryFile.exists() && !temporaryFile.delete()) {
            failure = DownloadFailure.STORAGE;
            return false;
        }
        if (replaceCorruptTarget && filePath.exists()) {
            if (Files.isSymbolicLink(filePath.toPath())) {
                failure = DownloadFailure.STORAGE;
                return false;
            }
            if (isCorrupted(filePath) && !filePath.delete()) {
                failure = DownloadFailure.STORAGE;
                return false;
            }
        }
        Call call = Global.getClient(context).newCall(new Request.Builder().url(page.url.toString()).build());
        synchronized (lifecycleLock) {
            if (!isRunning()) return false;
            activeCall = call;
        }
        try (Response r = call.execute()) {
            if (r.code() != 200) {
                failure = DownloadFailure.fromHttpCode(r.code());
                retryAfter = r.header("Retry-After");
                return false;
            }
            if (r.body() == null) {
                failure = DownloadFailure.INVALID_DATA;
                return false;
            }
            long expectedSize = r.body().contentLength();
            long written = 0;
            OutputStream output;
            try {
                output = Files.newOutputStream(temporaryFile.toPath(), StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE);
            } catch (IOException exception) {
                failure = DownloadFailure.STORAGE;
                return false;
            }
            try (OutputStream destination = output; InputStream input = r.body().byteStream()) {
                byte[] buffer = new byte[16384];
                int count;
                while (isRunning() && (count = input.read(buffer)) != -1) {
                    try {
                        destination.write(buffer, 0, count);
                    } catch (IOException exception) {
                        failure = DownloadFailure.STORAGE;
                        return false;
                    }
                    written += count;
                }
            }
            if (!isRunning()) return false;
            if (written == 0 || (expectedSize >= 0 && written != expectedSize) || isCorrupted(temporaryFile)) {
                failure = DownloadFailure.NETWORK;
                return false;
            }
            try {
                if (repairPages != null) {
                    if (repairTarget != null && !repairTarget.isCurrent()) {
                        failure = DownloadFailure.STORAGE;
                        return false;
                    }
                    PageFile current = new GalleryFolder(folder).getPage(page.page);
                    if (current != null && Files.isSymbolicLink(current.toPath())) {
                        failure = DownloadFailure.STORAGE;
                        return false;
                    }
                    if (com.theskyc.nreader.files.DownloadIntegrity.isReadablePage(current)) {
                        failure = DownloadFailure.NONE;
                        return true;
                    }
                    if (current != null && !current.equals(filePath)) {
                        failure = DownloadFailure.STORAGE;
                        return false;
                    }
                    Files.move(temporaryFile.toPath(), filePath.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.move(temporaryFile.toPath(), filePath.toPath());
                }
            } catch (FileAlreadyExistsException exception) {
                if (repairPages == null && filePath.isFile() && !isCorrupted(filePath)) {
                    failure = DownloadFailure.NONE;
                    return true;
                }
                failure = DownloadFailure.STORAGE;
                return false;
            } catch (IOException | IllegalArgumentException | SecurityException exception) {
                failure = DownloadFailure.STORAGE;
                return false;
            }
            failure = DownloadFailure.NONE;
            return true;
        } catch (IOException exception) {
            if (failure != DownloadFailure.STORAGE) failure = DownloadFailure.NETWORK;
        } finally {
            activeCall = null;
            if (temporaryFile.exists() && !temporaryFile.delete())
                LogUtility.w("Unable to remove temporary download page for gallery " + id);
        }
        return false;
    }


    public synchronized void initDownload() throws IOException {
        if (initialized) return;
        createFolder();
        urls.clear();
        createPages();
        checkPages();
        initialized = true;
    }

    private void checkPages() {
        if (repairPages != null) return;
        File filePath;
        for (int i = 0; i < urls.size(); i++) {
            if (urls.get(i) == null) {
                urls.remove(i--);
                continue;
            }
            filePath = new File(folder, urls.get(i).getPageName());
            if (filePath.exists() && !isCorrupted(filePath))
                urls.remove(i--);
        }
    }

    private void createPages() {
        if (repairPages != null) {
            for (Integer page : repairPages) {
                if (page != null && page >= 1 && page <= gallery.getPageCount())
                    urls.add(new PageContainer(page, gallery.getHighPage(page - 1)));
            }
            return;
        }
        for (int i = start; i <= end && i < gallery.getPageCount(); i++) urls.add(new PageContainer(i + 1, gallery.getHighPage(i)));
    }

    private void createFolder() throws IOException {
        if (Global.DOWNLOADFOLDER == null) throw new IOException("Download storage is unavailable");
        Path root = Global.DOWNLOADFOLDER.getCanonicalFile().toPath();
        if (repairFolder != null) {
            if (repairTarget != null && !repairTarget.isCurrent()) throw new IOException("Repair target changed");
            Path target = repairFolder.getCanonicalFile().toPath();
            if (Files.isSymbolicLink(repairFolder.toPath()) || !target.startsWith(root) || target.equals(root) || !repairFolder.isDirectory()
                || !new File(repairFolder, "." + id).isFile()) throw new IOException("Repair target is unavailable");
            folder = repairFolder;
        } else folder = findFolder(Global.DOWNLOADFOLDER, pathTitle, id);
        Path target = folder.getCanonicalFile().toPath();
        if (Files.isSymbolicLink(folder.toPath()) || !target.startsWith(root) || target.equals(root))
            throw new IOException("Download folder is unsafe");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Unable to create download folder");
        File[] children = folder.listFiles();
        if (children == null) throw new IOException("Unable to inspect download folder");
        for (File child : children) {
            if (Files.isSymbolicLink(child.toPath())) throw new IOException("Download folder contains an unsafe link");
        }
        writeNoMedia();
        createIdFile();
    }

    private void createIdFile() throws IOException {
        File idFile = new File(folder, "." + id);
        //noinspection ResultOfMethodCallIgnored
        idFile.createNewFile();
    }

    private void writeNoMedia() throws IOException {
        File nomedia = new File(folder, ".nomedia");
        LogUtility.d("Writing gallery metadata for id " + id);
        GalleryMetadataWriter.write(folder, gallery);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        GalleryDownloaderV2 that = (GalleryDownloaderV2) o;

        if (id != that.id) return false;
        return Objects.equals(folder, that.folder);
    }

    @Override
    public int hashCode() {
        int result = id;
        result = 31 * result + (folder != null ? folder.hashCode() : 0);
        return result;
    }

    public enum Status {NOT_STARTED, DOWNLOADING, PAUSED, FINISHED, CANCELED, FAILED}

    public static class PageContainer {
        public final int page;
        public final Uri url;

        public PageContainer(int page, Uri url) {
            this.page = page;
            this.url = url;
        }

        public String getPageName() {
            String fileName = Objects.requireNonNull(url.getLastPathSegment());
            String extension = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.US);
            if (!extension.matches("jpg|jpeg|png|gif|webp")) throw new IllegalArgumentException("Unsupported page image format");
            return String.format(Locale.US, "%03d.%s", page, extension);
        }
    }
}
