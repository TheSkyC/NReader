// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.DialogInterface;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.RequestManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.theskyc.nreader.api.source.ReadingUnit;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.source.jm.JmAlbumDetail;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.async.downloader.SourceDownloadScheduler;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** JM album detail and its ordered native reading units. */
public final class JmDetailActivity extends BaseActivity {
    public static final String EXTRA_WORK_ID = "jm.work_id";
    public static final String EXTRA_TITLE = "jm.title";
    public static final String EXTRA_COVER_URL = "jm.cover_url";
    private static final String WORK_ID_STATE = "jm.detail.work_id";
    private static final String REVERSE_CHAPTERS_STATE = "jm.detail.reverse_chapters";
    private static final String DESCRIPTION_EXPANDED_STATE = "jm.detail.description_expanded";
    private static final String CHAPTER_ANCHOR_ID_STATE = "jm.detail.chapter_anchor_id";
    private static final String CHAPTER_ANCHOR_POSITION_STATE = "jm.detail.chapter_anchor_position";
    private static final String CHAPTER_ANCHOR_OFFSET_STATE = "jm.detail.chapter_anchor_offset";
    private static final ExecutorService REQUESTS = Executors.newSingleThreadExecutor();
    private static final ExecutorService DOWNLOAD_TASKS = Executors.newSingleThreadExecutor();
    private static final long DOWNLOAD_REFRESH_MILLIS = 1500L;

    private final AtomicInteger generation = new AtomicInteger();
    private final List<ReadingUnit> units = new ArrayList<>();
    private final Map<String, ReadingPosition> unitProgress = new HashMap<>();
    private final Map<UnitKey, SourceDownloadTask> downloadTasks = new HashMap<>();
    private final Set<UnitKey> pendingDownloads = new HashSet<>();
    private final Handler downloadHandler = new Handler(Looper.getMainLooper());
    private final Runnable pollDownloads = this::refreshDownloads;
    private boolean downloadStateLoaded;
    private boolean started;
    private boolean downloadRefreshRunning;
    private boolean downloadRefreshRequested;
    private String workId;
    private JmComicSource source;
    private UnitAdapter adapter;
    private TextView titleView;
    private TextView statsView;
    private TextView descriptionView;
    private TextView authorsView;
    private TextView tagsView;
    private MaterialButton descriptionToggle;
    private MaterialSwitch chapterOrderSwitch;
    private ImageView coverView;
    private boolean descriptionExpanded;
    private boolean reverseChapters;
    @Nullable private String restoreChapterId;
    private int restoreChapterPosition = RecyclerView.NO_POSITION;
    private int restoreChapterOffset;
    private View stateView;
    private ProgressBar progress;
    private TextView errorView;
    private MaterialButton retryButton;
    private MaterialButton continueButton;
    private MaterialButton readFromStartButton;
    @Nullable private CancellationSignal requestSignal;

