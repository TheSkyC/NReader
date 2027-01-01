package com.theskyc.nreader;

import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.adapters.ListAdapter;
import com.theskyc.nreader.api.BlockingPolicy;
import com.theskyc.nreader.api.GalleryDetailRequests;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.HistoryMetadata;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.widgets.GalleryListGrid;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.MainGridSettings;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.utility.network.NetworkUtil;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class HistoryActivity extends BaseActivity {
    @Override
    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    ListAdapter adapter;
    private GalleryListGrid listGrid;
    private final ArrayDeque<SimpleGallery> pendingMetadata = new ArrayDeque<>();
    private final Set<Integer> requestedMetadata = new HashSet<>();
    private final Set<Integer> retryOnNetwork = new HashSet<>();
    private final Map<Integer, Uri> localCovers = new HashMap<>();
    private final ExecutorService historyWorker = Executors.newSingleThreadExecutor();
    private final Consumer<NetworkUtil.ConnectionType> networkObserver = type -> {
        if (Global.getDownloadPolicy(type) == Global.DataUsageType.NONE || adapter == null) return;
        requestedMetadata.removeAll(retryOnNetwork);
        retryOnNetwork.clear();
        adapter.retryVisibleHistoryMetadata();
    };
    private GalleryDetailRequests.Subscription metadataRequest;
    private boolean metadataLoading;
    private boolean historyLoaded;
    private boolean hasHistory;
    private BlockingPolicy blockingPolicy;
    private List<GenericGallery> visibleHistory = new ArrayList<>();
    private long deviceRuleRevision;
    private long accountRuleRevision;
    private volatile long historyReadSequence;
    private volatile boolean historyCleared;
    private volatile boolean disposed;
    private long historyGeneration = -1;
    private long identityGeneration;
    private long mirrorGeneration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //Global.initActivity(this);
        setContentView(R.layout.activity_bookmark);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(true);
        actionBar.setTitle(R.string.history);
        recycler = findViewById(R.id.recycler);
        masterLayout = findViewById(R.id.master_layout);
        adapter = new ListAdapter(this);
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override
            public void onChanged() {
                updateEmptyState();
            }

            @Override
            public void onItemRangeInserted(int positionStart, int itemCount) {
                updateEmptyState();
            }

            @Override
            public void onItemRangeRemoved(int positionStart, int itemCount) {
                updateEmptyState();
            }
        });
        updateEmptyState();
        changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
        recycler.setAdapter(adapter);
        loadHistory();
        NetworkUtil.observe(networkObserver);
    }

    private void loadHistory() {
        historyLoaded = false;
        deviceRuleRevision = TagRuleEdits.revision();
        accountRuleRevision = currentAccountRuleRevision();
        historyGeneration = Queries.HistoryTable.generation();
        long generation = historyGeneration;
        long sequence = ++historyReadSequence;
        historyWorker.execute(() -> {
            boolean hasRows;
            BlockingPolicy policy;
            List<GenericGallery> result = new ArrayList<>();
            try {
                List<SimpleGallery> rows = Queries.HistoryTable.getHistory();
                hasRows = !rows.isEmpty();
                policy = BlockingPolicy.read(true, Collections.emptySet());
                for (SimpleGallery row : rows) {
                    if (!policy.hideOrMark(row)) result.add(row);
                }
            } catch (RuntimeException exception) {
                if (!disposed) LogUtility.w("Unable to load reading history", exception);
                return;
            }
            runOnUiThread(() -> {
                if (disposed || historyCleared || sequence != historyReadSequence) return;
                if (generation != Queries.HistoryTable.generation() || rulesChanged()) {
                    loadHistory();
                    return;
                }
                historyLoaded = true;
                hasHistory = hasRows;
                blockingPolicy = policy;
                visibleHistory = result;
                adapter.restartDataset(visibleHistory);
                updateEmptyState();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        long identity = AuthStore.identityGeneration();
        long mirror = Global.getMirrorGeneration();
        if (identity != identityGeneration || mirror != mirrorGeneration) {
            identityGeneration = identity;
            mirrorGeneration = mirror;
            requestedMetadata.clear();
            retryOnNetwork.clear();
            adapter.retryVisibleHistoryMetadata();
        }
        if (!historyCleared && (rulesChanged()
            || (historyLoaded && historyGeneration != Queries.HistoryTable.generation()))) {
            pendingMetadata.clear();
            requestedMetadata.clear();
            retryOnNetwork.clear();
            localCovers.clear();
            adapter.restartDataset(Collections.emptyList());
            loadHistory();
        }
    }

    private boolean rulesChanged() {
        return deviceRuleRevision != TagRuleEdits.revision() || accountRuleRevision != currentAccountRuleRevision();
    }

    private static long currentAccountRuleRevision() {
        return Login.isAccountTagEnabled() ? Login.currentOnlineTagsRevision() : -1;
    }

    private void updateEmptyState() {
        findViewById(R.id.history_empty).setVisibility(historyLoaded && adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
        invalidateOptionsMenu();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        } else if (item.getItemId() == R.id.list_columns) {
            listGrid.cycle();
            return true;
        } else if (item.getItemId() == R.id.cancelAll) {
            if (!hasHistory) return true;
            new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.clear_history)
                .setMessage(R.string.clear_this_list)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> clearHistory())
                .show();
            return true;

        }
        return super.onOptionsItemSelected(item);
    }

    private void clearHistory() {
        historyCleared = true;
        pendingMetadata.clear();
        if (metadataRequest != null) metadataRequest.cancelRequest();
        Queries.HistoryTable.emptyHistory();
        historyLoaded = true;
        hasHistory = false;
        localCovers.clear();
        visibleHistory.clear();
        adapter.restartDataset(visibleHistory);
    }

    public void resolveMetadata(SimpleGallery gallery) {
        if (historyCleared || disposed || gallery.getId() <= 0 || !requestedMetadata.add(gallery.getId())) return;
        pendingMetadata.add(gallery);
        loadNextMetadata();
    }

    public Uri getLocalCover(SimpleGallery gallery) {
        return localCovers.get(gallery.getId());
    }

    private void loadNextMetadata() {
        if (metadataLoading || historyCleared || disposed || isFinishing()) return;
        SimpleGallery target = pendingMetadata.poll();
        if (target == null) return;
        metadataLoading = true;
        long identity = AuthStore.identityGeneration();
        long mirror = Global.getMirrorGeneration();
        long generation = historyGeneration;
        long sequence = historyReadSequence;
        String source = Utility.getBaseUrl();
        BooleanSupplier current = () -> !disposed && !historyCleared && !isFinishing()
            && sequence == historyReadSequence && generation == Queries.HistoryTable.generation()
            && identity == AuthStore.identityGeneration()
            && mirror == Global.getMirrorGeneration() && source.equals(Utility.getBaseUrl());
        boolean needsMetadata = target.needsHistoryMetadata();
        historyWorker.execute(() -> {
            HistoryMetadata.LocalResult local = HistoryMetadata.local(getApplicationContext(), target, needsMetadata);
            List<SimpleGallery> saved = new ArrayList<>();
            for (SimpleGallery item : local.metadata) {
                if (persist(target, item, generation, current)) saved.add(item);
            }
            runOnUiThread(() -> {
                if (!current.getAsBoolean()) {
                    requestedMetadata.remove(target.getId());
                    finishMetadata();
                    return;
                }
                if (local.cover != null) localCovers.put(target.getId(), local.cover);
                saved.forEach(target::applyHistoryMetadata);
                if (!saved.isEmpty() || local.cover != null) updateHistoryRow(target);
                if (target.needsHistoryMetadata() && identity >= 0)
                    loadCachedMetadata(target, generation, source, current);
                else finishMetadata();
            });
        });
    }

    private void loadCachedMetadata(SimpleGallery target, long generation, String source, BooleanSupplier current) {
        historyWorker.execute(() -> {
            HistoryMetadata.CachedResult cached = current.getAsBoolean()
                ? HistoryMetadata.cached(getApplicationContext(), target, source) : null;
            BooleanSupplier valid = () -> current.getAsBoolean() && cached != null && cached.current.getAsBoolean();
            boolean saved = cached != null && persist(target, cached.metadata, generation, valid);
            runOnUiThread(() -> {
                if (!current.getAsBoolean()) {
                    requestedMetadata.remove(target.getId());
                    finishMetadata();
                    return;
                }
                if (saved && valid.getAsBoolean()) deliverMetadata(target, cached.metadata);
                if (target.needsHistoryMetadata() && Global.getDownloadPolicy() != Global.DataUsageType.NONE) {
                    loadNetworkMetadata(target, generation, current);
                } else {
                    if (target.needsHistoryMetadata()) retryOnNetwork.add(target.getId());
                    finishMetadata();
                }
            });
        });
    }

    private void loadNetworkMetadata(SimpleGallery target, long generation, BooleanSupplier current) {
        metadataRequest = GalleryDetailRequests.openMetadata(this, target.getId(), new GalleryDetailRequests.Callback() {
            @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt,
                                             BooleanSupplier valid) {
                accept(galleries, () -> current.getAsBoolean() && valid.getAsBoolean());
            }

            @Override public void onSuccess(List<GenericGallery> galleries) {
                accept(galleries, current);
            }

            private void accept(List<GenericGallery> galleries, BooleanSupplier valid) {
                if (galleries.size() != 1 || !(galleries.get(0) instanceof Gallery)
                    || galleries.get(0).getId() != target.getId()) return;
                SimpleGallery resolved = ((Gallery) galleries.get(0)).toSimpleGallery();
                runOnUiThread(() -> {
                    if (!valid.getAsBoolean()) return;
                    historyWorker.execute(() -> {
                        if (!persist(target, resolved, generation, valid)) return;
                        runOnUiThread(() -> {
                            if (valid.getAsBoolean()) deliverMetadata(target, resolved);
                        });
                    });
                });
            }

            @Override public void onRelated(List<SimpleGallery> related) { }
            @Override public void onFailure(Exception error) { }
            @Override public void onEnd() {
                runOnUiThread(() -> {
                    if (disposed || historyCleared) return;
                    historyWorker.execute(() -> runOnUiThread(() -> {
                        if (current.getAsBoolean() && target.needsHistoryMetadata()) {
                            retryOnNetwork.add(target.getId());
                        } else if (!current.getAsBoolean()) {
                            requestedMetadata.remove(target.getId());
                        }
                        finishMetadata();
                    }));
                });
            }
        });
    }

    private boolean persist(SimpleGallery target, SimpleGallery resolved, long generation, BooleanSupplier current) {
        try {
            return HistoryMetadata.matches(target, resolved)
                && Queries.HistoryTable.updateMetadata(resolved, generation, target.getHistoryOpenedAt(), current);
        } catch (RuntimeException error) {
            LogUtility.w("Unable to store history metadata", error);
            return false;
        }
    }

    private void deliverMetadata(SimpleGallery target, SimpleGallery resolved) {
        target.applyHistoryMetadata(resolved);
        updateHistoryRow(target);
    }

    private void updateHistoryRow(SimpleGallery target) {
        if (blockingPolicy != null && blockingPolicy.hideOrMark(target)) {
            if (visibleHistory.remove(target)) adapter.restartDataset(visibleHistory);
        } else {
            adapter.updateColor(target.getId());
        }
    }

    private void finishMetadata() {
        metadataRequest = null;
        metadataLoading = false;
        loadNextMetadata();
    }

    @Override
    protected void onDestroy() {
        disposed = true;
        NetworkUtil.removeObserver(networkObserver);
        historyWorker.shutdownNow();
        if (metadataRequest != null) metadataRequest.cancelRequest();
        pendingMetadata.clear();
        listGrid.close();
        adapter.close();
        super.onDestroy();
    }

    @Override
    protected int getPortraitColumnCount() {
        return Global.getColPortHistory();
    }

    @Override
    protected int getLandscapeColumnCount() {
        return Global.getColLandHistory();
    }

    @Override
    protected void changeLayout(boolean landscape) {
        if (listGrid == null) listGrid = new GalleryListGrid(recycler, MainGridSettings.forHistory(this));
        else listGrid.refresh();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        super.onCreateOptionsMenu(menu);
        getMenuInflater().inflate(R.menu.gallery_columns, menu);
        getMenuInflater().inflate(R.menu.history, menu);
        listGrid.bindMenu(menu.findItem(R.id.list_columns));
        Utility.tintMenu(this, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem clear = menu.findItem(R.id.cancelAll);
        if (clear != null) clear.setVisible(hasHistory);
        return super.onPrepareOptionsMenu(menu);
    }
}
