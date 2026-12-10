// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.bumptech.glide.RequestManager;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.ReadingUnit;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.source.jm.JmAlbumDetail;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** JM album detail and its ordered native reading units. */
public final class JmDetailActivity extends BaseActivity {
    public static final String EXTRA_WORK_ID = "jm.work_id";
    public static final String EXTRA_TITLE = "jm.title";
    public static final String EXTRA_COVER_URL = "jm.cover_url";
    private static final String WORK_ID_STATE = "jm.detail.work_id";
    private static final ExecutorService REQUESTS = Executors.newSingleThreadExecutor();

    private final AtomicInteger generation = new AtomicInteger();
    private final List<ReadingUnit> units = new ArrayList<>();
    private final Map<String, ReadingPosition> unitProgress = new HashMap<>();
    private String workId;
    private JmComicSource source;
    private UnitAdapter adapter;
    private TextView titleView;
    private TextView statsView;
    private TextView descriptionView;
    private TextView authorsView;
    private TextView tagsView;
    private MaterialButton descriptionToggle;
    private ImageView coverView;
    private boolean descriptionExpanded;
    private View stateView;
    private ProgressBar progress;
    private TextView errorView;
    private MaterialButton retryButton;
    private MaterialButton continueButton;
    @Nullable private CancellationSignal requestSignal;

    @Override protected int getPortraitColumnCount() { return 1; }
    @Override protected int getLandscapeColumnCount() { return 1; }
    @Override protected void changeLayout(boolean landscape) { }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_jm_detail);
        source = JmComicSource.create(Global.getClient(this));
        workId = savedInstanceState == null ? getIntent().getStringExtra(EXTRA_WORK_ID)
            : savedInstanceState.getString(WORK_ID_STATE);
        Toolbar toolbar = findViewById(R.id.jm_detail_toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());

        titleView = findViewById(R.id.jm_detail_title);
        statsView = findViewById(R.id.jm_detail_stats);
        descriptionView = findViewById(R.id.jm_detail_description);
        descriptionToggle = findViewById(R.id.jm_detail_description_toggle);
        authorsView = findViewById(R.id.jm_detail_authors);
        tagsView = findViewById(R.id.jm_detail_tags);
        coverView = findViewById(R.id.jm_detail_cover);
        stateView = findViewById(R.id.jm_detail_state);
        progress = findViewById(R.id.jm_detail_progress);
        errorView = findViewById(R.id.jm_detail_error);
        retryButton = findViewById(R.id.jm_detail_retry);
        continueButton = findViewById(R.id.jm_detail_continue);
        recycler = findViewById(R.id.jm_chapters);
        masterLayout = (ViewGroup) stateView;
        layoutManager = new LinearLayoutManager(this);
        recycler.setLayoutManager(layoutManager);
        adapter = new UnitAdapter(units, unit -> openReader(unit));
        recycler.setAdapter(adapter);
        retryButton.setOnClickListener(view -> loadDetail());
        continueButton.setVisibility(View.GONE);
        String initialTitle = getIntent().getStringExtra(EXTRA_TITLE);
        if (initialTitle != null) titleView.setText(initialTitle);
        loadCover(getIntent().getStringExtra(EXTRA_COVER_URL));
        descriptionToggle.setOnClickListener(view -> toggleDescription());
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
                int oldSize = units.size();
                units.clear();
                if (oldSize > 0) adapter.notifyItemRangeRemoved(0, oldSize);
                int start = units.size();
                units.addAll(detail.directory().units());
                adapter.notifyItemRangeInserted(start, units.size() - start);
                stateView.setVisibility(View.GONE);
                recycler.setVisibility(View.VISIBLE);
                loadReadingProgress(requestGeneration);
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
        images.load(coverUri).centerCrop().into(coverView);
    }

    private void bindDescription(@Nullable String description) {
        descriptionExpanded = false;
        if (description == null || description.trim().isEmpty()) {
            descriptionView.setVisibility(View.GONE);
            descriptionToggle.setVisibility(View.GONE);
            return;
        }
        descriptionView.setText(android.text.Html.fromHtml(description,
            android.text.Html.FROM_HTML_MODE_COMPACT));
        descriptionView.setMaxLines(3);
        descriptionView.setVisibility(View.VISIBLE);
        descriptionToggle.setText(R.string.jmcomic_show_more);
        descriptionView.post(() -> {
            android.text.Layout textLayout = descriptionView.getLayout();
            boolean truncated = false;
            if (textLayout != null && textLayout.getLineCount() > 0) {
                int lastLine = textLayout.getLineCount() - 1;
                truncated = textLayout.getEllipsisCount(lastLine) > 0
                    || textLayout.getLineEnd(lastLine) < descriptionView.getText().length();
            }
            descriptionToggle.setVisibility(truncated ? View.VISIBLE : View.GONE);
        });
    }

    private void toggleDescription() {
        descriptionExpanded = !descriptionExpanded;
        descriptionView.setMaxLines(descriptionExpanded ? Integer.MAX_VALUE : 3);
        descriptionToggle.setText(descriptionExpanded ? R.string.jmcomic_show_less : R.string.jmcomic_show_more);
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
            continueButton.setVisibility(View.GONE);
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
        String title = unit.title();
        if (title == null || title.trim().isEmpty()) {
            title = getString(R.string.jmcomic_chapter_format, units.indexOf(unit) + 1);
        }
        intent.putExtra(JmReaderActivity.EXTRA_UNIT_TITLE, title);
        ArrayList<String> unitIds = new ArrayList<>();
        ArrayList<String> unitTitles = new ArrayList<>();
        for (int index = 0; index < units.size(); index++) {
            ReadingUnit readingUnit = units.get(index);
            unitIds.add(readingUnit.key().nativeId());
            String unitTitle = readingUnit.title();
            unitTitles.add(unitTitle == null || unitTitle.trim().isEmpty()
                ? getString(R.string.jmcomic_chapter_format, index + 1) : unitTitle);
        }
        intent.putStringArrayListExtra(JmReaderActivity.EXTRA_UNIT_IDS, unitIds);
        intent.putStringArrayListExtra(JmReaderActivity.EXTRA_UNIT_TITLES, unitTitles);
        intent.putExtra(JmReaderActivity.EXTRA_UNIT_INDEX, units.indexOf(unit));
        startActivity(intent);
    }

    private String formatCount(@Nullable Long count) {
        return count == null ? getString(R.string.unknown) : NumberFormat.getIntegerInstance().format(count);
    }

    private final class UnitAdapter extends RecyclerView.Adapter<UnitAdapter.UnitHolder> {
        private final List<ReadingUnit> items;
        private final UnitClickListener listener;

        UnitAdapter(List<ReadingUnit> items, UnitClickListener listener) {
            this.items = items;
            this.listener = listener;
        }

        @NonNull
        @Override
        public UnitHolder onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            return new UnitHolder(android.view.LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_jm_chapter, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull UnitHolder holder, int position) {
            ReadingUnit unit = items.get(position);
            holder.title.setText(unitTitle(unit, position));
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
            holder.itemView.setOnClickListener(view -> listener.onClick(unit));
        }

        @Override public int getItemCount() { return items.size(); }

        final class UnitHolder extends RecyclerView.ViewHolder {
            final TextView title;
            final TextView pages;
            UnitHolder(@NonNull View itemView) {
                super(itemView);
                title = itemView.findViewById(R.id.jm_chapter_title);
                pages = itemView.findViewById(R.id.jm_chapter_pages);
            }
        }
    }

    private interface UnitClickListener {
        void onClick(@NonNull ReadingUnit unit);
    }
}
