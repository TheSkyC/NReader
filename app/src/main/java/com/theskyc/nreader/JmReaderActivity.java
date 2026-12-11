// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.RequestManager;
import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.source.jm.JmChapterAccessPlan;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.reader.JmComicReaderPageAcquirer;
import com.theskyc.nreader.components.reader.ReaderPage;
import com.theskyc.nreader.components.reader.ReaderSession;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.files.SourceDownloadFiles;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** JM chapter reader backed by the source-pinned reader session. */
public final class JmReaderActivity extends BaseActivity {
    public static final String EXTRA_WORK_ID = "jm.reader.work_id";
    public static final String EXTRA_UNIT_ID = "jm.reader.unit_id";
    public static final String EXTRA_UNIT_TITLE = "jm.reader.unit_title";
    public static final String EXTRA_UNIT_IDS = "jm.reader.unit_ids";
    public static final String EXTRA_UNIT_TITLES = "jm.reader.unit_titles";
    public static final String EXTRA_UNIT_INDEX = "jm.reader.unit_index";
    private static final ExecutorService REQUESTS = Executors.newFixedThreadPool(2);
    private static final String PAGE_STATE = "jm.reader.page";
    private static final String UNIT_INDEX_STATE = "jm.reader.unit_index";
    private static final String UNIT_ID_STATE = "jm.reader.unit_id";
    private static final String UNIT_TITLE_STATE = "jm.reader.unit_title";

    private final AtomicInteger generation = new AtomicInteger();
    private JmComicSource source;
    private String workId;
    private String unitId;
    private String unitTitle;
    private int restoredPage;
    private boolean hasSavedReaderState;
    private boolean pageProgressReady;
    private ArrayList<String> unitIds;
    private ArrayList<String> unitTitles;
    private int unitIndex;
    private ViewPager2 pager;
    private TextView indicator;
    private MaterialButton nextChapterButton;
    private View stateView;
    private ProgressBar stateProgress;
    private TextView stateError;
    private MaterialButton stateRetry;
    private PageAdapter pageAdapter;
    @Nullable private ReaderSession session;
    @Nullable private CancellationSignal planSignal;

    public static Intent createDownloadIntent(Context context, SourceDownloadTask task) {
        UnitKey unit = task.unitKey();
        if (!SourceId.JMCOMIC.equals(unit.workKey().sourceId()) || unit.isDefaultUnit())
            throw new IllegalArgumentException("Expected a JM chapter download");
        Intent intent = new Intent(context, JmReaderActivity.class)
            .putExtra(EXTRA_WORK_ID, unit.workKey().nativeId())
            .putExtra(EXTRA_UNIT_ID, unit.nativeId())
            .putExtra(EXTRA_UNIT_TITLE, task.title());
        return new WorkDetailRoute(unit.workKey(), unit, null).writeTo(intent);
    }

