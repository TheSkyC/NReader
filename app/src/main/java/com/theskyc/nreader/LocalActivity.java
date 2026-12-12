// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.adapters.LocalAdapter;
import com.theskyc.nreader.adapters.SourceDownloadsAdapter;
import com.theskyc.nreader.api.local.FakeInspector;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.local.LocalSortType;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.async.converters.CreatePdfOrZip;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.async.downloader.SourceDownloadScheduler;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.classes.MultichoiceAdapter;
import com.theskyc.nreader.components.widgets.GalleryListGrid;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.MainGridSettings;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.utility.LogUtility;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LocalActivity extends BaseActivity {
    private static final String STATE_SEARCH_QUERY = "local_search_query";
    private static final String STATE_SEARCH_EXPANDED = "local_search_expanded";
    private static final String STATE_SOURCE_FILTER = "local_source_filter";
    private static final ExecutorService SOURCE_REQUESTS = Executors.newSingleThreadExecutor();
    private static final long SOURCE_REFRESH_MILLIS = 1500L;

    private enum SourceFilter {
        ALL(R.string.source_download_all, null),
        NHENTAI(R.string.source_nhentai, SourceId.NHENTAI),
        JMCOMIC(R.string.source_jmcomic, SourceId.JMCOMIC);

        final int label;
        final SourceId sourceId;

        SourceFilter(int label, @Nullable SourceId sourceId) {
            this.label = label;
            this.sourceId = sourceId;
        }
    }

    private enum SourceCommand { PAUSE, RETRY, REMOVE }

    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private Menu optionMenu;
    private LocalAdapter adapter;
    private final MultichoiceAdapter.MultichoiceListener listener = new MultichoiceAdapter.DefaultMultichoiceListener() {

        @Override
        public void choiceChanged() {
            updateDownloadProjection();
            setMenuVisibility(optionMenu);
        }

        @Override
        public void firstChoice() {
            if (searchBar.isEditing()) searchBar.hide();
            ((AppBarLayout) findViewById(R.id.local_app_bar)).setExpanded(true, true);
        }
    };
    private InlineSearchBar searchBar;
    private GalleryListGrid listGrid;
    private int idGalleryPosition = -1;
    private File folder = Global.MAINFOLDER;
    private String query = "";
    private boolean restoreSearchExpanded;
    private final Handler sourceHandler = new Handler(Looper.getMainLooper());
    private final Runnable pollSourceTasks = this::loadSourceTasks;
    private final SourceDownloadsAdapter.HeadingAdapter nhHeading = new SourceDownloadsAdapter.HeadingAdapter();
    private SourceFilter sourceFilter = SourceFilter.ALL;
    private ConcatAdapter downloads;
    private SourceDownloadsAdapter sourceDownloads;
    private List<SourceDownloadTask> sourceTasks = Collections.emptyList();
    private String busySourceTask;
    private boolean sourceStarted;
    private boolean sourceReadRunning;
    private boolean sourceReadAgain;
    private boolean sourceReadFailed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            query = savedInstanceState.getString(STATE_SEARCH_QUERY, "");
            restoreSearchExpanded = savedInstanceState.getBoolean(STATE_SEARCH_EXPANDED, false);
            String savedFilter = savedInstanceState.getString(STATE_SOURCE_FILTER, SourceFilter.ALL.name());
            sourceFilter = SourceFilter.valueOf(savedFilter);
        }
        //Global.initActivity(this);
        setContentView(R.layout.activity_local);
        searchBar = findViewById(R.id.toolbar);
        setSupportActionBar(searchBar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(false);
        searchBar.getEditText().setHint(R.string.search);
        searchBar.getEditText().addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applySearchQuery(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        setSearchQuery(query);
        findViewById(R.id.page_switcher).setVisibility(View.GONE);
        recycler = findViewById(R.id.recycler);
        refresher = findViewById(R.id.refresher);
        masterLayout = findViewById(R.id.master_layout);
        sourceDownloads = new SourceDownloadsAdapter(new SourceDownloadsAdapter.Listener() {
            @Override
            public void onOpen(SourceDownloadTask task) {
                openDownloadedChapter(task);
            }

            @Override
            public void onActions(View anchor, SourceDownloadTask task) {
                showTaskActions(anchor, task);
            }
        });
        downloads = new ConcatAdapter();
        changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
        GridLayoutManager grid = (GridLayoutManager) recycler.getLayoutManager();
        grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                int prefix = downloads.getAdapters().contains(sourceDownloads) ? sourceDownloads.getItemCount() : 0;
                if (downloads.getAdapters().contains(nhHeading)) prefix++;
                return position < prefix ? grid.getSpanCount() : 1;
            }
        });
        recycler.setAdapter(downloads);
        updateDownloadProjection();
        refresher.setOnRefreshListener(() -> {
            if (sourceFilter == SourceFilter.JMCOMIC) refresher.setRefreshing(false);
            else new FakeInspector(this, folder).execute(this);
            loadSourceTasks();
        });
        new FakeInspector(this, folder).execute(this);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (searchBar.isEditing())
                    searchBar.hide();
                else if (adapter != null && adapter.getMode() == MultichoiceAdapter.Mode.SELECTING)
                    adapter.deselectAll();
                else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
    }

    public void setAdapter(LocalAdapter adapter) {
        runOnUiThread(() -> {
            if (isDestroyed()) {
                adapter.removeObserver();
                return;
            }
            if (this.adapter != null) {
                downloads.removeAdapter(this.adapter);
                this.adapter.removeObserver();
            }
            this.adapter = adapter;
            adapter.addListener(listener);
            adapter.filterQuery(query);
            updateDownloadProjection();
            setMenuVisibility(optionMenu);
            listGrid.refresh();
        });
    }

    public void setIdGalleryPosition(int idGalleryPosition) {
        this.idGalleryPosition = idGalleryPosition;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.download, menu);
        getMenuInflater().inflate(R.menu.local_multichoice, menu);
        this.optionMenu = menu;
        listGrid.bindMenu(menu.findItem(R.id.list_columns));
        setMenuVisibility(menu);
        Utility.tintMenu(this, menu);

        return true;
    }

    private void setMenuVisibility(Menu menu) {
        if (menu == null) return;
        MultichoiceAdapter.Mode mode = adapter == null ? MultichoiceAdapter.Mode.NORMAL : adapter.getMode();
        boolean normalMode = mode == MultichoiceAdapter.Mode.NORMAL;
        boolean showNhControls = normalMode && sourceFilter != SourceFilter.JMCOMIC;
        if (!normalMode && searchBar.isEditing()) searchBar.hide();
        searchBar.setEnabled(normalMode);
        searchBar.getEditText().setEnabled(normalMode);
        boolean hasGallery = false;
        boolean hasDownloads = false;
        if (mode == MultichoiceAdapter.Mode.SELECTING) {
            hasGallery = adapter.hasSelectedClass(LocalGallery.class);
            hasDownloads = adapter.hasSelectedClass(GalleryDownloaderV2.class);
        }

        menu.findItem(R.id.filter_download_source).setVisible(normalMode)
            .setTitle(getString(R.string.source_download_filter_selection, getString(sourceFilter.label)));
        menu.findItem(R.id.list_columns).setVisible(showNhControls);
        menu.findItem(R.id.sort_by_name).setVisible(showNhControls);
        menu.findItem(R.id.filter_download_state).setVisible(showNhControls);
        menu.findItem(R.id.filter_personal_state).setVisible(showNhControls);
        menu.findItem(R.id.folder_choose).setVisible(showNhControls && Global.getUsableFolders(this).size() > 1);
        menu.findItem(R.id.random_favorite).setVisible(showNhControls);

        menu.findItem(R.id.delete_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING);
        menu.findItem(R.id.select_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING);
        menu.findItem(R.id.pause_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && !hasGallery && hasDownloads);
        menu.findItem(R.id.start_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && !hasGallery && hasDownloads);
        menu.findItem(R.id.pdf_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && hasGallery && !hasDownloads && CreatePdfOrZip.hasPDFCapabilities());
        menu.findItem(R.id.zip_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && hasGallery && !hasDownloads);
    }

    @Override
    protected void onStart() {
        super.onStart();
        sourceStarted = true;
        loadSourceTasks();
    }

    @Override
    protected void onStop() {
        sourceStarted = false;
        sourceHandler.removeCallbacks(pollSourceTasks);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (listGrid != null) listGrid.close();
        if (adapter != null) adapter.removeObserver();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_SEARCH_QUERY, query);
        state.putString(STATE_SOURCE_FILTER, sourceFilter.name());
        state.putBoolean(STATE_SEARCH_EXPANDED,
            restoreSearchExpanded || (searchBar != null && searchBar.isEditing()));
    }

    @Override
    protected void changeLayout(boolean landscape) {
        if (listGrid == null) listGrid = new GalleryListGrid(recycler, MainGridSettings.forDownloads(this));
        else listGrid.refresh();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN && searchBar != null
            && searchBar.isEditing()) {
            Rect bounds = new Rect();
            if (searchBar.getEditText().getGlobalVisibleRect(bounds)) {
                int[] rootLocation = new int[2];
                searchBar.getRootView().getLocationOnScreen(rootLocation);
                bounds.offset(rootLocation[0], rootLocation[1]);
                if (!bounds.contains((int) event.getRawX(), (int) event.getRawY())) searchBar.hide();
            }
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    protected void onPause() {
        if (searchBar != null) {
            restoreSearchExpanded = searchBar.isEditing();
            searchBar.hide();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (restoreSearchExpanded && searchBar != null) searchBar.show();
        restoreSearchExpanded = false;
        if (listGrid != null) listGrid.refresh();
        if (idGalleryPosition != -1 && adapter != null) {
            adapter.updateColor(idGalleryPosition);
            idGalleryPosition = -1;
        }
    }

    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        } else if (item.getItemId() == R.id.list_columns) {
            listGrid.cycle();
            return true;
        } else if (item.getItemId() == R.id.filter_download_source) {
            showSourceFilter();
            return true;
        } else if (item.getItemId() == R.id.pause_all) {
            adapter.pauseSelected();
        } else if (item.getItemId() == R.id.start_all) {
            adapter.startSelected();
        } else if (item.getItemId() == R.id.delete_all) {
            adapter.deleteSelected();
        } else if (item.getItemId() == R.id.pdf_all) {
            adapter.pdfSelected();
        } else if (item.getItemId() == R.id.zip_all) {
            adapter.zipSelected();
        } else if (item.getItemId() == R.id.select_all) {
            adapter.selectAll();
        } else if (item.getItemId() == R.id.folder_choose) {
            showDialogFolderChoose();
        } else if (item.getItemId() == R.id.random_favorite) {
            if (adapter != null) adapter.viewRandom();
        } else if (item.getItemId() == R.id.sort_by_name) {
            dialogSortType();
        } else if (item.getItemId() == R.id.filter_download_state) {
            dialogDownloadFilter();
        } else if (item.getItemId() == R.id.filter_personal_state) {
            dialogPersonalFilter();
        }
        return super.onOptionsItemSelected(item);
    }

    private void dialogDownloadFilter() {
        if (adapter == null) return;
        LocalAdapter.DownloadFilter[] values = LocalAdapter.DownloadFilter.values();
        String[] labels = {
            getString(R.string.filter_all), getString(R.string.filter_complete),
            getString(R.string.filter_partial), getString(R.string.filter_damaged),
            getString(R.string.filter_unverified), getString(R.string.filter_absent)
        };
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.filter_download_state)
            .setSingleChoiceItems(labels, adapter.getDownloadFilter().ordinal(), (dialog, which) -> {
                adapter.setDownloadFilter(values[which]);
                dialog.dismiss();
            })
            .setNegativeButton(R.string.cancel, null);
        builder.show();
    }

    private void dialogPersonalFilter() {
        if (adapter == null) return;
        String[] labels = {
            getString(R.string.filter_favorite_only), getString(R.string.filter_reading_only),
            getString(R.string.filter_unread_only), getString(R.string.filter_custom_status_only)
        };
        boolean[] checked = {
            adapter.isFavoriteOnly(), adapter.getReadingFilter() == 1,
            adapter.getReadingFilter() == 2, adapter.isCustomStatusOnly()
        };
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.filter_personal_state)
            .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok, (dialog, which) -> {
                int reading = checked[1] ? 1 : checked[2] ? 2 : 0;
                adapter.setPersonalFilters(checked[0], reading, checked[3]);
            });
        builder.show();
    }

    private void showDialogFolderChoose() {
        List<File> folders = Global.getUsableFolders(this);
        folders.removeIf(Objects::isNull);
        String[] labels = new String[folders.size()];
        for (int index = 0; index < folders.size(); index++)
            labels[index] = folders.get(index).toString();
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(R.string.choose_directory).setIcon(R.drawable.ic_folder);
        builder.setItems(labels, (dialog, which) -> {
            folder = new File(folders.get(which), Global.MAINFOLDER_NAME);
            new FakeInspector(this, folder).execute(this);
        }).setNegativeButton(R.string.cancel, null).show();
    }

    private void dialogSortType() {
        LocalSortType sortType = Global.getLocalSortType();
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        View view = LayoutInflater.from(this).inflate(R.layout.local_sort_type, searchBar, false);
        ChipGroup group = view.findViewById(R.id.chip_group);
        MaterialSwitch switchMaterial = view.findViewById(R.id.ascending);
        MaterialSwitch pinDownloads = view.findViewById(R.id.pin_downloads);
        group.check(group.getChildAt(sortType.type.ordinal()).getId());
        switchMaterial.setChecked(sortType.descending);
        pinDownloads.setChecked(Global.isLocalPinDownloads());
        builder.setView(view);
        builder.setPositiveButton(R.string.ok, (dialog, which) -> {
            int typeSelectedIndex = group.indexOfChild(group.findViewById(group.getCheckedChipId()));
            LocalSortType.Type typeSelected = LocalSortType.Type.values()[typeSelectedIndex];
            boolean descending = switchMaterial.isChecked();
            LocalSortType newSortType = new LocalSortType(typeSelected, descending);
            boolean pin = pinDownloads.isChecked();
            if (sortType.equals(newSortType) && pin == Global.isLocalPinDownloads()) return;
            Global.setLocalSortType(LocalActivity.this, newSortType);
            Global.setLocalPinDownloads(LocalActivity.this, pin);
            if (adapter != null) adapter.sortChanged();
        })
            .setNeutralButton(R.string.cancel, null)
            .setTitle(R.string.sort_select_type)
            .show();


       /* boolean sortByName=Global.isLocalSortByName();
        item.setIcon(sortByName?R.drawable.ic_sort_by_alpha:R.drawable.ic_access_time);
        item.setTitle(sortByName?R.string.sort_by_title:R.string.sort_by_latest);
        Global.setTint(item.getIcon());*/
    }

    @Override
    protected int getPortraitColumnCount() {
        return Global.getColPortDownload();
    }

    @Override
    protected int getLandscapeColumnCount() {
        return Global.getColLandDownload();
    }

    public String getQuery() {
        return query;
    }

    private void setSearchQuery(String value) {
        String newQuery = value == null ? "" : value;
        if (newQuery.equals(searchBar.getQuery().toString())) {
            applySearchQuery(newQuery);
        } else {
            searchBar.setQuery(newQuery);
        }
    }

    private void applySearchQuery(String value) {
        query = value;
        if (adapter != null) adapter.filterQuery(query);
        updateSourceRows();
    }

    private void showSourceFilter() {
        SourceFilter[] filters = SourceFilter.values();
        CharSequence[] labels = new CharSequence[filters.length];
        for (int index = 0; index < labels.length; index++) labels[index] = getString(filters[index].label);
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.source_download_filter)
            .setSingleChoiceItems(labels, sourceFilter.ordinal(), (dialog, which) -> {
                sourceFilter = filters[which];
                updateDownloadProjection();
                setMenuVisibility(optionMenu);
                recycler.scrollToPosition(0);
                dialog.dismiss();
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void updateDownloadProjection() {
        if (downloads == null) return;
        boolean selecting = adapter != null && adapter.getMode() == MultichoiceAdapter.Mode.SELECTING;
        boolean showSourceTasks = !selecting;
        boolean showNh = sourceFilter != SourceFilter.JMCOMIC;
        if (showSourceTasks) {
            if (!downloads.getAdapters().contains(sourceDownloads)) downloads.addAdapter(0, sourceDownloads);
        } else {
            downloads.removeAdapter(sourceDownloads);
        }
        if (sourceFilter == SourceFilter.ALL && !selecting && adapter != null && adapter.getItemCount() > 0) {
            if (!downloads.getAdapters().contains(nhHeading))
                downloads.addAdapter(showSourceTasks ? 1 : 0, nhHeading);
        } else {
            downloads.removeAdapter(nhHeading);
        }
        if (adapter != null) {
            if (showNh) {
                if (!downloads.getAdapters().contains(adapter)) downloads.addAdapter(adapter);
            } else {
                downloads.removeAdapter(adapter);
            }
        }
        updateSourceRows();
    }

    private void updateSourceRows() {
        if (sourceDownloads == null) return;
        String keyword = query.trim().toLowerCase(Locale.ROOT);
        List<SourceDownloadTask> matching = new ArrayList<>();
        for (SourceDownloadTask task : sourceTasks) {
            SourceId taskSource = task.unitKey().workKey().sourceId();
            if (sourceFilter.sourceId != null && !sourceFilter.sourceId.equals(taskSource)) continue;
            if (keyword.isEmpty() || task.title().toLowerCase(Locale.ROOT).contains(keyword)) matching.add(task);
        }
        int message = 0;
        if (sourceReadFailed) message = R.string.source_download_list_error;
        else if (sourceFilter == SourceFilter.JMCOMIC && matching.isEmpty()) {
            message = keyword.isEmpty() ? R.string.source_download_empty : R.string.source_download_no_matches;
        }
        sourceDownloads.showTasks(matching, busySourceTask, message, sourceFilter.sourceId);
    }

    private void loadSourceTasks() {
        if (!sourceStarted) return;
        sourceHandler.removeCallbacks(pollSourceTasks);
        if (sourceReadRunning) {
            sourceReadAgain = true;
            return;
        }
        sourceReadRunning = true;
        SOURCE_REQUESTS.execute(() -> {
            List<SourceDownloadTask> tasks = null;
            try {
                SQLiteDatabase database = Database.getDatabase();
                if (database != null) {
                    tasks = SourceDownloadTaskStore.list(database);
                }
            } catch (RuntimeException failure) {
                LogUtility.w("Unable to read source downloads", failure);
            }
            List<SourceDownloadTask> snapshot = tasks;
            runOnUiThread(() -> {
                sourceReadRunning = false;
                boolean refreshAgain = sourceReadAgain;
                sourceReadAgain = false;
                if (!sourceStarted || isFinishing() || isDestroyed()) return;
                sourceReadFailed = snapshot == null;
                if (snapshot != null) sourceTasks = snapshot;
                updateDownloadProjection();
                if (refreshAgain) loadSourceTasks();
                else if (sourceTasks.stream().anyMatch(LocalActivity::isActiveTask)) {
                    sourceHandler.postDelayed(pollSourceTasks, SOURCE_REFRESH_MILLIS);
                }
            });
        });
    }

    private static boolean isActiveTask(SourceDownloadTask task) {
        return task.state() == SourceDownloadTask.State.QUEUED
            || task.state() == SourceDownloadTask.State.DOWNLOADING;
    }

    private void openDownloadedChapter(SourceDownloadTask task) {
        if (busySourceTask != null || task.state() != SourceDownloadTask.State.COMPLETE) return;
        startActivity(ReaderActivity.createDownloadIntent(this, task));
    }

    private void showTaskActions(View anchor, SourceDownloadTask task) {
        if (busySourceTask != null) return;
        PopupMenu popup = new PopupMenu(this, anchor);
        if (task.state() == SourceDownloadTask.State.COMPLETE) popup.getMenu().add(R.string.source_download_read);
        if (isActiveTask(task)) popup.getMenu().add(R.string.pause_download);
        if (task.state() == SourceDownloadTask.State.PAUSED) popup.getMenu().add(R.string.resume);
        if (task.state() == SourceDownloadTask.State.FAILED) popup.getMenu().add(R.string.retry);
        if (!isActiveTask(task)) popup.getMenu().add(R.string.source_download_remove);
        popup.setOnMenuItemClickListener(item -> {
            CharSequence title = item.getTitle();
            if (getString(R.string.source_download_read).contentEquals(title)) openDownloadedChapter(task);
            else if (getString(R.string.pause_download).contentEquals(title)) runSourceCommand(task, SourceCommand.PAUSE);
            else if (getString(R.string.source_download_remove).contentEquals(title)) confirmSourceRemoval(task);
            else runSourceCommand(task, SourceCommand.RETRY);
            return true;
        });
        popup.show();
    }

    private void confirmSourceRemoval(SourceDownloadTask task) {
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.source_download_remove)
            .setMessage(getString(R.string.source_download_remove_confirm, task.title()))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.source_download_remove,
                (dialog, which) -> runSourceCommand(task, SourceCommand.REMOVE))
            .show();
    }

    private void runSourceCommand(SourceDownloadTask task, SourceCommand command) {
        if (busySourceTask != null) return;
        busySourceTask = task.taskId();
        updateSourceRows();
        SOURCE_REQUESTS.execute(() -> {
            boolean success = false;
            try {
                switch (command) {
                    case PAUSE: success = SourceDownloadScheduler.pause(getApplicationContext(), task.unitKey()); break;
                    case RETRY: success = SourceDownloadScheduler.retry(getApplicationContext(), task.unitKey()); break;
                    case REMOVE: success = SourceDownloadScheduler.remove(getApplicationContext(), task.unitKey()); break;
                }
            } catch (RuntimeException failure) {
                LogUtility.w("Unable to update source download", failure);
            }
            boolean updated = success;
            runOnUiThread(() -> {
                busySourceTask = null;
                if (!sourceStarted || isFinishing() || isDestroyed()) return;
                if (!updated) {
                    int message = command == SourceCommand.REMOVE ? R.string.download_cleanup_failed
                        : R.string.source_download_action_error;
                    Snackbar.make(masterLayout, message, Snackbar.LENGTH_SHORT).show();
                }
                updateSourceRows();
                loadSourceTasks();
            });
        });
    }
}
