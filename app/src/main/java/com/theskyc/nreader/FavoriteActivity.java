// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;

import com.theskyc.nreader.adapters.FavoriteAdapter;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.PageSwitcher;
import com.theskyc.nreader.components.widgets.GalleryListGrid;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.MainGridSettings;
import com.theskyc.nreader.utility.Utility;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Objects;


public class FavoriteActivity extends BaseActivity {
    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private static final int ENTRY_PER_PAGE = 24;
    private FavoriteAdapter adapter = null;
    private GalleryListGrid listGrid;
    private boolean sortByTitle = false;
    private PageSwitcher pageSwitcher;
    private InlineSearchBar searchBar;
    private String query = "";
    private boolean searchExpanded;
    private boolean applyingPages;
    private boolean restoringQuery;

    public static int getEntryPerPage() {
        return Global.isInfiniteScrollFavorite() ? Integer.MAX_VALUE : ENTRY_PER_PAGE;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            query = savedInstanceState.getString("favorite_query", "");
            searchExpanded = savedInstanceState.getBoolean("favorite_search_expanded");
            sortByTitle = savedInstanceState.getBoolean("favorite_sort_title");
        }
        //Global.initActivity(this);

        setContentView(R.layout.app_bar_favorites);
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setVisibility(View.GONE);
        searchBar = findViewById(R.id.favorite_search_bar);
        searchBar.setVisibility(View.VISIBLE);
        searchBar.setHint(R.string.favorite_manga);
        setSupportActionBar(searchBar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(false);
        actionBar.setTitle(R.string.favorite_manga);
        searchBar.setBackAction(getOnBackPressedDispatcher()::onBackPressed);
        searchBar.getEditText().setHint(R.string.search);
        pageSwitcher = findViewById(R.id.page_switcher);
        recycler = findViewById(R.id.recycler);
        refresher = findViewById(R.id.refresher);
        refresher.setRefreshing(true);
        adapter = new FavoriteAdapter(this);


        refresher.setOnRefreshListener(adapter::forceReload);
        changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
        recycler.setAdapter(adapter);
        int page = savedInstanceState == null ? 1 : Math.max(1, savedInstanceState.getInt("favorite_page", 1));
        pageSwitcher.setPages(page, page);
        pageSwitcher.setChanger(new PageSwitcher.DefaultPageChanger() {
            @Override
            public void pageChanged() {
                if (adapter != null && !applyingPages) adapter.changePage();
            }
        });
        searchBar.getEditText().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String newQuery = s.toString();
                if (query.equals(newQuery)) return;
                query = newQuery;
                if (restoringQuery) return;
                applyingPages = true;
                pageSwitcher.setActualPage(1);
                applyingPages = false;
                adapter.filter(query);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        if (!query.isEmpty()) {
            restoringQuery = true;
            searchBar.setQuery(query);
            restoringQuery = false;
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (searchBar.isEditing()) searchBar.hide();
                else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
    }

    public int getActualPage() {
        return pageSwitcher.getActualPage();
    }

    @Override
    protected int getPortraitColumnCount() {
        return Global.getColPortFavorite();
    }

    @Override
    protected int getLandscapeColumnCount() {
        return Global.getColLandFavorite();
    }

    @Override
    protected void changeLayout(boolean landscape) {
        if (listGrid == null) listGrid = new GalleryListGrid(recycler, MainGridSettings.forLocalFavorites(this));
        else listGrid.refresh();
    }

    public void onFavoritesLoading() {
        findViewById(R.id.content_state).setVisibility(View.GONE);
    }

    public void onFavoritesLoaded(int totalPages, int page, int count, String loadedQuery) {
        applyingPages = true;
        pageSwitcher.setPages(totalPages, page);
        applyingPages = false;
        if (count == 0) {
            boolean searching = !loadedQuery.trim().isEmpty();
            showContentState(searching ? R.string.no_entry_found : R.string.favorites_empty,
                searching ? R.drawable.ic_search : R.drawable.ic_favorite_border, false);
        } else {
            findViewById(R.id.content_state).setVisibility(View.GONE);
        }
    }

    public void onFavoritesLoadFailed() {
        if (adapter.getItemCount() == 0) {
            showContentState(R.string.favorites_load_failed, R.drawable.ic_refresh, true);
        } else {
            FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.favorites_load_failed),
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                "favorites-load", 6000, false, getString(R.string.retry),
                activity -> ((FavoriteActivity) activity).retryFavorites()));
        }
    }

    private void retryFavorites() {
        if (adapter != null) adapter.forceReload();
    }

    private void showContentState(int message, int icon, boolean retry) {
        ((ImageView) findViewById(R.id.content_state_icon)).setImageResource(icon);
        ((TextView) findViewById(R.id.content_state_message)).setText(message);
        View action = findViewById(R.id.content_state_action);
        action.setVisibility(retry ? View.VISIBLE : View.GONE);
        action.setOnClickListener(retry ? view -> adapter.forceReload() : null);
        findViewById(R.id.content_state).setVisibility(View.VISIBLE);
    }

    @Override
    protected void onResume() {
        refresher.setEnabled(true);
        refresher.setRefreshing(true);
        adapter.filter(query);
        super.onResume();
        if (searchExpanded) {
            searchBar.show();
            searchExpanded = false;
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("favorite_query", query);
        state.putBoolean("favorite_search_expanded", searchExpanded || (searchBar != null && searchBar.isEditing()));
        state.putBoolean("favorite_sort_title", sortByTitle);
        state.putInt("favorite_page", getActualPage());
    }

    @Override
    protected void onDestroy() {
        listGrid.close();
        recycler.setAdapter(null);
        adapter.close();
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        listGrid.bindMenu(menu.findItem(R.id.list_columns));
        menu.findItem(R.id.download_page).setVisible(true);
        menu.findItem(R.id.sort_by_name).setVisible(true);
        menu.findItem(R.id.by_popular).setVisible(false);
        menu.findItem(R.id.only_language).setVisible(false);
        menu.findItem(R.id.add_bookmark).setVisible(false);
        menu.findItem(R.id.search).setVisible(false);
        menu.findItem(R.id.random_favorite).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.findItem(R.id.open_browser).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);

        menu.findItem(R.id.sort_by_name).setTitle(sortByTitle ? R.string.sort_by_latest : R.string.sort_by_title);
        adapter.setSortByTitle(sortByTitle);
        Utility.tintMenu(this, menu);

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        Intent i;
        if (item.getItemId() == R.id.open_browser) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(Utility.getBaseUrl() + "favorites/"));
            startActivity(i);
        } else if (item.getItemId() == R.id.list_columns) {
            listGrid.cycle();
            return true;
        } else if (item.getItemId() == R.id.download_page) {
            if (adapter != null) showDialogDownloadAll();
        } else if (item.getItemId() == R.id.sort_by_name) {
            sortByTitle = !sortByTitle;
            adapter.setSortByTitle(sortByTitle);
            item.setTitle(sortByTitle ? R.string.sort_by_latest : R.string.sort_by_title);
        } else if (item.getItemId() == R.id.random_favorite) {
            adapter.randomGallery();
        }
        return super.onOptionsItemSelected(item);
    }

    private void showDialogDownloadAll() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder
            .setTitle(R.string.download_all_galleries_in_this_page)
            .setIcon(R.drawable.ic_file)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok, (dialog, which) -> {
                for (Gallery g : adapter.getAllGalleries())
                    DownloadGalleryV2.downloadGallery(this, g);
            });
        builder.show();
    }
}
