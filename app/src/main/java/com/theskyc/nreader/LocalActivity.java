// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.ActionBar;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.adapters.LocalAdapter;
import com.theskyc.nreader.api.local.FakeInspector;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.local.LocalSortType;
import com.theskyc.nreader.async.converters.CreatePdfOrZip;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.classes.MultichoiceAdapter;
import com.theskyc.nreader.components.widgets.GalleryListGrid;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.MainGridSettings;
import com.theskyc.nreader.utility.Utility;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.util.List;
import java.util.Objects;

public class LocalActivity extends BaseActivity {
    private static final String STATE_SEARCH_QUERY = "local_search_query";
    private static final String STATE_SEARCH_EXPANDED = "local_search_expanded";

    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private Menu optionMenu;
    private LocalAdapter adapter;
    private FakeInspector scan;
    private boolean folderReadFailed;
    private final RecyclerView.AdapterDataObserver emptyObserver = new RecyclerView.AdapterDataObserver() {
        @Override
        public void onChanged() {
            updateEmptyState();
        }
    };
    private final MultichoiceAdapter.MultichoiceListener listener = new MultichoiceAdapter.DefaultMultichoiceListener() {

        @Override
        public void choiceChanged() {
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            query = savedInstanceState.getString(STATE_SEARCH_QUERY, "");
            restoreSearchExpanded = savedInstanceState.getBoolean(STATE_SEARCH_EXPANDED, false);
        }
        //Global.initActivity(this);
        setContentView(R.layout.activity_local);
        searchBar = findViewById(R.id.toolbar);
        setSupportActionBar(searchBar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(false);
        searchBar.setBackAction(getOnBackPressedDispatcher()::onBackPressed);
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
        refresher.setOnRefreshListener(this::scanDownloads);
        changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
        scanDownloads();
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
        if (this.adapter != null) {
            this.adapter.unregisterAdapterDataObserver(emptyObserver);
            this.adapter.removeObserver();
        }
        this.adapter = adapter;
        this.adapter.addListener(listener);
        adapter.registerAdapterDataObserver(emptyObserver);
        recycler.setAdapter(adapter);
        adapter.filterQuery(query);
        listGrid.refresh();
        setMenuVisibility(optionMenu);
        updateEmptyState();
    }

    private void scanDownloads() {
        folderReadFailed = false;
        refresher.setRefreshing(true);
        updateEmptyState();
        scan = new FakeInspector(this, folder);
        scan.execute(this);
    }

    public void setScannedAdapter(FakeInspector source, LocalAdapter result) {
        runOnUiThread(() -> {
            if (source == scan && !isDestroyed()) setAdapter(result);
            else result.removeObserver();
        });
    }

    public void onDownloadsScanned(FakeInspector source, boolean readFailed) {
        if (source != scan || isDestroyed()) return;
        folderReadFailed = readFailed;
        refresher.setRefreshing(false);
        updateEmptyState();
    }

    private void updateEmptyState() {
        View state = findViewById(R.id.content_state);
        boolean empty = adapter != null && adapter.getItemCount() == 0 && !refresher.isRefreshing();
        state.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (!empty) return;

        boolean filtered = !query.trim().isEmpty() || adapter.getDownloadFilter() != LocalAdapter.DownloadFilter.ALL
            || adapter.isFavoriteOnly() || adapter.getReadingFilter() != 0 || adapter.isCustomStatusOnly();
        TextView message = state.findViewById(R.id.content_state_message);
        message.setText(folderReadFailed ? R.string.downloads_load_failed
            : filtered ? R.string.no_entry_found : R.string.downloads_empty);
        ImageView icon = state.findViewById(R.id.content_state_icon);
        icon.setImageResource(folderReadFailed ? R.drawable.ic_refresh
            : filtered ? R.drawable.ic_search : R.drawable.ic_folder);
        View action = state.findViewById(R.id.content_state_action);
        action.setVisibility(folderReadFailed ? View.VISIBLE : View.GONE);
        action.setOnClickListener(view -> scanDownloads());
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
        if (!normalMode && searchBar.isEditing()) searchBar.hide();
        searchBar.setEnabled(normalMode);
        searchBar.getEditText().setEnabled(normalMode);
        boolean hasGallery = false;
        boolean hasDownloads = false;
        if (mode == MultichoiceAdapter.Mode.SELECTING) {
            hasGallery = adapter.hasSelectedClass(LocalGallery.class);
            hasDownloads = adapter.hasSelectedClass(GalleryDownloaderV2.class);
        }

        menu.findItem(R.id.list_columns).setVisible(normalMode);
        menu.findItem(R.id.sort_by_name).setVisible(normalMode);
        menu.findItem(R.id.filter_download_state).setVisible(normalMode);
        menu.findItem(R.id.filter_personal_state).setVisible(normalMode);
        menu.findItem(R.id.folder_choose).setVisible(normalMode && Global.getUsableFolders(this).size() > 1);
        menu.findItem(R.id.random_favorite).setVisible(normalMode);

        menu.findItem(R.id.delete_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING);
        menu.findItem(R.id.local_view_cover).setVisible(hasGallery && adapter.getSelected().size() == 1);
        menu.findItem(R.id.select_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING);
        menu.findItem(R.id.pause_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && !hasGallery && hasDownloads);
        menu.findItem(R.id.start_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && !hasGallery && hasDownloads);
        menu.findItem(R.id.pdf_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && hasGallery && !hasDownloads && CreatePdfOrZip.hasPDFCapabilities());
        menu.findItem(R.id.zip_all).setVisible(mode == MultichoiceAdapter.Mode.SELECTING && hasGallery && !hasDownloads);
    }

    @Override
    protected void onDestroy() {
        if (listGrid != null) listGrid.close();
        scan = null;
        if (adapter != null) {
            adapter.unregisterAdapterDataObserver(emptyObserver);
            adapter.removeObserver();
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_SEARCH_QUERY, query);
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
            if (searchBar.getGlobalVisibleRect(bounds)) {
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
        } else if (item.getItemId() == R.id.local_view_cover) {
            if (adapter != null && adapter.getSelected().size() == 1
                && adapter.getSelected().iterator().next() instanceof LocalGallery) {
                LocalGallery gallery = (LocalGallery) adapter.getSelected().iterator().next();
                File page = gallery.getPage(gallery.getMin());
                if (page != null) ImageViewerActivity.open(this, Uri.fromFile(page), null,
                    getText(R.string.viewer_view_cover));
            }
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
            scanDownloads();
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
    }
}
