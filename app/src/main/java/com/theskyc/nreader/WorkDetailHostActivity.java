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
import android.widget.LinearLayout;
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
import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceDisabledException;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkDetailPreviewPage;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.components.directory.ReadingUnitAdapter;
import com.theskyc.nreader.adapters.WorkDetailPreviewAdapter;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.components.directory.ReadingUnitRow;
import com.theskyc.nreader.components.detail.WorkDetailHeaderPresentation;
import com.theskyc.nreader.components.detail.WorkDetailHeaderPresenter;
import com.theskyc.nreader.components.detail.WorkDetailLoaderRegistry;
import com.theskyc.nreader.components.detail.NhentaiWorkDetailMapper;
import com.theskyc.nreader.components.detail.NhentaiGalleryRepository;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.async.downloader.SourceDownloadScheduler;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Favorites;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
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

/** Host-owned work detail composition backed by the active source contract. */
public class WorkDetailHostActivity extends BaseActivity {
    public static final String EXTRA_WORK_ID = "jm.work_id";
    public static final String EXTRA_LEGACY_NH_ROUTE = "detail.legacy_nh_route";
    public static final String EXTRA_TITLE = "jm.title";
    public static final String EXTRA_COVER_URL = "jm.cover_url";
    private static final String WORK_ID_STATE = "jm.detail.work_id";
    private static final String WORK_SOURCE_STATE = "detail.source_id";
    private static final String WORK_NATIVE_ID_STATE = "detail.work_id";
    private static final String REQUESTED_UNIT_DEFAULT_STATE = "detail.requested_unit_default";
    private static final String REQUESTED_UNIT_ID_STATE = "detail.requested_unit_id";
    private static final String REQUESTED_PAGE_STATE = "detail.requested_page";
    private static final String REQUESTED_UNIT_OPENED_STATE = "detail.requested_unit_opened";
    private static final String REVERSE_CHAPTERS_STATE = "detail.reverse_chapters";
    private static final String DESCRIPTION_EXPANDED_STATE = "detail.description_expanded";
    private static final String LOCAL_FALLBACK_STATE = "detail.local_fallback";
    private static final String CHAPTER_ANCHOR_ID_STATE = "detail.chapter_anchor_id";
    private static final String CHAPTER_ANCHOR_POSITION_STATE = "detail.chapter_anchor_position";
    private static final String CHAPTER_ANCHOR_OFFSET_STATE = "detail.chapter_anchor_offset";
    private static final ExecutorService REQUESTS = Executors.newSingleThreadExecutor();
    private static final ExecutorService DOWNLOAD_TASKS = Executors.newSingleThreadExecutor();
    private static final long DOWNLOAD_REFRESH_MILLIS = 1500L;

    private final AtomicInteger generation = new AtomicInteger();
    private final List<ReadingUnit> units = new ArrayList<>();
    private final Map<UnitKey, ReadingPosition> unitProgress = new HashMap<>();
    private final Map<UnitKey, SourceDownloadTask> downloadTasks = new HashMap<>();
    private final Set<UnitKey> pendingDownloads = new HashSet<>();
    private final Handler downloadHandler = new Handler(Looper.getMainLooper());
    private final Runnable pollDownloads = this::refreshDownloads;
    private boolean downloadStateLoaded;
    private boolean started;
    private boolean downloadRefreshRunning;
    private boolean downloadRefreshRequested;
    private WorkKey workKey;
    private boolean usingLocalFallback;
    private boolean detailLoadedFromLocal;
    private long historyOpenedAt;
    private long historyGeneration;
    private boolean localFavorite;
    private boolean favoriteMutationRunning;
    @Nullable private CancellationSignal favoriteMutationSignal;
    private DirectorySnapshot.WorkShape workShape = DirectorySnapshot.WorkShape.UNKNOWN;
    @Nullable private UnitKey requestedUnit;
    @Nullable private Integer requestedPage;
    private boolean requestedUnitOpened;
    @Nullable private RecyclerView previewRecycler;
    @Nullable private LinearLayoutManager previewLayoutManager;
    private int restoredPreviewPosition;
    private int restoredPreviewOffset;
    private boolean restorePreviewPosition;
    private WorkDetailLoaderRegistry detailLoaders;
    private ReadingUnitAdapter adapter;
    private TextView titleView;
    private TextView descriptionView;
    private TextView authorsView;
    private TextView tagsView;
    private TextView categoriesView;
    private MaterialButton readFromStartButton;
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
    @Nullable private CancellationSignal requestSignal;