    @Override protected int getPortraitColumnCount() { return 1; }
    @Override protected int getLandscapeColumnCount() { return 1; }
    @Override protected void changeLayout(boolean landscape) { }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_jm_detail);
        source = JmComicSource.create(Global.getClient(this), AccountRuntime.activeJmSession());
        WorkDetailRoute detailRoute = WorkDetailRoute.readFrom(getIntent());
        workId = savedInstanceState == null
            ? detailRoute != null && SourceId.JMCOMIC.equals(detailRoute.workKey().sourceId())
                ? detailRoute.workKey().nativeId() : getIntent().getStringExtra(EXTRA_WORK_ID)
            : savedInstanceState.getString(WORK_ID_STATE);
        reverseChapters = savedInstanceState != null && savedInstanceState.getBoolean(REVERSE_CHAPTERS_STATE);
        descriptionExpanded = savedInstanceState != null
            && savedInstanceState.getBoolean(DESCRIPTION_EXPANDED_STATE);
        if (savedInstanceState != null) {
            restoreChapterId = savedInstanceState.getString(CHAPTER_ANCHOR_ID_STATE);
            restoreChapterPosition = savedInstanceState.getInt(CHAPTER_ANCHOR_POSITION_STATE,
                RecyclerView.NO_POSITION);
            restoreChapterOffset = savedInstanceState.getInt(CHAPTER_ANCHOR_OFFSET_STATE, 0);
        }
        Toolbar toolbar = findViewById(R.id.jm_detail_toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());

        titleView = findViewById(R.id.gallery_title);
        statsView = findViewById(R.id.gallery_work_facts);
        descriptionView = findViewById(R.id.jm_detail_description);
        descriptionToggle = findViewById(R.id.jm_detail_description_toggle);
        chapterOrderSwitch = findViewById(R.id.jm_detail_chapter_order);
        authorsView = findViewById(R.id.jm_detail_authors);
        tagsView = findViewById(R.id.jm_detail_tags);
        coverView = findViewById(R.id.gallery_cover);
        stateView = findViewById(R.id.jm_detail_state);
        progress = findViewById(R.id.jm_detail_progress);
        errorView = findViewById(R.id.jm_detail_error);
        retryButton = findViewById(R.id.jm_detail_retry);
        continueButton = findViewById(R.id.gallery_read);
        readFromStartButton = findViewById(R.id.gallery_read_from_start);
        recycler = findViewById(R.id.jm_chapters);
        masterLayout = (ViewGroup) stateView;
        layoutManager = new LinearLayoutManager(this);
        recycler.setLayoutManager(layoutManager);
        adapter = new UnitAdapter();
        recycler.setAdapter(adapter);
        retryButton.setOnClickListener(view -> loadDetail());
        continueButton.setVisibility(View.GONE);
        readFromStartButton.setVisibility(View.GONE);
        findViewById(R.id.id_num).setVisibility(View.GONE);
        String initialTitle = getIntent().getStringExtra(EXTRA_TITLE);
        if (initialTitle != null) titleView.setText(initialTitle);
        loadCover(getIntent().getStringExtra(EXTRA_COVER_URL));
        descriptionToggle.setOnClickListener(view -> toggleDescription());
        chapterOrderSwitch.setChecked(reverseChapters);
        chapterOrderSwitch.setOnCheckedChangeListener((button, checked) -> setChapterOrder(checked));
        if (workId == null || workId.trim().isEmpty()) {
            showError(new IllegalArgumentException("JM work identifier is missing"));
        } else {
            loadDetail();
        }
    }

    private LinearLayoutManager layoutManager;

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (workId != null) outState.putString(WORK_ID_STATE, workId);
        outState.putBoolean(REVERSE_CHAPTERS_STATE, reverseChapters);
        outState.putBoolean(DESCRIPTION_EXPANDED_STATE, descriptionExpanded);
        int firstVisible = layoutManager == null ? RecyclerView.NO_POSITION
            : layoutManager.findFirstVisibleItemPosition();
        View firstView = firstVisible < 0 || layoutManager == null
            ? null : layoutManager.findViewByPosition(firstVisible);
        String anchorId = restoreChapterId;
        int anchorPosition = restoreChapterPosition;
        int anchorOffset = restoreChapterOffset;
        if (anchorId == null && firstVisible >= 0 && firstVisible < units.size()) {
            anchorId = displayUnit(firstVisible).key().nativeId();
            anchorPosition = firstVisible;
            anchorOffset = firstView == null ? 0
                : layoutManager.getDecoratedTop(firstView) - recycler.getPaddingTop();
        }
        outState.putString(CHAPTER_ANCHOR_ID_STATE, anchorId);
        outState.putInt(CHAPTER_ANCHOR_POSITION_STATE, anchorPosition);
        outState.putInt(CHAPTER_ANCHOR_OFFSET_STATE, anchorOffset);
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        if (!units.isEmpty()) refreshDownloads();
    }

    @Override
    protected void onStop() {
        started = false;
        downloadHandler.removeCallbacks(pollDownloads);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        generation.incrementAndGet();
        CancellationSignal signal = requestSignal;
        if (signal != null) signal.cancel();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!units.isEmpty()) loadReadingProgress(generation.get());
    }

    private void loadDetail() {
        CancellationSignal oldSignal = requestSignal;
        if (oldSignal != null) oldSignal.cancel();
        int requestGeneration = generation.incrementAndGet();
        CancellationSignal signal = new CancellationSignal();
        requestSignal = signal;
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);
        retryButton.setVisibility(View.GONE);
        REQUESTS.execute(() -> {
            JmAlbumDetail detail;
            try {
                detail = source.detail(workId, signal);
                if (detail == null) throw new IOException("JM work was not found");
            } catch (IOException | RuntimeException failure) {
                runOnUiThread(() -> {
                    if (requestGeneration == generation.get() && !isFinishing() && !isDestroyed())
                        showError(failure);
                });
                return;
            }
            runOnUiThread(() -> {
                if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
                requestSignal = null;
                titleView.setText(detail.title());
                bindDescription(detail.description());
                bindMetadata(authorsView, detail.authors(), R.string.jmcomic_authors_format, ", ");
                bindMetadata(tagsView, detail.tags(), R.string.jmcomic_tags_format, " · ");
                int chapterCount = detail.directory().units().size();
                statsView.setText(getString(R.string.jmcomic_stats_format,
                    formatCount(detail.views()), formatCount(detail.likes()),
                    formatCount(detail.comments()), chapterCount));
                statsView.setVisibility(View.VISIBLE);
                int oldSize = units.size();
                units.clear();
                if (oldSize > 0) adapter.notifyItemRangeRemoved(0, oldSize);
                int start = units.size();
                units.addAll(detail.directory().units());
                adapter.notifyItemRangeInserted(start, units.size() - start);
                restoreChapterPosition();
                chapterOrderSwitch.setVisibility(units.size() > 1 ? View.VISIBLE : View.GONE);
                if (!units.isEmpty()) {
                    ReadingUnit firstUnit = displayUnit(0);
                    String readLabel = getString(R.string.gallery_start_reading);
                    continueButton.setText(readLabel);
                    continueButton.setContentDescription(readLabel);
                    continueButton.setVisibility(View.VISIBLE);
                    continueButton.setOnClickListener(view -> openReader(firstUnit));
                }
                stateView.setVisibility(View.GONE);
                recycler.setVisibility(View.VISIBLE);
                loadReadingProgress(requestGeneration);
                refreshDownloads();
            });
        });
    }

    private void loadCover(@Nullable String coverUrl) {
        Uri coverUri = coverUrl == null ? null : Uri.parse(coverUrl);
        if (coverUri == null || !"https".equalsIgnoreCase(coverUri.getScheme()) || coverUri.getHost() == null) {
            coverView.setVisibility(View.GONE);
            return;
        }
        coverView.setVisibility(View.VISIBLE);
        RequestManager images = GlideX.with(coverView);
        images.load(coverUri).centerCrop()
            .placeholder(R.drawable.ic_image_placeholder)
            .error(R.drawable.ic_image_placeholder)
            .into(coverView);
    }

    private void bindDescription(@Nullable String description) {
        if (description == null || description.trim().isEmpty()) {
            descriptionView.setVisibility(View.GONE);
            descriptionToggle.setVisibility(View.GONE);
            return;
        }
        descriptionView.setText(android.text.Html.fromHtml(description,
            android.text.Html.FROM_HTML_MODE_COMPACT));
        descriptionView.setMaxLines(descriptionExpanded ? Integer.MAX_VALUE : 3);
        descriptionView.setVisibility(View.VISIBLE);
        descriptionToggle.setText(descriptionExpanded ? R.string.jmcomic_show_less : R.string.jmcomic_show_more);
        descriptionView.post(() -> {
            android.text.Layout textLayout = descriptionView.getLayout();
            boolean truncated = false;
            if (textLayout != null && textLayout.getLineCount() > 0) {
                int lastLine = textLayout.getLineCount() - 1;
                truncated = textLayout.getEllipsisCount(lastLine) > 0
                    || textLayout.getLineEnd(lastLine) < descriptionView.getText().length();
            }
            descriptionToggle.setVisibility(truncated || descriptionExpanded ? View.VISIBLE : View.GONE);
        });
    }

    private void restoreChapterPosition() {
        if (restoreChapterId == null && restoreChapterPosition == RecyclerView.NO_POSITION) return;
        int position = -1;
        if (restoreChapterId != null) {
            for (int index = 0; index < units.size(); index++) {
                if (restoreChapterId.equals(displayUnit(index).key().nativeId())) {
                    position = index;
                    break;
                }
            }
        }
        if (position < 0 && !units.isEmpty())
            position = Math.max(0, Math.min(restoreChapterPosition, units.size() - 1));
        int offset = restoreChapterOffset;
        restoreChapterId = null;
        restoreChapterPosition = RecyclerView.NO_POSITION;
        restoreChapterOffset = 0;
        if (position >= 0) {
            int anchorPosition = position;
            recycler.post(() -> layoutManager.scrollToPositionWithOffset(anchorPosition, offset));
        }
    }

    private void toggleDescription() {
        descriptionExpanded = !descriptionExpanded;
        descriptionView.setMaxLines(descriptionExpanded ? Integer.MAX_VALUE : 3);
        descriptionToggle.setText(descriptionExpanded ? R.string.jmcomic_show_less : R.string.jmcomic_show_more);
    }

    private void setChapterOrder(boolean reversed) {
        int firstVisible = layoutManager.findFirstVisibleItemPosition();
        View firstView = firstVisible < 0 ? null : layoutManager.findViewByPosition(firstVisible);
        int firstOffset = firstView == null ? 0 : firstView.getTop();
        ReadingUnit anchor = firstVisible >= 0 && firstVisible < units.size()
            ? displayUnit(firstVisible) : null;
        reverseChapters = reversed;
        adapter.notifyDataSetChanged();
        if (anchor != null) layoutManager.scrollToPositionWithOffset(displayIndex(anchor), firstOffset);
    }

    private ReadingUnit displayUnit(int position) {
        int sourcePosition = reverseChapters ? units.size() - 1 - position : position;
        return units.get(sourcePosition);
    }

    private int displayIndex(ReadingUnit unit) {
        int sourcePosition = units.indexOf(unit);
        return reverseChapters ? units.size() - 1 - sourcePosition : sourcePosition;
    }

    private void bindMetadata(TextView view, List<String> values, int formatResource, String separator) {
        if (values.isEmpty()) {
            view.setVisibility(View.GONE);
            return;
        }
        view.setText(getString(formatResource, android.text.TextUtils.join(separator, values)));
        view.setVisibility(View.VISIBLE);
    }

    private void loadReadingProgress(int requestGeneration) {
        if (workId == null) return;
        ReadingProgress.loadForWork(new WorkKey(SourceId.JMCOMIC, workId), positions -> runOnUiThread(() -> {
            if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
            unitProgress.clear();
            for (ReadingProgress.UnitSnapshot snapshot : positions) {
                if (!snapshot.unitKey.isDefaultUnit())
                    unitProgress.put(snapshot.unitKey.nativeId(), snapshot.position);
            }
            adapter.notifyDataSetChanged();
            if (!units.isEmpty()) {
                ReadingUnit firstUnit = displayUnit(0);
                String readLabel = getString(R.string.gallery_start_reading);
                continueButton.setText(readLabel);
                continueButton.setContentDescription(readLabel);
                continueButton.setVisibility(View.VISIBLE);
                continueButton.setOnClickListener(view -> openReader(firstUnit));
                readFromStartButton.setVisibility(View.GONE);
            }
            ReadingProgress.UnitSnapshot latest = positions.isEmpty() ? null : positions.get(0);
            if (latest == null || latest.unitKey.isDefaultUnit()) return;
            ReadingUnit latestUnit = findUnit(latest.unitKey);
            if (latestUnit == null) return;
            int unitIndex = units.indexOf(latestUnit);
            String title = unitTitle(latestUnit, unitIndex);
            String page = getString(R.string.jmcomic_page_number_format, latest.position.page);
            String continueLabel = getString(R.string.jmcomic_continue_at_format, title, page);
            continueButton.setText(continueLabel);
            continueButton.setContentDescription(continueLabel);
            continueButton.setVisibility(View.VISIBLE);
            continueButton.setOnClickListener(view -> openReader(latestUnit));
            ReadingUnit firstUnit = displayUnit(0);
            if (!firstUnit.key().equals(latestUnit.key())) {
                readFromStartButton.setVisibility(View.VISIBLE);
                readFromStartButton.setOnClickListener(view -> openReader(firstUnit));
            }
        }));
    }

    @Nullable
    private ReadingUnit findUnit(UnitKey unitKey) {
        for (ReadingUnit unit : units) {
            if (unit.key().equals(unitKey)) return unit;
        }
        return null;
    }

    private String unitTitle(ReadingUnit unit, int index) {
        String title = unit.title();
        return title == null || title.trim().isEmpty()
            ? getString(R.string.jmcomic_chapter_format, index + 1) : title;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.jm_detail, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem downloads = menu.findItem(R.id.jm_download_chapters);
        if (downloads != null) downloads.setVisible(downloadStateLoaded && !units.isEmpty());
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.jm_download_chapters) {
            selectChaptersToDownload();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void selectChaptersToDownload() {
        List<ReadingUnit> available = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int index = 0; index < units.size(); index++) {
            ReadingUnit unit = units.get(index);
            if (!canEnqueue(unit.key(), downloadTasks.get(unit.key()))) continue;
            available.add(unit);
            labels.add(unitTitle(unit, index));
        }
        if (available.isEmpty()) {
            showDownloadMessage(R.string.jmcomic_download_none_available);
            return;
        }
        Set<ReadingUnit> selected = new HashSet<>();
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.jmcomic_download_chapters)
            .setMultiChoiceItems(labels.toArray(new String[0]), null, (choice, index, checked) -> {
                ReadingUnit unit = available.get(index);
                if (checked) selected.add(unit);
                else selected.remove(unit);
                ((androidx.appcompat.app.AlertDialog) choice).getButton(DialogInterface.BUTTON_POSITIVE)
                    .setEnabled(!selected.isEmpty());
            })
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.start_download, (choice, which) -> {
                List<ReadingUnit> chapters = new ArrayList<>(available);
                chapters.retainAll(selected);
                enqueueChapters(chapters);
            })
            .show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(false);
    }

    private boolean canEnqueue(UnitKey unit, @Nullable SourceDownloadTask task) {
        return downloadStateLoaded && !pendingDownloads.contains(unit) && (task == null
            || task.state() == SourceDownloadTask.State.FAILED || task.state() == SourceDownloadTask.State.PAUSED);
    }

    private void enqueueChapters(List<ReadingUnit> selected) {
        Map<UnitKey, String> requests = new LinkedHashMap<>();
        for (ReadingUnit unit : selected) {
            if (!canEnqueue(unit.key(), downloadTasks.get(unit.key()))) continue;
            pendingDownloads.add(unit.key());
            String chapter = unitTitle(unit, units.indexOf(unit));
            requests.put(unit.key(), units.size() == 1 ? titleView.getText().toString()
                : getString(R.string.jmcomic_download_task_title, titleView.getText(), chapter));
            updateDownloadRow(unit.key());
        }
        if (requests.isEmpty()) return;
        DOWNLOAD_TASKS.execute(() -> {
            Map<UnitKey, SourceDownloadTask> accepted = new HashMap<>();
            AtomicBoolean queueFull = new AtomicBoolean();
            for (Map.Entry<UnitKey, String> request : requests.entrySet()) {
                try {
                    SourceDownloadTask task = SourceDownloadScheduler.enqueue(getApplicationContext(),
                        request.getKey(), request.getValue(), null);
                    if (task != null) accepted.put(request.getKey(), task);
                } catch (SourceDownloadTaskStore.QueueFullException failure) {
                    queueFull.set(true);
                    LogUtility.w("JM chapter download queue is full", failure);
                } catch (RuntimeException failure) {
                    LogUtility.w("Unable to enqueue JM chapter", failure);
                }
            }
            boolean capacityReached = queueFull.get();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                pendingDownloads.removeAll(requests.keySet());
                downloadTasks.putAll(accepted);
                for (UnitKey key : requests.keySet()) updateDownloadRow(key);
                if (started) {
                    refreshDownloads();
                    showDownloadMessage(accepted.size() == requests.size() ? R.string.download_added_to_queue
                        : capacityReached ? R.string.jmcomic_download_queue_full
                        : accepted.isEmpty() ? R.string.jmcomic_enqueue_failed : R.string.jmcomic_enqueue_partial_failure);
                }
            });
        });
    }

    private void refreshDownloads() {
        if (!started || units.isEmpty()) return;
        downloadHandler.removeCallbacks(pollDownloads);
        if (downloadRefreshRunning) {
            downloadRefreshRequested = true;
            return;
        }
        downloadRefreshRunning = true;
        WorkKey work = units.get(0).key().workKey();
        DOWNLOAD_TASKS.execute(() -> {
            List<SourceDownloadTask> tasks = null;
            try {
                SQLiteDatabase db = Database.getDatabase();
                if (db != null) tasks = SourceDownloadTaskStore.listForWork(db, work);
            } catch (RuntimeException failure) {
                LogUtility.w("Unable to read JM chapter download state", failure);
            }
            List<SourceDownloadTask> snapshots = tasks;
            runOnUiThread(() -> {
                downloadRefreshRunning = false;
                boolean refreshAgain = downloadRefreshRequested;
                downloadRefreshRequested = false;
                if (!started || isFinishing() || isDestroyed()) return;
                if (snapshots != null) bindDownloadTasks(snapshots);
                if (refreshAgain) refreshDownloads();
                else if (snapshots == null || !pendingDownloads.isEmpty() ||
                    downloadTasks.values().stream().anyMatch(JmDetailActivity::isActiveDownload)) {
                    downloadHandler.removeCallbacks(pollDownloads);
                    downloadHandler.postDelayed(pollDownloads, DOWNLOAD_REFRESH_MILLIS);
                }
            });
        });
    }

    private void bindDownloadTasks(List<SourceDownloadTask> snapshots) {
        Map<UnitKey, SourceDownloadTask> updated = new HashMap<>();
        for (SourceDownloadTask task : snapshots) updated.put(task.unitKey(), task);
        if (!downloadStateLoaded) {
            downloadStateLoaded = true;
            downloadTasks.putAll(updated);
            adapter.notifyItemRangeChanged(0, units.size());
            invalidateOptionsMenu();
            return;
        }
        Set<UnitKey> changed = new HashSet<>();
        for (ReadingUnit unit : units) {
            UnitKey key = unit.key();
            if (!sameDownloadDisplay(downloadTasks.get(key), updated.get(key))) changed.add(key);
        }
        downloadTasks.clear();
        downloadTasks.putAll(updated);
        for (UnitKey key : changed) updateDownloadRow(key);
    }

    private static boolean isActiveDownload(SourceDownloadTask task) {
        return task.state() == SourceDownloadTask.State.QUEUED
            || task.state() == SourceDownloadTask.State.DOWNLOADING;
    }

    private static boolean sameDownloadDisplay(@Nullable SourceDownloadTask previous,
                                               @Nullable SourceDownloadTask current) {
        if (previous == null || current == null) return previous == current;
        return previous.state() == current.state() && previous.completedPages() == current.completedPages()
            && previous.totalPages() == current.totalPages();
    }

    private void updateDownloadRow(UnitKey key) {
        ReadingUnit unit = findUnit(key);
        if (unit != null) adapter.notifyItemChanged(units.indexOf(unit));
    }

    private void showDownloadMessage(int message) {
        Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_SHORT).show();
    }

    @Nullable
    private String downloadStatus(UnitKey key, @Nullable SourceDownloadTask task) {
        if (pendingDownloads.contains(key)) return getString(R.string.jmcomic_download_queued);
        if (task == null) return null;
        switch (task.state()) {
            case QUEUED: return getString(R.string.jmcomic_download_queued);
            case DOWNLOADING:
                return task.totalPages() == 0 ? getString(R.string.jmcomic_download_in_progress)
                    : getString(R.string.jmcomic_download_progress, task.completedPages(), task.totalPages());
            case COMPLETE: return getString(R.string.state_download_complete);
            case PAUSED: return getString(R.string.download_stopped);
            case FAILED: return getString(R.string.download_failed);
            default: throw new IllegalStateException("Unsupported source download state");
        }
    }

    private void showError(@NonNull Throwable failure) {
        requestSignal = null;
        LogUtility.w("Unable to load JM album detail", failure);
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        retryButton.setVisibility(View.VISIBLE);
    }

    private void openReader(@NonNull ReadingUnit unit) {
        Intent intent = new Intent(this, JmReaderActivity.class);
        intent.putExtra(JmReaderActivity.EXTRA_WORK_ID, workId);
        intent.putExtra(JmReaderActivity.EXTRA_UNIT_ID, unit.key().nativeId());
        new WorkDetailRoute(unit.key().workKey(), unit.key(), null).writeTo(intent);
        String title = unit.title();
        if (title == null || title.trim().isEmpty()) {
            title = getString(R.string.jmcomic_chapter_format, units.indexOf(unit) + 1);
        }
        intent.putExtra(JmReaderActivity.EXTRA_UNIT_TITLE, title);
        ArrayList<String> unitIds = new ArrayList<>();
        ArrayList<String> unitTitles = new ArrayList<>();
        for (int index = 0; index < units.size(); index++) {
            ReadingUnit readingUnit = displayUnit(index);
            unitIds.add(readingUnit.key().nativeId());
            String unitTitle = readingUnit.title();
            unitTitles.add(unitTitle == null || unitTitle.trim().isEmpty()
                ? getString(R.string.jmcomic_chapter_format, units.indexOf(readingUnit) + 1) : unitTitle);
        }
        intent.putStringArrayListExtra(JmReaderActivity.EXTRA_UNIT_IDS, unitIds);
        intent.putStringArrayListExtra(JmReaderActivity.EXTRA_UNIT_TITLES, unitTitles);
        intent.putExtra(JmReaderActivity.EXTRA_UNIT_INDEX, displayIndex(unit));
        startActivity(intent);
    }

    private String formatCount(@Nullable Long count) {
        return count == null ? getString(R.string.unknown) : NumberFormat.getIntegerInstance().format(count);
    }

    private final class UnitAdapter extends RecyclerView.Adapter<UnitAdapter.UnitHolder> {
        @NonNull
        @Override
        public UnitHolder onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            return new UnitHolder(android.view.LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_jm_chapter, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull UnitHolder holder, int position) {
            ReadingUnit unit = displayUnit(position);
            String title = unitTitle(unit, units.indexOf(unit));
            holder.title.setText(title);
            ReadingPosition readingPosition = unitProgress.get(unit.key().nativeId());
            if (readingPosition != null) {
                holder.pages.setVisibility(View.VISIBLE);
                holder.pages.setText(unit.pageCount() == null
                    ? getString(R.string.jmcomic_page_number_format, readingPosition.page)
                    : getString(R.string.jmcomic_page_indicator, readingPosition.page, unit.pageCount()));
            } else if (unit.pageCount() != null) {
                holder.pages.setVisibility(View.VISIBLE);
                holder.pages.setText(getString(R.string.jmcomic_page_count_format, unit.pageCount()));
            } else {
                holder.pages.setVisibility(View.GONE);
            }
            holder.itemView.setOnClickListener(view -> openReader(unit));

            SourceDownloadTask task = downloadTasks.get(unit.key());
            String status = downloadStatus(unit.key(), task);
            holder.downloadState.setVisibility(status == null ? View.GONE : View.VISIBLE);
            holder.downloadState.setText(status);
            boolean actionable = canEnqueue(unit.key(), task);
            boolean complete = task != null && task.state() == SourceDownloadTask.State.COMPLETE;
            holder.download.setVisibility(actionable || complete ? View.VISIBLE : View.INVISIBLE);
            holder.download.setImageResource(complete ? R.drawable.ic_cover_check_circle : R.drawable.ic_cover_download);
            holder.download.setEnabled(actionable);
            holder.download.setImportantForAccessibility(actionable ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            holder.download.setContentDescription(actionable
                ? getString(R.string.jmcomic_download_chapter_action, title) : null);
            holder.download.setOnClickListener(actionable
                ? view -> enqueueChapters(Collections.singletonList(unit)) : null);
        }

        @Override public int getItemCount() { return units.size(); }

        final class UnitHolder extends RecyclerView.ViewHolder {
            final TextView title;
            final TextView pages;
            final TextView downloadState;
            final ImageView download;
            UnitHolder(@NonNull View itemView) {
                super(itemView);
                title = itemView.findViewById(R.id.jm_chapter_title);
                pages = itemView.findViewById(R.id.jm_chapter_pages);
                downloadState = itemView.findViewById(R.id.jm_chapter_download_state);
                download = itemView.findViewById(R.id.jm_chapter_download);
            }
        }
    }

}