    @Override protected int getPortraitColumnCount() { return 1; }
    @Override protected int getLandscapeColumnCount() { return 1; }
    @Override protected void changeLayout(boolean landscape) { }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_jm_reader);
        source = JmComicSource.create(Global.getClient(this), AccountRuntime.activeJmSession());
        WorkDetailRoute detailRoute = WorkDetailRoute.readFrom(getIntent());
        if (detailRoute != null && SourceId.JMCOMIC.equals(detailRoute.workKey().sourceId())
            && detailRoute.requestedUnit() != null && !detailRoute.requestedUnit().isDefaultUnit()) {
            workId = detailRoute.workKey().nativeId();
            unitId = detailRoute.requestedUnit().nativeId();
        } else {
            workId = getIntent().getStringExtra(EXTRA_WORK_ID);
            unitId = getIntent().getStringExtra(EXTRA_UNIT_ID);
        }
        unitTitle = getIntent().getStringExtra(EXTRA_UNIT_TITLE);
        restoredPage = savedInstanceState == null ? 0 : savedInstanceState.getInt(PAGE_STATE, 0);
        hasSavedReaderState = savedInstanceState != null;
        unitIds = getIntent().getStringArrayListExtra(EXTRA_UNIT_IDS);
        unitTitles = getIntent().getStringArrayListExtra(EXTRA_UNIT_TITLES);
        unitIndex = savedInstanceState == null
            ? getIntent().getIntExtra(EXTRA_UNIT_INDEX, 0)
            : savedInstanceState.getInt(UNIT_INDEX_STATE, 0);
        if (unitIds == null || unitTitles == null || unitIds.size() != unitTitles.size()
            || unitIndex < 0 || unitIndex >= unitIds.size()
            || unitIds.get(unitIndex) == null) {
            unitIds = null;
            unitTitles = null;
            unitIndex = 0;
        } else if (savedInstanceState != null) {
            String restoredUnitId = savedInstanceState.getString(UNIT_ID_STATE);
            String indexedUnitId = unitIds.get(unitIndex);
            unitId = indexedUnitId.equals(restoredUnitId) ? restoredUnitId : indexedUnitId;
            String restoredTitle = savedInstanceState.getString(UNIT_TITLE_STATE);
            unitTitle = restoredTitle == null ? unitTitles.get(unitIndex) : restoredTitle;
        } else if (unitId == null || !unitId.equals(unitIds.get(unitIndex))) {
            unitIds = null;
            unitTitles = null;
            unitIndex = 0;
        }
        Toolbar toolbar = findViewById(R.id.jm_reader_toolbar);
        toolbar.setTitle(unitTitle == null ? getString(R.string.jmcomic_explore) : unitTitle);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());

        pager = findViewById(R.id.jm_reader_pages);
        indicator = findViewById(R.id.jm_reader_indicator);
        nextChapterButton = findViewById(R.id.jm_reader_next_chapter);
        stateView = findViewById(R.id.jm_reader_state);
        stateProgress = findViewById(R.id.jm_reader_progress);
        stateError = findViewById(R.id.jm_reader_error);
        stateRetry = findViewById(R.id.jm_reader_retry);
        recycler = (RecyclerView) pager.getChildAt(0);
        masterLayout = (ViewGroup) stateView;
        pageAdapter = new PageAdapter();
        pager.setAdapter(pageAdapter);
        pager.registerOnPageChangeCallback(pageChangeCallback);
        stateRetry.setOnClickListener(view -> resolveManifest());
        nextChapterButton.setOnClickListener(view -> openNextChapter());
        if (workId == null || unitId == null) showPlanError();
        else resolveManifest();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(PAGE_STATE, pager == null ? restoredPage : pager.getCurrentItem());
        outState.putInt(UNIT_INDEX_STATE, unitIndex);
        if (unitId != null) outState.putString(UNIT_ID_STATE, unitId);
        if (unitTitle != null) outState.putString(UNIT_TITLE_STATE, unitTitle);
    }

    @Override
    protected void onDestroy() {
        generation.incrementAndGet();
        CancellationSignal signal = planSignal;
        if (signal != null) signal.cancel();
        if (pager != null) pager.unregisterOnPageChangeCallback(pageChangeCallback);
        super.onDestroy();
    }

    private final ViewPager2.OnPageChangeCallback pageChangeCallback = new ViewPager2.OnPageChangeCallback() {
        @Override public void onPageSelected(int position) {
            updateIndicator(position);
            ReaderSession current = session;
            if (pageProgressReady && current != null)
                ReadingProgress.save(current.unitKey(), new ReadingPosition(position + 1, 0));
        }
    };

    private void resolveManifest() {
        CancellationSignal previous = planSignal;
        if (previous != null) previous.cancel();
        int requestGeneration = generation.incrementAndGet();
        CancellationSignal signal = new CancellationSignal();
        planSignal = signal;
        String requestWorkId = workId;
        String requestUnitId = unitId;
        String requestUnitTitle = unitTitle;
        pageProgressReady = false;
        nextChapterButton.setVisibility(View.GONE);
        showPlanLoading();
        REQUESTS.execute(() -> {
            JmChapterAccessPlan plan;
            ReaderSession downloadedSession = null;
            try {
                UnitKey requestedUnit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, requestWorkId), requestUnitId);
                SQLiteDatabase db = Database.getDatabase();
                SourceDownloadTask downloaded = db == null ? null : SourceDownloadTaskStore.find(db, requestedUnit);
                if (downloaded != null && downloaded.state() == SourceDownloadTask.State.COMPLETE) {
                    try {
                        downloadedSession = new SourceDownloadFiles(getApplicationContext(), downloaded)
                            .open(requestUnitTitle == null ? "" : requestUnitTitle);
                    } catch (IOException invalidLocalCopy) {
                        LogUtility.w("A completed JM download failed local verification");
                    }
                    if (downloadedSession == null)
                        SourceDownloadTaskStore.invalidateCompleted(db, downloaded, System.currentTimeMillis());
                }
                plan = downloadedSession == null ? source.pagePlan(requestWorkId, requestUnitId, signal) : null;
            } catch (IOException | RuntimeException failure) {
                runOnUiThread(() -> {
                    if (requestGeneration == generation.get() && !isFinishing() && !isDestroyed())
                        showPlanError();
                });
                LogUtility.w("Unable to resolve the JM reader manifest", failure);
                return;
            }
            ReaderSession resolvedDownloadedSession = downloadedSession;
            runOnUiThread(() -> {
                if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
                SourcePageManifest manifest = resolvedDownloadedSession == null ? plan.manifest().pages()
                    : resolvedDownloadedSession.manifest();
                planSignal = null;
                ReadingProgress.loadSnapshot(manifest.unitKey(), snapshot -> runOnUiThread(() -> {
                    if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
                    if (!hasSavedReaderState && snapshot.position != null)
                        restoredPage = snapshot.position.page - 1;
                    File pageCache = new File(new File(getCacheDir(), "jmcomic"), "reader-pages");
                    ReaderSession openedSession = resolvedDownloadedSession == null
                        ? new ReaderSession(manifest.unitKey(), requestUnitTitle == null ? "" : requestUnitTitle,
                            manifest, new JmComicReaderPageAcquirer(source, plan, pageCache))
                        : resolvedDownloadedSession;
                    int oldPageCount = session == null ? 0 : session.pageCount();
                    session = null;
                    if (oldPageCount > 0) pageAdapter.notifyItemRangeRemoved(0, oldPageCount);
                    session = openedSession;
                    pager.setVisibility(View.VISIBLE);
                    stateView.setVisibility(View.GONE);
                    pageAdapter.notifyItemRangeInserted(0, session.pageCount());
                    int page = Math.min(restoredPage, session.pageCount() - 1);
                    pager.setCurrentItem(Math.max(0, page), false);
                    hasSavedReaderState = false;
                    pageProgressReady = true;
                    updateIndicator(pager.getCurrentItem());
                }));
            });
        });
    }

    private void showPlanLoading() {
        pager.setVisibility(View.GONE);
        stateView.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.VISIBLE);
        stateError.setVisibility(View.GONE);
        stateRetry.setVisibility(View.GONE);
    }

    private void showPlanError() {
        planSignal = null;
        stateView.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.GONE);
        stateError.setVisibility(View.VISIBLE);
        stateRetry.setVisibility(View.VISIBLE);
    }

    private void updateIndicator(int position) {
        ReaderSession current = session;
        if (current == null || current.pageCount() == 0) {
            indicator.setText("");
            return;
        }
        indicator.setText(getString(R.string.jmcomic_page_indicator,
            position + 1, current.pageCount()));
        nextChapterButton.setVisibility(position == current.pageCount() - 1
            && unitIds != null && unitIndex + 1 < unitIds.size() ? View.VISIBLE : View.GONE);
    }

    private void openNextChapter() {
        if (unitIds == null || unitTitles == null || unitIndex + 1 >= unitIds.size()
            || unitIds.size() != unitTitles.size()) return;
        unitIndex++;
        unitId = unitIds.get(unitIndex);
        unitTitle = unitTitles.get(unitIndex);
        restoredPage = 0;
        Toolbar toolbar = findViewById(R.id.jm_reader_toolbar);
        toolbar.setTitle(unitTitle);
        resolveManifest();
    }

    private final class PageAdapter extends RecyclerView.Adapter<PageAdapter.PageHolder> {
        PageAdapter() { setHasStableIds(false); }

        @NonNull
        @Override
        public PageHolder onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            return new PageHolder(android.view.LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_jm_reader_page, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull PageHolder holder, int position) {
            holder.bind(position);
        }

        @Override
        public int getItemCount() {
            ReaderSession current = session;
            return current == null ? 0 : current.pageCount();
        }

        @Override
        public void onViewRecycled(@NonNull PageHolder holder) {
            holder.cancelRequest();
            super.onViewRecycled(holder);
        }

        final class PageHolder extends RecyclerView.ViewHolder {
            final ImageView image;
            final ProgressBar progress;
            final View error;
            int requestGeneration;
            int position;
            @Nullable CancellationSignal signal;

            PageHolder(@NonNull View itemView) {
                super(itemView);
                image = itemView.findViewById(R.id.jm_reader_image);
                progress = itemView.findViewById(R.id.jm_reader_page_progress);
                error = itemView.findViewById(R.id.jm_reader_page_error);
                itemView.findViewById(R.id.jm_reader_page_retry).setOnClickListener(view -> bind(position));
            }

            void bind(int pagePosition) {
                cancelRequest();
                position = pagePosition;
                int request = ++requestGeneration;
                ReaderSession current = session;
                if (current == null) return;
                try {
                    current.pageAt(pagePosition);
                } catch (IndexOutOfBoundsException invalidPage) {
                    showPageError(request);
                    return;
                }
                CancellationSignal nextSignal = new CancellationSignal();
                signal = nextSignal;
                error.setVisibility(View.GONE);
                progress.setVisibility(View.VISIBLE);
                RequestManager manager = GlideX.with(image);
                if (manager != null) manager.clear(image);
                REQUESTS.execute(() -> {
                    ReaderPage acquired = null;
                    Exception failure = null;
                    try {
                        acquired = current.acquirePage(pagePosition, nextSignal);
                    } catch (IOException | RuntimeException error) {
                        failure = error;
                    }
                    ReaderPage result = acquired;
                    Exception requestFailure = failure;
                    itemView.post(() -> {
                        if (request != requestGeneration || nextSignal.isCanceled()
                            || isFinishing() || isDestroyed()) return;
                        signal = null;
                        progress.setVisibility(View.GONE);
                        if (requestFailure != null || result == null) {
                            showPageError(request);
                            LogUtility.w("Unable to acquire a JM reader page", requestFailure);
                            return;
                        }
                        RequestManager requestManager = GlideX.with(image);
                        if (requestManager != null)
                            requestManager.load(result.glideModel()).fitCenter().into(image);
                    });
                });
            }

            void showPageError(int request) {
                if (request != requestGeneration) return;
                progress.setVisibility(View.GONE);
                error.setVisibility(View.VISIBLE);
            }

            void cancelRequest() {
                requestGeneration++;
                CancellationSignal active = signal;
                signal = null;
                if (active != null) active.cancel();
                RequestManager manager = GlideX.with(image);
                if (manager != null) manager.clear(image);
                image.setImageDrawable(null);
                error.setVisibility(View.GONE);
                progress.setVisibility(View.VISIBLE);
            }
        }
    }
}