    @Override protected int getPortraitColumnCount() { return 1; }
    @Override protected int getLandscapeColumnCount() { return 1; }
    @Override protected void changeLayout(boolean landscape) { }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_work_detail);
        WorkDetailHeaderPresenter.bindActions(findViewById(R.id.master), null, null, false);
        detailLoaders = BundledSources.workDetailLoaders(this);
        WorkDetailRoute detailRoute = WorkDetailRoute.readFrom(getIntent());
        workKey = savedInstanceState == null
            ? detailRoute != null ? detailRoute.workKey()
                : legacyWorkKey(getIntent().getStringExtra(EXTRA_WORK_ID),
                    getIntent().getBooleanExtra(EXTRA_LEGACY_NH_ROUTE, false))
            : restoredWorkKey(savedInstanceState);
        if (savedInstanceState == null && detailRoute != null) {
            requestedUnit = detailRoute.requestedUnit();
            requestedPage = detailRoute.requestedPage();
        } else if (savedInstanceState != null) {
            requestedUnit = restoredRequestedUnit(savedInstanceState, workKey);
            requestedPage = savedInstanceState.containsKey(REQUESTED_PAGE_STATE)
                ? savedInstanceState.getInt(REQUESTED_PAGE_STATE) : null;
            if (requestedPage != null && requestedPage < 1) requestedPage = null;
            requestedUnitOpened = savedInstanceState.getBoolean(REQUESTED_UNIT_OPENED_STATE);
        }
        boolean localRoute = getIntent().getBooleanExtra(getPackageName() + ".ISLOCAL", false);
        if (savedInstanceState == null) {
            historyGeneration = Queries.HistoryTable.generation();
            int galleryId = nhentaiGalleryId();
            if (!localRoute && galleryId > 0) {
                historyOpenedAt = Queries.HistoryTable.addGallery(SimpleGallery.historyEntry(
                    "", galleryId));
            }
        } else {
            historyOpenedAt = savedInstanceState.getLong("detail.history_opened_at");
            historyGeneration = savedInstanceState.getLong("detail.history_generation");
            usingLocalFallback = savedInstanceState.getBoolean(LOCAL_FALLBACK_STATE);
            detailLoadedFromLocal = getIntent().getBooleanExtra(getPackageName() + ".ISLOCAL", false)
                || usingLocalFallback;
            restorePreviewPosition = workKey != null
                && workKey.sourceId().value().equals(savedInstanceState.getString("detail.preview_source"))
                && workKey.nativeId().equals(savedInstanceState.getString("detail.preview_work"));
            restoredPreviewPosition = Math.max(0,
                savedInstanceState.getInt("detail.preview_position", 0));
            restoredPreviewOffset = savedInstanceState.getInt("detail.preview_offset", 0);
        }
        reverseChapters = savedInstanceState != null && savedInstanceState.getBoolean(REVERSE_CHAPTERS_STATE);
        descriptionExpanded = savedInstanceState != null
            && savedInstanceState.getBoolean(DESCRIPTION_EXPANDED_STATE);
        RecyclerView preview = findViewById(R.id.work_detail_preview_pages);
        if (preview != null) {
            LinearLayoutManager previewManager = new LinearLayoutManager(this,
                LinearLayoutManager.HORIZONTAL, false);
            preview.setLayoutManager(previewManager);
            previewRecycler = preview;
            previewLayoutManager = previewManager;
        }
        if (savedInstanceState != null) {
            restoreChapterId = savedInstanceState.getString(CHAPTER_ANCHOR_ID_STATE);
            restoreChapterPosition = savedInstanceState.getInt(CHAPTER_ANCHOR_POSITION_STATE,
                RecyclerView.NO_POSITION);
            restoreChapterOffset = savedInstanceState.getInt(CHAPTER_ANCHOR_OFFSET_STATE, 0);
        }
        Toolbar toolbar = findViewById(R.id.work_detail_toolbar);
        SourceDescriptor sourceDescriptor = workKey == null ? null
            : BundledSources.registry().find(workKey.sourceId());
        if (sourceDescriptor != null)
            toolbar.setTitle(sourceDescriptor.displayNameResource());
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());

        titleView = findViewById(R.id.gallery_title);
        TextView workIdView = findViewById(R.id.id_num);
        if (workIdView != null && workKey != null && SourceId.JMCOMIC.equals(workKey.sourceId())) {
            workIdView.setText(workKey.nativeId());
            workIdView.setVisibility(View.VISIBLE);
            workIdView.setContentDescription(workKey.nativeId());
            workIdView.setOnClickListener(view -> {
                android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                        getString(R.string.id_copied_to_clipboard), workKey.nativeId()));
                    Snackbar.make(findViewById(R.id.master), R.string.id_copied_to_clipboard,
                        Snackbar.LENGTH_SHORT).show();
                }
            });
        } else if (workIdView != null) {
            workIdView.setVisibility(View.GONE);
        }
        descriptionView = findViewById(R.id.work_detail_description);
        descriptionToggle = findViewById(R.id.work_detail_description_toggle);
        chapterOrderSwitch = findViewById(R.id.work_detail_chapter_order);
        authorsView = findViewById(R.id.work_detail_authors);
        tagsView = findViewById(R.id.work_detail_tags);
        categoriesView = findViewById(R.id.work_detail_categories);
        readFromStartButton = findViewById(R.id.gallery_read_from_start);
        if (readFromStartButton != null) {
            readFromStartButton.setOnClickListener(view -> {
                if (!units.isEmpty()) openReader(displayUnit(0));
            });
        }
        coverView = findViewById(R.id.gallery_cover);
        stateView = findViewById(R.id.work_detail_state);
        progress = findViewById(R.id.work_detail_progress);
        errorView = findViewById(R.id.work_detail_error);
        retryButton = findViewById(R.id.work_detail_retry);
        recycler = findViewById(R.id.work_detail_units);
        masterLayout = (ViewGroup) stateView;
        layoutManager = new LinearLayoutManager(this);
        recycler.setLayoutManager(layoutManager);
        adapter = new ReadingUnitAdapter(new ReadingUnitAdapter.RowProvider() {
            @Override public int size() { return units.size(); }
            @NonNull @Override public ReadingUnitRow rowAt(int position) { return rowFor(position); }
        }, row -> {
            ReadingUnit unit = findUnit(row.key());
            if (unit != null) openReader(unit);
        }, row -> {
            ReadingUnit unit = findUnit(row.key());
            if (unit != null) enqueueChapters(Collections.singletonList(unit));
        });
        recycler.setAdapter(adapter);
        retryButton.setOnClickListener(view -> loadDetail());
        View favoriteButton = findViewById(R.id.favorite_manager);
        if (favoriteButton != null)
            favoriteButton.setOnClickListener(view -> toggleLocalFavorite());
        String initialTitle = getIntent().getStringExtra(EXTRA_TITLE);
        if (initialTitle != null) titleView.setText(initialTitle);
        String coverUrl = getIntent().getStringExtra(EXTRA_COVER_URL);
        if (coverUrl != null) loadCover(coverUrl);
        descriptionToggle.setOnClickListener(view -> toggleDescription());
        chapterOrderSwitch.setChecked(reverseChapters);
        chapterOrderSwitch.setOnCheckedChangeListener((button, checked) -> setChapterOrder(checked));
        if (workKey == null) {
            showError(new IllegalArgumentException("Work identifier is missing"));
        } else {
            loadDetail();
        }
    }

    private LinearLayoutManager layoutManager;

    @Nullable
    private static WorkKey restoredWorkKey(@NonNull Bundle state) {
        String sourceId = state.getString(WORK_SOURCE_STATE);
        String nativeId = state.getString(WORK_NATIVE_ID_STATE);
        if (sourceId != null && nativeId != null) {
            try {
                return new WorkKey(SourceId.of(sourceId), nativeId);
            } catch (IllegalArgumentException invalidKey) {
                return null;
            }
        }
        return legacyWorkKey(state.getString(WORK_ID_STATE), false);
    }

    @Nullable
    private static WorkKey legacyWorkKey(@Nullable String nativeId, boolean nhentai) {
        if (nativeId == null || nativeId.trim().isEmpty()) return null;
        try {
            return new WorkKey(nhentai ? SourceId.NHENTAI : SourceId.JMCOMIC, nativeId);
        } catch (IllegalArgumentException invalidKey) {
            return null;
        }
    }

    @Nullable
    private static UnitKey restoredRequestedUnit(@NonNull Bundle state, @Nullable WorkKey workKey) {
        if (workKey == null || !state.containsKey(REQUESTED_UNIT_DEFAULT_STATE)) return null;
        if (state.getBoolean(REQUESTED_UNIT_DEFAULT_STATE)) {
            if (state.containsKey(REQUESTED_UNIT_ID_STATE)) return null;
            return UnitKey.defaultUnit(workKey);
        }
        String nativeId = state.getString(REQUESTED_UNIT_ID_STATE);
        if (nativeId == null) return null;
        try {
            return UnitKey.nativeUnit(workKey, nativeId);
        } catch (IllegalArgumentException invalidUnit) {
            return null;
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong("detail.history_opened_at", historyOpenedAt);
        outState.putLong("detail.history_generation", historyGeneration);
        if (workKey != null) {
            outState.putString(WORK_SOURCE_STATE, workKey.sourceId().value());
            outState.putString(WORK_NATIVE_ID_STATE, workKey.nativeId());
            if (SourceId.JMCOMIC.equals(workKey.sourceId()))
                outState.putString(WORK_ID_STATE, workKey.nativeId());
        }
        if (requestedUnit != null) {
            outState.putBoolean(REQUESTED_UNIT_DEFAULT_STATE, requestedUnit.isDefaultUnit());
            if (!requestedUnit.isDefaultUnit())
                outState.putString(REQUESTED_UNIT_ID_STATE, requestedUnit.nativeId());
            if (requestedPage != null) outState.putInt(REQUESTED_PAGE_STATE, requestedPage);
        }
        outState.putBoolean(REQUESTED_UNIT_OPENED_STATE, requestedUnitOpened);
        outState.putBoolean(LOCAL_FALLBACK_STATE, usingLocalFallback);
        outState.putBoolean(REVERSE_CHAPTERS_STATE, reverseChapters);
        outState.putBoolean(DESCRIPTION_EXPANDED_STATE, descriptionExpanded);
        if (previewRecycler != null && previewLayoutManager != null && workKey != null) {
            int position = previewLayoutManager.findFirstVisibleItemPosition();
            View previewFirst = position < 0 ? null : previewLayoutManager.findViewByPosition(position);
            outState.putInt("detail.preview_position", Math.max(0, position));
            outState.putInt("detail.preview_offset", previewFirst == null ? 0
                : previewLayoutManager.getDecoratedTop(previewFirst) - previewRecycler.getPaddingTop());
            outState.putString("detail.preview_source", workKey.sourceId().value());
            outState.putString("detail.preview_work", workKey.nativeId());
        }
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
        signal = favoriteMutationSignal;
        if (signal != null) signal.cancel();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        invalidateOptionsMenu();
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
            WorkDetailContent detail;
            try {
                WorkDetailContent loaded = loadWorkDetail(signal);
                detail = loaded;
                detailLoadedFromLocal = getIntent().getBooleanExtra(getPackageName() + ".ISLOCAL", false);
                if (loaded == null) throw new IOException("Work detail was not found");
            } catch (IOException | RuntimeException failure) {
                LocalGallery localFallback = findLocalFallback(signal);
                if (localFallback != null) {
                    detail = NhentaiWorkDetailMapper.toContent(workKey, localFallback);
                    usingLocalFallback = true;
                    detailLoadedFromLocal = true;
                } else {
                runOnUiThread(() -> {
                    if (requestGeneration == generation.get() && !isFinishing() && !isDestroyed()) {
                        showError(failure);
                        if (failure instanceof SourceDisabledException) {
                            errorView.setText(R.string.source_disabled_remote_access);
                            retryButton.setText(R.string.source_management_title);
                            retryButton.setOnClickListener(view -> startActivity(new Intent(
                                this, com.theskyc.nreader.components.SourceManagementActivity.class)));
                        }
                    }
                });
                return;
                }
            }
            WorkDetailContent loadedDetail = detail;
            runOnUiThread(() -> {
                if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
                requestSignal = null;
                WorkDetailHeaderPresenter.bindTitle(findViewById(R.id.master), loadedDetail.title());
                if (!detailLoadedFromLocal && SourceId.NHENTAI.equals(workKey.sourceId())) {
                    if (historyOpenedAt > 0) {
                        Gallery seeded = loadSeedGallery();
                        if (seeded != null) Queries.HistoryTable.updateMetadata(
                            seeded.toSimpleGallery(), historyGeneration, historyOpenedAt);
                    } else if (historyGeneration == Queries.HistoryTable.generation()
                        && nhentaiGalleryId() > 0) {
                        historyOpenedAt = Queries.HistoryTable.addGallery(SimpleGallery.historyEntry(
                            loadedDetail.title(), nhentaiGalleryId()));
                    }
                }
                bindDescription(loadedDetail.description());
                if (loadedDetail.coverUrl() != null) loadCover(loadedDetail.coverUrl());
                bindMetadata(authorsView, loadedDetail.contributors(), R.string.work_detail_artists_label, ", ");
                bindMetadata(tagsView, loadedDetail.tags(), R.string.work_detail_tags_label, " · ");
                bindMetadata(categoriesView, loadedDetail.categories(), R.string.work_detail_category_label, " · ");
                bindPreviewSection(loadedDetail.previewPages(), requestGeneration);
                WorkDetailHeaderPresenter.bind(findViewById(R.id.master),
                    new WorkDetailHeaderPresentation(loadedDetail.title(), loadedDetail.summaryFacts(), null, null, false));
                int oldSize = units.size();
                units.clear();
                if (oldSize > 0) adapter.notifyItemRangeRemoved(0, oldSize);
                int start = units.size();
                units.addAll(loadedDetail.directory().units());
                adapter.notifyItemRangeInserted(start, units.size() - start);
                if (detailLoadedFromLocal) loadLocalCover();
                workShape = loadedDetail.directory().workShape();
                restoreChapterPosition();
                boolean serialized = isSerializedWork();
                chapterOrderSwitch.setVisibility(serialized && units.size() > 1 ? View.VISIBLE : View.GONE);
                if (!units.isEmpty()) {
                    ReadingUnit firstUnit = displayUnit(0);
                    String readLabel = getString(R.string.gallery_start_reading);
                    bindHeaderActions(new WorkDetailHeaderPresentation.Action(readLabel, readLabel,
                        true, view -> openReader(firstUnit)), null);
                }
                stateView.setVisibility(View.GONE);
                bindLocalFavoriteState();
                recycler.setVisibility(serialized ? View.VISIBLE : View.GONE);
                invalidateOptionsMenu();
                loadReadingProgress(requestGeneration);
                refreshDownloads();
                openRequestedUnitIfReady();
            });
        });
    }

    private void bindPreviewSection(@NonNull List<WorkDetailPreviewPage> previewPages,
                                    int requestGeneration) {
        LinearLayout section = findViewById(R.id.work_detail_preview_section);
        RecyclerView preview = findViewById(R.id.work_detail_preview_pages);
        if (section == null || preview == null || previewPages.isEmpty()) {
            if (section != null) section.setVisibility(View.GONE);
            previewRecycler = null;
            previewLayoutManager = null;
            return;
        }
        LinearLayoutManager manager = new LinearLayoutManager(this,
            LinearLayoutManager.HORIZONTAL, false);
        preview.setLayoutManager(manager);
        preview.setAdapter(new WorkDetailPreviewAdapter(previewPages, page -> {
            if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
            UnitKey unit = UnitKey.defaultUnit(workKey);
            ReadingUnit readingUnit = findUnit(unit);
            if (readingUnit != null) openReader(readingUnit, Math.toIntExact(page));
        }));
        section.setVisibility(View.VISIBLE);
        previewRecycler = preview;
        previewLayoutManager = manager;
        if (restorePreviewPosition) {
            manager.scrollToPositionWithOffset(
                Math.min(restoredPreviewPosition, previewPages.size() - 1), restoredPreviewOffset);
            restorePreviewPosition = false;
        }
    }

    @Nullable
    private Gallery loadSeedGallery() {
        try {
            Intent intent = getIntent();
            Object value;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU)
                value = intent.getParcelableExtra(getPackageName() + ".GALLERY", Gallery.class);
            else {
                //noinspection deprecation
                value = intent.getParcelableExtra(getPackageName() + ".GALLERY");
            }
            return value instanceof Gallery ? (Gallery) value : null;
        } catch (RuntimeException invalidPayload) {
            return null;
        }
    }

    private void bindLocalFavoriteState() {
        View favoriteButton = findViewById(R.id.favorite_manager);
        if (favoriteButton == null) return;
        int galleryId = nhentaiGalleryId();
        if (galleryId == 0 || detailLoadedFromLocal) {
            favoriteButton.setVisibility(View.GONE);
            return;
        }
        localFavorite = Queries.FavoriteTable.isFavorite(galleryId);
        favoriteButton.setContentDescription(getString(R.string.favorite_action_local_accessibility));
        favoriteButton.setSelected(localFavorite);
        favoriteButton.setEnabled(!favoriteMutationRunning);
        ((ImageView) favoriteButton).setImageResource(localFavorite
            ? R.drawable.ic_favorite : R.drawable.ic_favorite_border);
    }

    private void toggleLocalFavorite() {
        if (nhentaiGalleryId() == 0 || detailLoadedFromLocal || favoriteMutationRunning) return;
        favoriteMutationRunning = true;
        bindLocalFavoriteState();
        CancellationSignal signal = new CancellationSignal();
        favoriteMutationSignal = signal;
        int requestGeneration = generation.get();
        REQUESTS.execute(() -> {
            Throwable failure = null;
            boolean savedFavorite = localFavorite;
            try {
                Gallery gallery = loadSeedGallery();
                if (gallery == null) gallery = new NhentaiGalleryRepository(getApplicationContext())
                    .load(workKey.nativeId(), signal);
                signal.throwIfCanceled();
                savedFavorite = Queries.FavoriteTable.isFavorite(gallery.getId());
                if (savedFavorite) Favorites.removeFavorite(gallery);
                else Favorites.addFavorite(gallery);
                savedFavorite = !savedFavorite;
            } catch (IOException | RuntimeException operationFailure) {
                failure = operationFailure;
            }
            Throwable operationFailure = failure;
            boolean result = savedFavorite;
            runOnUiThread(() -> {
                if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
                favoriteMutationSignal = null;
                favoriteMutationRunning = false;
                if (operationFailure == null) localFavorite = result;
                bindLocalFavoriteState();
                if (operationFailure instanceof IOException)
                    Snackbar.make(findViewById(R.id.master), R.string.unable_to_connect_to_the_site,
                        Snackbar.LENGTH_SHORT).show();
                else if (operationFailure != null)
                    Snackbar.make(findViewById(R.id.master), R.string.failed,
                        Snackbar.LENGTH_SHORT).show();
            });
        });
    }

    private int nhentaiGalleryId() {
        if (workKey == null || !SourceId.NHENTAI.equals(workKey.sourceId())) return 0;
        try {
            int galleryId = Integer.parseInt(workKey.nativeId());
            return galleryId > 0 && galleryId <= 999999999 ? galleryId : 0;
        } catch (NumberFormatException invalidId) {
            return 0;
        }
    }

    @Nullable
    private WorkDetailContent loadWorkDetail(@NonNull CancellationSignal signal) throws IOException {
        return detailLoaders.load(workKey, signal, getIntent());
    }

    @Nullable
    private LocalGallery findLocalFallback(@NonNull CancellationSignal signal) {
        if (!SourceId.NHENTAI.equals(workKey.sourceId())) return null;
        final int galleryId;
        try {
            galleryId = Integer.parseInt(workKey.nativeId());
        } catch (NumberFormatException invalidId) {
            return null;
        }
        if (galleryId <= 0) return null;
        signal.throwIfCanceled();
        java.io.File folder = com.theskyc.nreader.settings.Global.findGalleryFolder(
            getApplicationContext(), galleryId);
        signal.throwIfCanceled();
        if (folder == null || !folder.isDirectory()) return null;
        LocalGallery local = new LocalGallery(folder);
        if (!local.isValid() || local.getId() != galleryId) return null;
        if (!isManagedLocalCopy(folder, galleryId, signal)) return null;
        return local;
    }

    private boolean isManagedLocalCopy(@NonNull java.io.File folder, int galleryId,
                                       @NonNull CancellationSignal signal) {
        try {
            java.nio.file.Path candidate = folder.getCanonicalFile().toPath();
            for (java.io.File root : com.theskyc.nreader.settings.Global.getUsableFolders(getApplicationContext())) {
                signal.throwIfCanceled();
                java.io.File downloadRoot = new java.io.File(
                    new java.io.File(root, com.theskyc.nreader.settings.Global.MAINFOLDER_NAME),
                    com.theskyc.nreader.settings.Global.DOWNLOADFOLDER_NAME);
                if (candidate.startsWith(downloadRoot.getCanonicalFile().toPath())
                    && candidate.resolve("." + galleryId).toFile().isFile()) return true;
            }
        } catch (java.io.IOException | RuntimeException invalidPath) {
            return false;
        }
        return false;
    }

    private void loadLocalCover() {
        int galleryId = nhentaiGalleryId();
        if (units.isEmpty() || galleryId == 0) return;
        java.io.File folder = com.theskyc.nreader.settings.Global.findGalleryFolder(
            getApplicationContext(), galleryId);
        if (folder == null || !isManagedLocalCopy(folder, galleryId, new CancellationSignal())) return;
        LocalGallery local = new LocalGallery(folder);
        java.io.File cover = local.getPage(1);
        if (cover == null || !cover.isFile()) return;
        coverView.setVisibility(View.VISIBLE);
        RequestManager images = GlideX.with(coverView);
        if (images != null) images.load(cover).centerCrop()
            .placeholder(R.drawable.ic_image_placeholder)
            .error(R.drawable.ic_image_placeholder).into(coverView);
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
        if (descriptionView == null || description == null || description.trim().isEmpty()) {
            if (descriptionView != null) descriptionView.setVisibility(View.GONE);
            descriptionToggle.setVisibility(View.GONE);
            return;
        }
        descriptionView.setText(android.text.Html.fromHtml(description,
            android.text.Html.FROM_HTML_MODE_COMPACT));
        descriptionView.setMaxLines(descriptionExpanded ? Integer.MAX_VALUE : 3);
        descriptionView.setVisibility(View.VISIBLE);
        descriptionToggle.setText(descriptionExpanded ? R.string.comment_show_less : R.string.comment_show_more);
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
        descriptionToggle.setText(descriptionExpanded ? R.string.comment_show_less : R.string.comment_show_more);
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
        if (view == null) return;
        if (values.isEmpty()) {
            view.setVisibility(View.GONE);
            return;
        }
        view.setText(getString(formatResource, android.text.TextUtils.join(separator, values)));
        view.setVisibility(View.VISIBLE);
    }

    private void loadReadingProgress(int requestGeneration) {
        if (workKey == null) return;
        ReadingProgress.loadForWork(workKey, positions -> runOnUiThread(() -> {
            if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
            unitProgress.clear();
            for (ReadingProgress.UnitSnapshot snapshot : positions) {
                unitProgress.put(snapshot.unitKey, snapshot.position);
            }
            adapter.notifyDataSetChanged();
            if (!units.isEmpty()) bindStartReadingAction();
            ReadingProgress.UnitSnapshot latest = positions.isEmpty() ? null : positions.get(0);
            if (latest == null) return;
            ReadingUnit latestUnit = findUnit(latest.unitKey);
            if (latestUnit == null) {
                bindStartReadingAction();
                return;
            }
            if (!isSerializedWork()) {
                String continueLabel = getString(R.string.gallery_continue_page, latest.position.page);
                readFromStartButton.setVisibility(View.VISIBLE);
                bindHeaderActions(new WorkDetailHeaderPresentation.Action(continueLabel, continueLabel,
                    true, view -> openReader(latestUnit)), null);
                return;
            }
            int unitIndex = units.indexOf(latestUnit);
            String title = unitTitle(latestUnit, unitIndex);
            String page = getString(R.string.jmcomic_page_number_format, latest.position.page);
            String continueLabel = getString(R.string.jmcomic_continue_at_format, title, page);
            ReadingUnit firstUnit = displayUnit(0);
            WorkDetailHeaderPresentation.Action secondary = !firstUnit.key().equals(latestUnit.key())
                ? new WorkDetailHeaderPresentation.Action(getString(R.string.gallery_read_from_start),
                    getString(R.string.gallery_read_from_start), true, view -> openReader(firstUnit))
                : null;
            readFromStartButton.setVisibility(View.GONE);
            bindHeaderActions(new WorkDetailHeaderPresentation.Action(continueLabel, continueLabel,
                true, view -> openReader(latestUnit)), secondary);
        }));
    }

    private void bindStartReadingAction() {
        if (units.isEmpty()) return;
        readFromStartButton.setVisibility(View.GONE);
        ReadingUnit firstUnit = displayUnit(0);
        String readLabel = getString(R.string.gallery_start_reading);
        bindHeaderActions(new WorkDetailHeaderPresentation.Action(readLabel, readLabel,
            true, view -> openReader(firstUnit)), null);
    }

    private void bindHeaderActions(@Nullable WorkDetailHeaderPresentation.Action primary,
                                   @Nullable WorkDetailHeaderPresentation.Action secondary) {
        WorkDetailHeaderPresenter.bindActions(findViewById(R.id.master), primary, secondary, false);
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
        if (!isSerializedWork()) return titleView.getText().toString();
        return title == null || title.trim().isEmpty()
            ? getString(unit.kind() == ReadingUnit.Kind.CHAPTER
                ? R.string.work_detail_chapter_number : R.string.work_detail_unit_number, index + 1) : title;
    }

    private boolean isSerializedWork() {
        return workShape == DirectorySnapshot.WorkShape.SERIALIZED;
    }

    @NonNull
    private ReadingUnitRow rowFor(int displayPosition) {
        ReadingUnit unit = displayUnit(displayPosition);
        String title = unitTitle(unit, units.indexOf(unit));
        ReadingPosition position = unitProgress.get(unit.key());
        String progressText = null;
        if (position != null) {
            progressText = unit.pageCount() == null
                ? getString(R.string.jmcomic_page_number_format, position.page)
                : getString(R.string.reader_page_indicator, position.page, unit.pageCount());
        } else if (unit.pageCount() != null) {
            progressText = getString(R.string.jmcomic_page_count_format, unit.pageCount());
        }
        SourceDownloadTask task = downloadTasks.get(unit.key());
        boolean complete = task != null && task.state() == SourceDownloadTask.State.COMPLETE;
        boolean available = canEnqueue(unit.key(), task);
        ReadingUnitRow.DownloadAction downloadAction = available
            ? ReadingUnitRow.DownloadAction.DOWNLOAD
            : complete ? ReadingUnitRow.DownloadAction.COMPLETE : ReadingUnitRow.DownloadAction.HIDDEN;
        String actionLabel = available
            ? getString(R.string.jmcomic_download_chapter_action, title) : null;
        return new ReadingUnitRow(unit.key(), title, progressText, downloadStatus(unit.key(), task),
            downloadAction, actionLabel);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.work_detail, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem manualBookmark = menu.findItem(R.id.manual_bookmark);
        if (manualBookmark != null) manualBookmark.setVisible(manualBookmarkPage() > 0);
        MenuItem downloads = menu.findItem(R.id.work_detail_download_units);
        if (downloads != null) {
            downloads.setVisible(downloadStateLoaded && !units.isEmpty());
            downloads.setTitle(isSerializedWork()
                ? R.string.work_detail_download_units : R.string.download_gallery);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.manual_bookmark) {
            int page = manualBookmarkPage();
            if (page > 0 && units.size() == 1) openReader(units.get(0), page);
            return true;
        }
        if (item.getItemId() == R.id.work_detail_download_units) {
            selectChaptersToDownload();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private int manualBookmarkPage() {
        if (workKey == null || !SourceId.NHENTAI.equals(workKey.sourceId())
            || !isStandaloneWork() || !workKey.nativeId().matches("[1-9][0-9]{0,8}")) return 0;
        int page = Queries.ResumeTable.pageFromId(Integer.parseInt(workKey.nativeId()));
        return page > 0 ? page : 0;
    }

    private boolean isStandaloneWork() {
        return workShape == DirectorySnapshot.WorkShape.STANDALONE
            && units.size() == 1 && units.get(0).key().isDefaultUnit();
    }

    private void selectChaptersToDownload() {
        if (!isSerializedWork()) {
            if (!units.isEmpty()) enqueueChapters(Collections.singletonList(units.get(0)));
            return;
        }
        List<ReadingUnit> available = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int index = 0; index < units.size(); index++) {
            ReadingUnit unit = units.get(index);
            if (!canEnqueue(unit.key(), downloadTasks.get(unit.key()))) continue;
            available.add(unit);
            labels.add(unitTitle(unit, index));
        }
        if (available.isEmpty()) {
            showDownloadMessage(R.string.work_detail_no_download_units_available);
            return;
        }
        Set<ReadingUnit> selected = new HashSet<>();
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.work_detail_download_units)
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
                    LogUtility.w("Work-unit download queue is full", failure);
                } catch (RuntimeException failure) {
                    LogUtility.w("Unable to enqueue work unit", failure);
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
                LogUtility.w("Unable to read work-unit download state", failure);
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
                    downloadTasks.values().stream().anyMatch(WorkDetailHostActivity::isActiveDownload)) {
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
        LogUtility.w("Unable to load work detail", failure);
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        retryButton.setVisibility(View.VISIBLE);
    }

    private void openReader(@NonNull ReadingUnit unit) {
        openReader(unit, null);
    }

    private void openRequestedUnitIfReady() {
        if (requestedUnit == null || requestedUnitOpened) return;
        ReadingUnit unit = findUnit(requestedUnit);
        requestedUnit = null;
        if (unit == null) {
            requestedPage = null;
            return;
        }
        Integer page = requestedPage;
        requestedPage = null;
        requestedUnitOpened = true;
        openReader(unit, page);
    }

    private void openReader(@NonNull ReadingUnit unit, @Nullable Integer requestedPage) {
        Intent intent = new Intent(this, ReaderActivity.class);
        if (detailLoadedFromLocal && SourceId.NHENTAI.equals(workKey.sourceId()))
            intent.putExtra(ReaderActivity.EXTRA_LOCAL_NH_COPY, true);
        intent.putExtra(ReaderActivity.EXTRA_WORK_ID, unit.key().workKey().nativeId());
        if (unit.key().isDefaultUnit()) intent.removeExtra(ReaderActivity.EXTRA_UNIT_ID);
        else intent.putExtra(ReaderActivity.EXTRA_UNIT_ID, unit.key().nativeId());
        new WorkDetailRoute(unit.key().workKey(), unit.key(), requestedPage).writeTo(intent);
        String title = unit.title();
        if (title == null || title.trim().isEmpty()) {
            title = unit.key().isDefaultUnit() ? titleView.getText().toString()
                : getString(unit.kind() == ReadingUnit.Kind.CHAPTER
                    ? R.string.work_detail_chapter_number : R.string.work_detail_unit_number,
                    units.indexOf(unit) + 1);
        }
        intent.putExtra(ReaderActivity.EXTRA_UNIT_TITLE, title);
        if (isSerializedWork()) {
            ArrayList<String> unitIds = new ArrayList<>();
            ArrayList<String> unitTitles = new ArrayList<>();
            for (int index = 0; index < units.size(); index++) {
                ReadingUnit readingUnit = displayUnit(index);
                unitIds.add(readingUnit.key().nativeId());
                String unitTitle = readingUnit.title();
                unitTitles.add(unitTitle == null || unitTitle.trim().isEmpty()
                    ? getString(readingUnit.kind() == ReadingUnit.Kind.CHAPTER
                        ? R.string.work_detail_chapter_number : R.string.work_detail_unit_number,
                        units.indexOf(readingUnit) + 1) : unitTitle);
            }
            intent.putStringArrayListExtra(ReaderActivity.EXTRA_UNIT_IDS, unitIds);
            intent.putStringArrayListExtra(ReaderActivity.EXTRA_UNIT_TITLES, unitTitles);
            intent.putExtra(ReaderActivity.EXTRA_UNIT_INDEX, displayIndex(unit));
        }
        startActivity(intent);
    }

}
