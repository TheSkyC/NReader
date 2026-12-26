package com.theskyc.nreader;

import android.content.res.Configuration;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.adapters.ListAdapter;
import com.theskyc.nreader.api.GalleryDetailRequests;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.widgets.GalleryListGrid;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.MainGridSettings;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class HistoryActivity extends BaseActivity {
    @Override
    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    ListAdapter adapter;
    private GalleryListGrid listGrid;
    private final ArrayDeque<SimpleGallery> pendingMetadata = new ArrayDeque<>();
    private final Set<Integer> requestedMetadata = new HashSet<>();
    private GalleryDetailRequests.Subscription metadataRequest;
    private boolean metadataLoading;
    private boolean historyCleared;
    private long historyGeneration;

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
        historyGeneration = Queries.HistoryTable.generation();
        adapter.addGalleries(new ArrayList<>(Queries.HistoryTable.getHistory()));
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override
            public void onChanged() {
                updateEmptyState();
            }
        });
        updateEmptyState();
        changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
        recycler.setAdapter(adapter);
    }

    private void updateEmptyState() {
        findViewById(R.id.history_empty).setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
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
            if (adapter.getItemCount() == 0) return true;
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
        adapter.restartDataset(new ArrayList<>(1));
    }

    public void resolveMetadata(SimpleGallery gallery) {
        if (historyCleared || gallery.getId() <= 0 || gallery.hasCompleteHistoryMetadata()
            || !requestedMetadata.add(gallery.getId())) return;
        pendingMetadata.add(gallery);
        loadNextMetadata();
    }

    private void loadNextMetadata() {
        if (metadataLoading || historyCleared || isFinishing() || isDestroyed()) return;
        SimpleGallery target = pendingMetadata.poll();
        if (target == null) return;
        metadataLoading = true;
        long identityGeneration = AuthStore.identityGeneration();
        long mirrorGeneration = Global.getMirrorGeneration();
        String source = Utility.getBaseUrl();
        java.util.function.BooleanSupplier current = () -> identityGeneration >= 0
            && identityGeneration == AuthStore.identityGeneration() && mirrorGeneration == Global.getMirrorGeneration()
            && source.equals(Utility.getBaseUrl());
        new Thread(() -> {
            String identity = AuthStore.activeIdentity(getApplicationContext());
            GalleryDetailCacheStore.Request read = GalleryDetailCacheStore.beginRead(source, identity, target.getId());
            SimpleGallery cached = null;
            if (current.getAsBoolean() && (identity != null
                || (!AuthSessionStore.hasStoredSession(this) && !AuthStore.hasCredentials(this)))) {
                try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(getApplicationContext())) {
                    GalleryDetailCacheStore.CachedDetail detail = store.load(read, System.currentTimeMillis());
                    if (detail != null) cached = Gallery.fromCachedDetail(this, detail.payload).toSimpleGallery();
                } catch (java.io.IOException | RuntimeException error) {
                    LogUtility.w("Unable to read cached history metadata", error);
                }
            }
            SimpleGallery result = cached;
            runOnUiThread(() -> {
                if (historyCleared || isFinishing() || isDestroyed()) return;
                if (!current.getAsBoolean()) {
                    finishMetadata();
                } else {
                    if (result != null && GalleryDetailCacheStore.canDeliverCached(read)) applyMetadata(target, result);
                    if (!target.hasCompleteHistoryMetadata() && Global.getDownloadPolicy() != Global.DataUsageType.NONE)
                        loadNetworkMetadata(target, current);
                    else finishMetadata();
                }
            });
        }, "history-metadata-cache").start();
    }

    private void loadNetworkMetadata(SimpleGallery target, java.util.function.BooleanSupplier current) {
        metadataRequest = GalleryDetailRequests.open(this, target.getId(), new GalleryDetailRequests.Callback() {
            @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt,
                                             java.util.function.BooleanSupplier valid) {
                accept(galleries, () -> current.getAsBoolean() && valid.getAsBoolean());
            }

            @Override public void onSuccess(List<GenericGallery> galleries) {
                accept(galleries, current);
            }

            private void accept(List<GenericGallery> galleries, java.util.function.BooleanSupplier valid) {
                if (galleries.size() != 1 || !(galleries.get(0) instanceof Gallery)
                    || galleries.get(0).getId() != target.getId()) return;
                SimpleGallery resolved = ((Gallery) galleries.get(0)).toSimpleGallery();
                runOnUiThread(() -> {
                    if (valid.getAsBoolean()) applyMetadata(target, resolved);
                });
            }

            @Override public void onRelated(List<SimpleGallery> related) { }
            @Override public void onFailure(Exception error) { }
            @Override public void onEnd() {
                runOnUiThread(HistoryActivity.this::finishMetadata);
            }
        });
    }

    private void applyMetadata(SimpleGallery target, SimpleGallery resolved) {
        if (historyCleared || isFinishing() || isDestroyed()) return;
        if (Queries.HistoryTable.updateMetadata(resolved, historyGeneration, target.getHistoryOpenedAt())) {
            target.applyHistoryMetadata(resolved);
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
        if (clear != null) clear.setVisible(adapter != null && adapter.getItemCount() > 0);
        return super.onPrepareOptionsMenu(menu);
    }
}
